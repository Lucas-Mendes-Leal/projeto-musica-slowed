package com.slowcore.nativo.library

import com.slowcore.core.presets.AmbienceMix
import com.slowcore.core.presets.CustomPreset
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.nativo.playback.SpeedChoice
import com.slowcore.studio.playlist.PlaylistCollectionStore
import com.slowcore.studio.playlist.PlaylistEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun ambienceWorksAloneAndNormalRemovesIt() {
        edits.toggleAmbience(id, first)
        edits.toggleAmbience(id, partner)
        val alone = effect()!!
        assertEquals(SpeedChoice.NORMAL, alone.presetId)
        assertEquals("o par continua lá depois de salvo", setOf(first, partner), alone.ambiences.toSet())
        assertEquals(alone.ambiences, PlaylistEffects.choice(alone)!!.ambiences)
        edits.setSpeed(id, speed)
        assertEquals("a velocidade se junta aos ambientes", setOf(first, partner), effect()!!.ambiences.toSet())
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

    /** Como o app antigo guarda: um ambiente "puro" ou o Normal com ambientes. */
    @Test
    fun playsAmbiencesSavedByTheOldApp() {
        val alone = PlaylistEffect(first)
        val mixed = PlaylistEffect(SpeedChoice.NORMAL, listOf(first, partner))
        assertEquals(EffectChoice(ambiences = listOf(first)), PlaylistEffects.choice(alone))
        assertEquals(setOf(first, partner), PlaylistEffects.choice(mixed)!!.ambiences.toSet())
        assertEquals(EffectChoice(ambiences = listOf(first)).title, PlaylistEffects.label(alone))
    }

    @Test
    fun usesASavedPreset() {
        val slow = CustomPreset("custom-1", "Meu lento", CustomPreset.SLOWED, "", PresetCatalog.byId(speed)!!.settings)
        val calm = slow.copy(id = "custom-2", name = "Calmo", family = CustomPreset.ATMOSPHERIC)
        var presets = listOf(slow, calm)
        val edits = PlaylistEdits(store) { presets }
        edits.toggleAmbience(id, first)
        edits.setSaved(id, slow.id)
        edits.toggleAmbience(id, partner)
        assertEquals("custom" to slow.id, effect()!!.presetId to effect()!!.customPresetId)
        assertEquals("os ambientes continuam", setOf(first, partner), effect()!!.ambiences.toSet())
        assertEquals(slow, PlaylistEffects.choice(effect(), presets)!!.saved)
        assertTrue(PlaylistEffects.label(effect(), presets)!!.startsWith("Meu lento + "))
        // alterar o preset muda o que a playlist toca
        presets = listOf(slow.copy(name = "Outro"), calm)
        assertTrue(PlaylistEffects.label(effect(), presets)!!.startsWith("Outro + "))
        // a velocidade entra no lugar dele, com os mesmos ambientes
        edits.setSpeed(id, speed)
        assertEquals(PlaylistEffect(speed, effect()!!.ambiences), effect())
        // um de Ambiente não mistura
        edits.setSaved(id, calm.id)
        edits.toggleAmbience(id, first)
        assertEquals(PlaylistEffect("custom", emptyList(), calm.id), effect())
        edits.setSaved(id, "não existe")
        assertEquals(calm.id, effect()!!.customPresetId)
    }

    /** Um salvo que foi excluído: continua anotado e tocar deixa o efeito atual. */
    @Test
    fun deletedCustomEffectsStaySaved() {
        val custom = PlaylistEffect("custom", emptyList(), "meu")
        assertNull(PlaylistEffects.choice(custom))
        assertEquals("Personalizado", PlaylistEffects.label(custom))
        store.save(id, "Noite", effect = custom)
        edits.save(id, "Outro nome", "#EF4444", "")
        edits.toggleAmbience(id, "não existe")
        edits.toggleAmbience(id, first)
        assertEquals("custom", store.findById(id)?.effect?.presetId)
    }

    @Test
    fun labelNamesTheMix() {
        assertNull(PlaylistEffects.label(null))
        val label = PlaylistEffects.label(PlaylistEffect(speed, listOf(first)))!!
        assertEquals(EffectChoice(speed, listOf(first)).title, label)
    }
}
