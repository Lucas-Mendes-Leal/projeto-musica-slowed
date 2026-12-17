package com.slowcore.core.audio

import androidx.media3.common.C
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineFormatsTest {
    @Test
    fun acceptsOnly16BitMonoOrStereo() {
        assertTrue(EngineFormats.isSupported(C.ENCODING_PCM_16BIT, 2))
        assertTrue(EngineFormats.isSupported(C.ENCODING_PCM_16BIT, 1))
        assertFalse(EngineFormats.isSupported(C.ENCODING_PCM_16BIT, 6))
        assertFalse(EngineFormats.isSupported(C.ENCODING_PCM_FLOAT, 2))
        assertFalse(EngineFormats.isSupported(C.ENCODING_PCM_24BIT, 2))
    }
}
