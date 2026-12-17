package com.slowcore.studio

import android.app.Application
import com.slowcore.studio.bubble.BubbleHost

/** N3.2b: liga a Bolha (módulo :core:effects) ao tocador deste app antes de qualquer serviço. */
class SlowCoreApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        BubbleHost.install(LegacyBubbleHost)
    }
}
