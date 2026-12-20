package com.slowcore.nativo.library

import com.slowcore.core.presets.AmbienceMix
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.nativo.playback.SpeedChoice
import com.slowcore.studio.playlist.PlaylistCollectionStore
import com.slowcore.studio.playlist.PlaylistEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaylistEffectsTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var store: PlaylistCollectionStore
    private lateinit var edits: PlaylistEdits
    private lateinit var id: String

    private val speed = SpeedChoice.options.first { it.id != SpeedChoice.NORMAL }.id
    private val otherSpeed = SpeedChoice.options.last { it.id != SpeedChoice.NORMAL }.id
    private val ambiences = EffectChoice.ambienceIds
    private val first = ambiences.first()
    /** Um que combina com o primeiro e um que não. */
    private val partner = ambiences.first { it != first && AmbienceMix.canCombine(first, it).ok }
    private val clash = ambiences.first { it != first && !AmbienceMix.canCombine(first, it).ok }

    @Before
    fun setUp() {
        store = PlaylistCollectionStore(folder.root)
        edits = PlaylistEdits(store)
        id = edits.save(null, "Noite", "#06B6D4", "")!!
        edits.add(id, listOf("a", "b"))
    }

    private fun effect() = PlaylistCollectionStore(folder.root).findById(id)!!.effect

    @Test
    fun savesSpeedWithUpToTwoAmbiencesAndKeepsTheRest() {
        assertNull(effect())
        edits.setSpeed(id, speed)
        edits.toggleAmbience(id, first)
        edits.toggleAmbience(id, partner)
        assertEquals(setOf(first, partner), effect()!!.ambiences.toSet())
        // trocar a velocidade mantém os ambientes; um terceiro não entra
        edits.setSpeed(id, otherSpeed)
        ambiences.filter { it != first && it != partner }.forEach { edits.toggleAmbience(id, it) }
        assertEquals(otherSpeed, effect()!!.presetId)
        assertEquals(2, effect()!!.ambiences.size)
        val saved = store.findById(id)!!
        assertEquals(listOf("Noite", "#06B6D4", listOf("a", "b")), listOf(saved.name, saved.color, saved.trackIds))
    }

    @Test
    fun ambienceNeedsASpeedAndNormalRemovesIt() {
        edits.toggleAmbience(id, first)
        assertNull(effect())
        edits.setSpeed(id, speed)
        edits.toggleAmbience(id, first)
        edits.setSpeed(id, SpeedChoice.NORMAL)
        assertEquals(PlaylistEffect(SpeedChoice.NORMAL, emptyList()), effect())
        edits.setSpeed(id, null)
        assertNull(effect())
    }

    @Test
    fun favoritesCanHaveAnEffectToo() {
        edits.setSpeed(PlaylistCollectionStore.FAVORITES_ID, speed)
        assertEquals(speed, store.findById(PlaylistCollectionStore.FAVORITES_ID)!!.effect!!.presetId)
    }

    @Test
    fun playsWhatWasSavedAndDropsAPairThatDoesNotMatch() {
        assertNull(PlaylistEffects.choice(null))
        assertEquals(EffectChoice(), PlaylistEffects.choice(PlaylistEffect(SpeedChoice.NORMAL)))
        assertEquals(EffectChoice(speed, listOf(first)), PlaylistEffects.choice(PlaylistEffect(speed, listOf(first, clash))))
    }

    /** Vindos do app antigo: continuam guardados, com o nome na tela, e tocar deixa o efeito atual. */
    @Test
    fun effectsThatOnlyTheStudioWillPlayStaySaved() {
        val alone = PlaylistEffect(first)
        val mixed = PlaylistEffect(SpeedChoice.NORMAL, listOf(first, partner))
        val custom = PlaylistEffect("custom", emptyList(), "meu")
        listOf(alone, mixed, custom).forEach { assertNull(PlaylistEffects.choice(it)) }
        assertEquals("Personalizado", PlaylistEffects.label(custom))
        assertEquals(PlaylistEffects.label(alone) + " + " + PlaylistEffects.label(PlaylistEffect(partner)), PlaylistEffects.label(mixed))
        store.save(id, "Noite", effect = custom)
        edits.save(id, "Outro nome", "#EF4444", "")
        edits.toggleAmbience(id, "não existe")
        assertEquals("custom", store.findById(id)?.effect?.presetId)
    }

    @Test
    fun labelNamesTheMix() {
        assertNull(PlaylistEffects.label(null))
        val label = PlaylistEffects.label(PlaylistEffect(speed, listOf(first)))!!
        assertEquals(EffectChoice(speed, listOf(first)).title, label)
    }
}
