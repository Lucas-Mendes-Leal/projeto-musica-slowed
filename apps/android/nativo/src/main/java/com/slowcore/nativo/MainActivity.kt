package com.slowcore.nativo

import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.widget.Toast
import com.slowcore.nativo.export.TempCleanup
import com.slowcore.nativo.online.BubbleHandoff
import com.slowcore.nativo.online.IncomingLink
import com.slowcore.nativo.online.OnlineWeb
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.slowcore.nativo.ui.AppScaffold
import com.slowcore.nativo.ui.SlowCoreTheme
import com.slowcore.nativo.bubble.NativeBubbleHost
import com.slowcore.studio.YouTubeLeaveNotice
import com.slowcore.studio.bubble.BubbleAutoShow
import com.slowcore.studio.bubble.BubblePrefs
import com.slowcore.studio.bubble.FloatingBubbleService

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
        if (savedInstanceState == null) BubbleHandoff.receive(this, intent)
        NativeBubbleHost.connect()
        setContent {
            SlowCoreTheme {
                AppScaffold()
            }
        }
    }

    /** N5.7c: voltar ao app fecha a Bolha que abriu sozinha (a aberta pelo botão fica). */
    override fun onStart() {
        super.onStart()
        leftByUser = false
        openingOwnScreen = false
        FloatingBubbleService.stopIfAutoOpened(this)
    }

    /** N5.7c: saiu com música tocando e "Mostrar ao sair com música" ligado → a Bolha aparece. */
    override fun onStop() {
        super.onStop()
        val left = leftByUser
        leftByUser = false
        // só a saída pelo Início ou pelos recentes: escolher um arquivo, a tela de permissão ou compartilhar não contam
        if (!left || isChangingConfigurations || isFinishing) return
        val show = BubbleAutoShow.shouldShow(
            autoShowEnabled = BubblePrefs(this).autoShow,
            hasOverlayPermission = FloatingBubbleService.canShow(this),
            alreadyRunning = FloatingBubbleService.isRunning,
            appPlaying = NativeBubbleHost.isAppPlaying,
            screenInteractive = getSystemService(PowerManager::class.java)?.isInteractive ?: true,
            // N5.7d: com o site tocando também; no YouTube não (ele para fora do app, recurso do Premium)
            playingFromWeb = OnlineWeb.isPlaying,
            webPageUrl = OnlineWeb.pageUrl,
        )
        if (show) FloatingBubbleService.startAuto(this)
    }

    /** N5.6d: um link compartilhado com o app já aberto. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        IncomingLink.receive(intent)
        BubbleHandoff.receive(this, intent)
    }

    /** N5.6b: saiu pelo Início ou pelos recentes com o YouTube tocando (apagar a tela não passa por aqui). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // o Android também chama isto quando o próprio app abre outra tela (ajustes, arquivos, compartilhar)
        val ownScreen = openingOwnScreen
        openingOwnScreen = false
        if (ownScreen) return
        leftByUser = true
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

    private var leftByUser = false
    private var openingOwnScreen = false

    /** N5.7c: tudo o que o app abre passa por aqui (os seletores do Compose e o `startActivity` também). */
    @Deprecated("Também é chamado pelos ActivityResult do Compose")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        openingOwnScreen = true
        @Suppress("DEPRECATION")
        super.startActivityForResult(intent, requestCode, options)
    }

    private companion object {
        const val NOTICE_PREFS = "online_notices"
        const val KEY_LEAVE_SHOWN = "youtube_leave_shown"
        // tocar com o app minimizado é recurso do YouTube Premium: sem o aviso, parece defeito do SlowCore
        const val LEAVE_NOTICE = "O YouTube para quando você sai do app (recurso do Premium)."
    }
}
