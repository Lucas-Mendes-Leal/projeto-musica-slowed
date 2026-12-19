package com.slowcore.core.audio

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** N4.8b: o tamanho dos loops de chuva reais é o mesmo que o Chrome decodifica (`stages/48000/texture`). */
class OggOpusLengthTest {
    private val referenceDir = File(System.getProperty("slowcore.referenceDir")!!)
    private val textures = File(referenceDir, "../../../apps/extension/public/textures")
    private val stages = org.json.JSONObject(File(referenceDir, "web-stages.json").readText()).getJSONObject("renders")

    @Test
    fun sameLengthAsChrome() {
        for ((file, kind) in listOf("rain-calm.ogg" to "rain", "rain-storm.ogg" to "storm")) {
            val chrome = stages.getJSONObject("stages/48000/texture/kind$kind/music").getLong("frames")
            assertEquals(file, chrome, OggOpusLength.frames(File(textures, file).readBytes()))
        }
    }

    @Test
    fun otherOrBrokenFilesHaveNoLength() {
        val ogg = File(textures, "rain-calm.ogg").readBytes()
        assertNull("vazio", OggOpusLength.frames(ByteArray(0)))
        assertNull("outro formato", OggOpusLength.frames(ByteArray(5000) { 7 }))
        assertNull("cortado no meio de uma página", OggOpusLength.frames(ogg.copyOf(ogg.size - 10)))
    }
}
