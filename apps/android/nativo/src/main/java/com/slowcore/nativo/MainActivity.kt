package com.slowcore.nativo

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.slowcore.nativo.export.TempCleanup
import com.slowcore.nativo.online.IncomingLink
import com.slowcore.nativo.online.OnlineWeb
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.slowcore.nativo.ui.AppScaffold
import com.slowcore.nativo.ui.SlowCoreTheme
import com.slowcore.studio.YouTubeLeaveNotice

/** Fase 18 · N2.1: esqueleto do app nativo (telas reais chegam na N5). */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // barras do sistema transparentes com ícones claros (o fundo é sempre escuro)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // N5.5d: as sobras de downloads, exportações e compartilhamentos, longe da tela
        if (savedInstanceState == null) Thread({ TempCleanup.run(applicationContext) }, "slowcore-cleanup").apply { isDaemon = true }.start()
        if (savedInstanceState == null) IncomingLink.receive(intent)
        setContent {
            SlowCoreTheme {
                AppScaffold()
            }
        }
    }

    /** N5.6d: um link compartilhado com o app já aberto. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        IncomingLink.receive(intent)
    }

    /** N5.6b: saiu pelo Início ou pelos recentes com o YouTube tocando (apagar a tela não passa por aqui). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val prefs = getSharedPreferences(NOTICE_PREFS, MODE_PRIVATE)
        val shown = prefs.getInt(KEY_LEAVE_SHOWN, 0)
        if (!YouTubeLeaveNotice.shouldShow(OnlineWeb.isPlaying, OnlineWeb.pageUrl, shown)) return
        prefs.edit().putInt(KEY_LEAVE_SHOWN, shown + 1).apply()
        Toast.makeText(applicationContext, LEAVE_NOTICE, Toast.LENGTH_LONG).show()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        OnlineWeb.trim(level)
    }

    override fun onDestroy() {
        OnlineWeb.detach(this) // girar mantém o site; fechar de vez para a página
        super.onDestroy()
    }

    private companion object {
        const val NOTICE_PREFS = "online_notices"
        const val KEY_LEAVE_SHOWN = "youtube_leave_shown"
        // tocar com o app minimizado é recurso do YouTube Premium: sem o aviso, parece defeito do SlowCore
        const val LEAVE_NOTICE = "O YouTube para quando você sai do app (recurso do Premium)."
    }
}
