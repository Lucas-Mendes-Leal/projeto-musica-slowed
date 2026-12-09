package com.slowcore.studio.audiofx

/** De onde veio a sessão de áudio detectada. */
enum class SessionSource {
    /** Camada 1: o player anunciou a sessão (broadcast oficial de AudioEffect). */
    BROADCAST,

    /** Camada 2: mix global (sessão 0), quando o aparelho permite. */
    GLOBAL_MIX,

    /** Camada 3: detecção avançada opcional (permissão DUMP concedida via ADB/Shizuku). */
    ADVANCED,
}

data class AudioSessionInfo(
    val sessionId: Int,
    val packageName: String?,
    val source: SessionSource,
)

/**
 * Guarda as sessões de áudio abertas por outros apps (lógica pura, testável).
 * Ignora o próprio SlowCore e sessões inválidas.
 */
class AudioSessionRegistry(private val ownPackage: String) {
    private val sessions = LinkedHashMap<Int, AudioSessionInfo>()

    /** Registra sessão anunciada. Retorna true se for nova ou mudou. */
    fun onOpen(sessionId: Int, packageName: String?, source: SessionSource = SessionSource.BROADCAST): Boolean {
        if (sessionId <= 0) return false
        if (packageName != null && packageName == ownPackage) return false
        val info = AudioSessionInfo(sessionId, packageName, source)
        val previous = sessions.remove(sessionId)
        sessions[sessionId] = info // reinsere no fim = mais recente
        return previous != info
    }

    fun onClose(sessionId: Int): Boolean = sessions.remove(sessionId) != null

    fun active(): List<AudioSessionInfo> = sessions.values.toList()

    fun mostRecent(): AudioSessionInfo? = sessions.values.lastOrNull()

    /**
     * Sessão alvo dos efeitos: a mais recente anunciada; sem nenhuma, o mix global
     * (sessão 0) só se o usuário ativou a opção da Camada 2.
     */
    fun resolveTarget(globalMixFallback: Boolean): AudioSessionInfo? =
        mostRecent() ?: if (globalMixFallback) {
            AudioSessionInfo(0, null, SessionSource.GLOBAL_MIX)
        } else {
            null
        }

    /** Troca as sessões da Camada 3 pelas encontradas agora (mantém as de broadcast). */
    fun replaceAdvanced(found: List<AudioSessionInfo>) {
        sessions.values.removeAll { it.source == SessionSource.ADVANCED }
        found.forEach { onOpen(it.sessionId, it.packageName, SessionSource.ADVANCED) }
    }

    fun clear() = sessions.clear()
}

/**
 * Lê a seção "players:" do `dumpsys audio` (Camada 3). Formato real conferido
 * no Android 15, por exemplo:
 * `AudioPlaybackConfiguration piid:647 deviceId:59 type:android.media.AudioTrack
 *  u/pid:10177/16225 state:started attr:AudioAttributes: usage=USAGE_MEDIA ... sessionId:793`
 */
object DumpsysPlaybackParser {
    data class PlaybackEntry(
        val piid: Int,
        val uid: Int,
        val pid: Int,
        val state: String,
        val usage: String,
        val sessionId: Int,
    )

    private val linePattern = Regex(
        """AudioPlaybackConfiguration\s+piid:(\d+).*?u/pid:(\d+)/(\d+)\s+state:(\w+).*?usage=(\w+).*?session(?:Id)?:(\d+)""",
    )

    private val mediaUsages = setOf("USAGE_MEDIA", "USAGE_GAME", "USAGE_UNKNOWN")

    /**
     * Lê até [maxChars] ou o fim. Um único `read()` devolve só o que já chegou pelo pipe
     * (alguns KB), e a seção "players:" fica depois disso: o YouTube às vezes não era achado.
     */
    fun readUpTo(reader: java.io.Reader, maxChars: Int): String {
        val out = StringBuilder()
        val buffer = CharArray(8192)
        while (out.length < maxChars) {
            val read = reader.read(buffer, 0, minOf(buffer.size, maxChars - out.length))
            if (read < 0) break
            out.append(buffer, 0, read)
        }
        return out.toString()
    }

    fun parse(dumpsysText: String): List<PlaybackEntry> =
        dumpsysText.lineSequence()
            .mapNotNull { line -> linePattern.find(line) }
            .map { m ->
                val (piid, uid, pid, state, usage, session) = m.destructured
                PlaybackEntry(piid.toInt(), uid.toInt(), pid.toInt(), state, usage, session.toInt())
            }
            .distinctBy { it.piid }
            .toList()

    /** Players de música tocando agora, de outros apps, com sessão válida. */
    fun activeMediaSessions(entries: List<PlaybackEntry>, ownUid: Int): List<PlaybackEntry> =
        entries.filter {
            it.state == "started" && it.usage in mediaUsages && it.sessionId > 0 && it.uid != ownUid
        }
}
