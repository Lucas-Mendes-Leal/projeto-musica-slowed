package com.slowcore.nativo.online

import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.slowcore.studio.SharedTarget
import com.slowcore.studio.SharedUrlParser

/** N5.6d: um link compartilhado de outro app ("Compartilhar → SlowCore"), lido como no app antigo. */
object IncomingLink {
    var target by mutableStateOf<SharedTarget?>(null)
        private set

    /** Lê o texto do pedido e o apaga, para girar a tela não abrir o mesmo link de novo. */
    fun receive(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        if (intent.type?.lowercase()?.startsWith("text/") != true) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
        intent.action = null
        target = SharedUrlParser.parse(text)
    }

    fun done() {
        target = null
    }
}
