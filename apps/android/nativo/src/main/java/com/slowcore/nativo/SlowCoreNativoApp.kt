package com.slowcore.nativo

import android.app.Application
import com.slowcore.nativo.bubble.NativeBubbleHost

/** N5.7a: liga a Bolha (módulo :core:effects) ao tocador deste app antes de qualquer serviço, como o app antigo. */
class SlowCoreNativoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NativeBubbleHost.install(this)
    }
}
