package com.slowcore.nativo.online

import android.view.KeyEvent
import com.slowcore.studio.MediaControlBridge

/** N5.6b: as teclas de mídia que o site entende (o YouTube não tem próxima nem anterior). */
object SiteKeys {
    fun commandFor(keyCode: Int): String? = when (keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY -> MediaControlBridge.COMMAND_PLAY
        KeyEvent.KEYCODE_MEDIA_PAUSE -> MediaControlBridge.COMMAND_PAUSE
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> MediaControlBridge.COMMAND_TOGGLE
        KeyEvent.KEYCODE_MEDIA_STOP -> MediaControlBridge.COMMAND_PAUSE
        else -> null
    }
}
