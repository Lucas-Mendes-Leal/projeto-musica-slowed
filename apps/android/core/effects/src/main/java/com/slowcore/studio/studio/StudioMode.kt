package com.slowcore.studio.studio

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Estado do Modo Estúdio (Etapa 5C.4.1), compartilhado entre a Bolha, o pedido de captura e o
 * serviço (mesmo processo). Os ouvintes são chamados na thread principal.
 */
object StudioMode {

    enum class Status {
        OFF,
        ASKING,
        STARTING,
        ON,

        /** Usuário recusou a permissão de áudio ou a captura. */
        DENIED,

        /** Chegou só silêncio: o app bloqueia a cópia. */
        COPY_BLOCKED,

        /** App conhecido por bloquear a cópia (Spotify). */
        BLOCKED_APP,

        /** O app não informou a sessão de áudio, então não dá para silenciar o original. */
        NO_SESSION,

        /** A captura foi encerrada pelo sistema (ex.: "Parar" no ícone de captura). */
        CAPTURE_ENDED,
        ERROR,
        UNSUPPORTED,
    }

    data class State(
        val status: Status = Status.OFF,
        val semitones: Float = 0f,
        val appName: String? = null,
        /** Sessão do som do SlowCore enquanto ligado: a Bolha aplica Reverb/EQ nela. */
        val outputSessionId: Int? = null,
        /** Etapa 5C.4.2: o tom acompanha a velocidade escolhida no próprio app (YouTube). */
        val followAppSpeed: Boolean = false,
        /** Última velocidade lida do app (null = ainda não leu). */
        val appSpeed: Float? = null,
        /** Etapa 5C.4.3: Slowed de verdade (mais lento e grave) com a bomba de buffer; null = desligado. */
        val vinylSpeed: Float? = null,
        /** App de música alvo (para pausar/retomar na bomba de buffer). */
        val targetPackage: String? = null,
    ) {
        val active: Boolean get() = status == Status.ON || status == Status.STARTING || status == Status.ASKING
    }

    fun interface Listener {
        fun onStudioState(state: State)
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<Listener>()

    @Volatile
    var state = State()
        private set

    @Volatile
    internal var engine: StudioEngine? = null

    /** Filtro anti-chiado do catálogo, definido pela Bolha ao abrir (5C.4.4). */
    @Volatile
    var antiHissHz: Float = 16_000f

    /** Medidas do motor ligado (atraso etc.), ou null. */
    val stats: StudioEngine.Stats? get() = engine?.stats

    fun addListener(listener: Listener) = synchronized(listeners) { listeners += listener }

    fun removeListener(listener: Listener) = synchronized(listeners) { listeners -= listener }

    /**
     * Liga o Modo Estúdio para o app tocando ([sessionId] da sessão dele) com o tom pedido.
     * Abre o pedido de permissão/captura do Android. Chamar a partir da Bolha (janela visível).
     */
    fun request(
        context: Context,
        sessionId: Int?,
        packageName: String?,
        semitones: Float,
        followAppSpeed: Boolean = false,
        appSpeed: Float? = null,
        vinylSpeed: Float? = null,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            update(State(Status.UNSUPPORTED, semitones))
            return
        }
        when (StudioModePlanner.availability(sessionId, packageName)) {
            StudioModePlanner.Availability.BLOCKED_APP -> {
                update(State(Status.BLOCKED_APP, semitones, StudioModePlanner.blockedAppName(packageName)))
                return
            }
            StudioModePlanner.Availability.NO_SESSION -> {
                update(State(Status.NO_SESSION, semitones))
                return
            }
            StudioModePlanner.Availability.OK -> Unit
        }
        update(
            State(
                Status.ASKING,
                semitones,
                followAppSpeed = followAppSpeed,
                appSpeed = appSpeed,
                vinylSpeed = vinylSpeed,
                targetPackage = packageName,
            ),
        )
        val intent = Intent(context, StudioConsentActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(EXTRA_SESSION, sessionId ?: 0)
            .putExtra(EXTRA_SEMITONES, semitones)
        runCatching { context.startActivity(intent) }.onFailure {
            Log.w(TAG, "Não foi possível abrir o pedido de captura", it)
            update(State(Status.ERROR, semitones))
        }
    }

    /** Muda o tom ao vivo (ou só guarda, se ainda estiver ligando). Desliga o "seguir velocidade". */
    fun setPitch(semitones: Float) {
        engine?.setVinyl(null)
        engine?.setPitch(semitones)
        update(state.copy(semitones = semitones, followAppSpeed = false, vinylSpeed = null))
    }

    /**
     * Etapa 5C.4.3: Slowed de verdade, mais lento e mais grave juntos (como um disco). O tom vem
     * da própria velocidade, então o motor de tom fica em 0.
     */
    fun slowedReal(speed: Float) {
        val running = engine
        if (running != null && !running.setVinyl(speed)) return // sem controle do app
        running?.setPitch(0f)
        update(state.copy(semitones = 0f, followAppSpeed = false, vinylSpeed = VinylPlan.clampSpeed(speed)))
    }

    /**
     * Etapa 5C.4.2: tom = velocidade do app ([speed]; null mantém a última lida). Sem leitura
     * nenhuma fica em 0 (som normal).
     */
    fun followAppSpeed(speed: Float?) {
        val known = speed ?: state.appSpeed
        val semitones = StudioModePlanner.semitonesForAppSpeed(known) ?: 0f
        engine?.setVinyl(null)
        engine?.setPitch(semitones)
        update(state.copy(semitones = semitones, followAppSpeed = true, appSpeed = known, vinylSpeed = null))
    }

    /** O app de música trocou de sessão enquanto o Modo Estúdio está ligado. */
    fun retarget(sessionId: Int?) {
        if (sessionId != null && sessionId > 0) engine?.retarget(sessionId)
    }

    fun stop(context: Context) {
        if (!state.active) return
        runCatching { context.startService(Intent(context, StudioModeService::class.java).setAction(StudioModeService.ACTION_STOP)) }
            .onFailure { engine?.stop() }
    }

    internal fun update(next: State) {
        state = next
        val snapshot = synchronized(listeners) { listeners.toList() }
        main.post { snapshot.forEach { it.onStudioState(next) } }
    }

    internal const val EXTRA_SESSION = "com.slowcore.studio.studio.SESSION"
    internal const val EXTRA_SEMITONES = "com.slowcore.studio.studio.SEMITONES"
    internal const val EXTRA_RESULT_CODE = "com.slowcore.studio.studio.RESULT_CODE"
    internal const val EXTRA_RESULT_DATA = "com.slowcore.studio.studio.RESULT_DATA"
    private const val TAG = "SlowCoreStudio"
}
