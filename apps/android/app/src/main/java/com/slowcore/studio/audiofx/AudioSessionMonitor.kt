package com.slowcore.studio.audiofx

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.audiofx.AudioEffect
import android.os.Process
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.concurrent.TimeUnit

/**
 * Detecta, sem root, as sessões de áudio de outros apps para aplicar efeitos:
 *
 * 1. **Automática:** escuta os broadcasts oficiais OPEN/CLOSE_AUDIO_EFFECT_CONTROL_SESSION
 *    que players de música enviam para equalizadores.
 * 2. **Mix global (opcional):** sem nenhum anúncio, usa a sessão 0 se o usuário ativar
 *    e o aparelho permitir (o motor trata a recusa do sistema sem travar).
 * 3. **Avançada (opcional):** se o usuário conceder a permissão DUMP via ADB/Shizuku,
 *    lê os players ativos no `dumpsys audio`. Nunca é exigida para usar o app.
 */
class AudioSessionMonitor(
    private val context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onSessionsChanged(target: AudioSessionInfo?, all: List<AudioSessionInfo>)
    }

    private val registry = AudioSessionRegistry(context.packageName)
    private var registered = false

    /** Camada 2: liga/desliga o uso do mix global quando nenhum player se anunciar. */
    @Volatile
    var globalMixFallback: Boolean = false
        set(value) {
            field = value
            notifyListener()
        }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR_BAD_VALUE)
            val packageName = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
            val changed = synchronized(registry) {
                when (intent.action) {
                    AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION ->
                        registry.onOpen(sessionId, packageName)
                    AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION ->
                        registry.onClose(sessionId)
                    else -> false
                }
            }
            if (changed) notifyListener()
        }
    }

    fun start() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        // Os anúncios vêm de outros apps: o receptor precisa ser exportado
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        registered = true
        notifyListener()
    }

    fun stop() {
        if (!registered) return
        runCatching { context.unregisterReceiver(receiver) }
        registered = false
        synchronized(registry) { registry.clear() }
    }

    fun currentTarget(): AudioSessionInfo? = synchronized(registry) { registry.resolveTarget(globalMixFallback) }

    fun activeSessions(): List<AudioSessionInfo> = synchronized(registry) { registry.active() }

    /** Camada 3 disponível? (o usuário concedeu DUMP via `adb shell pm grant`). */
    fun isAdvancedDetectionGranted(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.DUMP) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Camada 3: consulta os players ativos. Faz I/O — chame fora da thread principal.
     * Sem a permissão, não faz nada e retorna lista vazia.
     */
    fun refreshAdvanced(): List<AudioSessionInfo> {
        if (!isAdvancedDetectionGranted()) return emptyList()
        val text = readDumpsysAudio() ?: return emptyList()
        val found = DumpsysPlaybackParser
            .activeMediaSessions(DumpsysPlaybackParser.parse(text), Process.myUid())
            .map { entry ->
                AudioSessionInfo(
                    sessionId = entry.sessionId,
                    packageName = context.packageManager.getNameForUid(entry.uid),
                    source = SessionSource.ADVANCED,
                )
            }
        synchronized(registry) { registry.replaceAdvanced(found) }
        notifyListener()
        return found
    }

    private fun readDumpsysAudio(): String? = try {
        val process = ProcessBuilder("dumpsys", "audio").redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().use { reader ->
            // Limite de segurança: a seção de players fica bem antes disso
            val buffer = CharArray(MAX_DUMPSYS_CHARS)
            val read = reader.read(buffer)
            if (read > 0) String(buffer, 0, read) else ""
        }
        process.waitFor(2, TimeUnit.SECONDS)
        process.destroy()
        text
    } catch (error: Exception) {
        Log.w(TAG, "Detecção avançada indisponível", error)
        null
    }

    /** Pode vir da thread principal (broadcast) ou da thread da Camada 3. */
    private fun notifyListener() {
        val (target, all) = synchronized(registry) {
            registry.resolveTarget(globalMixFallback) to registry.active()
        }
        listener.onSessionsChanged(target, all)
    }

    private companion object {
        const val TAG = "SlowCoreAudioFx"
        const val MAX_DUMPSYS_CHARS = 512_000
    }
}
