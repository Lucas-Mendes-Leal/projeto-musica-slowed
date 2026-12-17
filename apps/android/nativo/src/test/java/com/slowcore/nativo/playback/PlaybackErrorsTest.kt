package com.slowcore.nativo.playback

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackErrorsTest {
    @Test
    fun onlyFileReadingErrorsDropTheSong() {
        assertTrue(PlaybackErrors.dropFromQueue(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        assertTrue(PlaybackErrors.dropFromQueue(PlaybackException.ERROR_CODE_IO_NO_PERMISSION))
        assertTrue(PlaybackErrors.dropFromQueue(PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
        assertFalse(PlaybackErrors.dropFromQueue(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED))
        assertFalse(PlaybackErrors.dropFromQueue(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED))
        assertFalse(PlaybackErrors.dropFromQueue(PlaybackException.ERROR_CODE_UNSPECIFIED))
    }
}
