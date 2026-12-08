package com.slowcore.studio.experiments

import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Experimento da pesquisa 2 (não é teste de regressão; só roda quando chamado pelo nome).
 * Pede ao app de música, via MediaSession, outra velocidade de reprodução, mesmo que ele
 * não anuncie ACTION_SET_PLAYBACK_SPEED, e registra no logcat (tag SpeedProbe) se mudou.
 * Argumentos: -e pkg <pacote> -e speed <velocidade>
 */
@RunWith(AndroidJUnit4::class)
class MediaSpeedProbe {
    @Test
    fun probe() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val pkg = args.getString("pkg") ?: return
        val speed = args.getString("speed")?.toFloatOrNull() ?: 1.25f
        val ui = instrumentation.uiAutomation
        ui.adoptShellPermissionIdentity("android.permission.MEDIA_CONTENT_CONTROL")
        try {
            val ctx = instrumentation.targetContext
            val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val controllers: List<MediaController> = msm.getActiveSessions(null)
            val target = controllers.firstOrNull { it.packageName == pkg }
            if (target == null) {
                Log.i(TAG, "nenhuma sessao ativa para $pkg; ativas=${controllers.map { it.packageName }}")
                return
            }
            val before = target.playbackState
            Log.i(TAG, "$pkg antes: estado=${before?.state} speed=${before?.playbackSpeed} actions=${before?.actions}")
            target.metadata?.let { md ->
                for (key in md.keySet()) {
                    val text = runCatching { md.getString(key) }.getOrNull()
                    Log.i(TAG, "metadata $key = ${text?.take(80) ?: runCatching { md.getLong(key).toString() }.getOrDefault("(nao-texto)")}")
                }
            }
            if (args.getString("onlymeta") != null) return
            target.transportControls.setPlaybackSpeed(speed)
            Thread.sleep(2500)
            val after = target.playbackState
            Log.i(TAG, "$pkg depois de pedir $speed: estado=${after?.state} speed=${after?.playbackSpeed}")
        } finally {
            ui.dropShellPermissionIdentity()
        }
    }

    private companion object { const val TAG = "SpeedProbe" }
}
