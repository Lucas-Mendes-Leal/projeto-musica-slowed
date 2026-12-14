package com.slowcore.studio.bubble

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.slowcore.studio.EffectState
import com.slowcore.studio.MainActivity
import com.slowcore.studio.MediaCommandScript
import com.slowcore.studio.MediaControlBridge
import com.slowcore.studio.MediaPlaybackService
import com.slowcore.studio.R
import com.slowcore.studio.SleepTimerLogic
import com.slowcore.studio.SleepTimerMode
import com.slowcore.studio.SleepTimerSnapshot
import com.slowcore.studio.audiofx.AudioEffectEngine
import com.slowcore.studio.audiofx.AudioSessionInfo
import com.slowcore.studio.audiofx.AudioSessionMonitor
import com.slowcore.studio.audiofx.NativePresetSettings
import com.slowcore.studio.audiofx.PresetCatalog
import com.slowcore.studio.studio.StudioMode
import com.slowcore.studio.studio.StudioModePlanner
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Bolha Flutuante estilo Auto Clicker (Etapa 5B.2): aplica Reverb, Graves e EQ
 * no app de música aberto por cima, usando o motor AudioEffect nativo (5B.1).
 * Só roda enquanto o usuário quiser: notificação fixa com "Fechar bolha".
 */
class FloatingBubbleService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: BubblePrefs
    private lateinit var state: BubbleEffectState
    private lateinit var monitor: AudioSessionMonitor
    private val engine = AudioEffectEngine()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var advancedPoller: ScheduledExecutorService? = null
    private lateinit var rainPlayer: RainLoopPlayer
    private lateinit var mediaWatcher: MediaActivityWatcher
    private var activeMediaPlayers = 0

    private var bubbleView: View? = null
    private var panelView: View? = null
    private var panelMode: BubbleMode? = null
    private var panelTab: BubblePanelTab = BubblePanelTab.EFFECTS
    private var lastMode: BubbleMode = BubbleMode.OTHER_APPS
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var snapAnimator: ValueAnimator? = null
    private var target: AudioSessionInfo? = null
    private var lastStatus: AudioEffectEngine.Status? = null
    private var ready = false
    private var appHintReasonActive = false
    private lateinit var catalog: List<NativePresetSettings>
    private lateinit var appSpeedChips: List<BubbleChip>
    private lateinit var appAmbienceChips: List<BubbleChip>
    private val effectStateListener: (EffectState) -> Unit = {
        mainHandler.post { if (ready) applyEffects() }
    }
    private val playbackStateListener: () -> Unit = {
        mainHandler.post { if (ready) applyEffects() }
    }
    private val sleepTimerListener: (SleepTimerSnapshot) -> Unit = {
        mainHandler.post {
            if (!ready) return@post
            if (panelView != null && panelMode == BubbleMode.SLOWCORE) {
                refreshAppPanel(panelView!!, MediaControlBridge.effectState, relayout = true)
            }
            scheduleSleepTicker()
        }
    }
    private val sleepTicker = object : Runnable {
        override fun run() {
            val state = MediaPlaybackService.getSleepTimerState()
            if (!ready || panelView == null || panelMode != BubbleMode.SLOWCORE || state.mode != SleepTimerMode.DURATION) {
                return
            }
            refreshAppPanel(panelView!!, MediaControlBridge.effectState, relayout = false)
            mainHandler.postDelayed(this, LATENCY_TICK_MS)
        }
    }
    private val studioListener = StudioMode.Listener {
        applyEffects()
        scheduleSpeedFollow()
        scheduleLatencyTicker()
    }

    /** Etapa 5C.4.2: lê a velocidade do app a cada [SPEED_POLL_MS] enquanto segue a velocidade. */
    private val speedFollower = object : Runnable {
        override fun run() {
            val studio = StudioMode.state
            if (!ready || !studio.active || !studio.followAppSpeed) return
            val speed = NowPlayingReader.readSpeed(this@FloatingBubbleService, target?.packageName)
            if (speed != null && speed != studio.appSpeed) StudioMode.followAppSpeed(speed)
            mainHandler.postDelayed(this, SPEED_POLL_MS)
        }
    }

    private val themedContext: Context by lazy {
        ContextThemeWrapper(this, R.style.Theme_SlowCoreStudio)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // Android 14+: chamar startForeground logo, com o tipo declarado no manifesto
        startInForeground()
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "Sem permissão de sobreposição; encerrando a Bolha")
            stopSelf()
            return
        }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = BubblePrefs(this)
        catalog = PresetCatalog.load(this)
        appSpeedChips = BubbleMode.speedChips(catalog)
        appAmbienceChips = BubbleMode.ambienceChips(catalog)
        StudioMode.antiHissHz = StudioModePlanner.antiHissHz(catalog)
        state = BubbleEffectState(catalog)
        prefs.loadSnapshot()?.let { state.restore(it) }

        monitor = AudioSessionMonitor(
            this,
            object : AudioSessionMonitor.Listener {
                override fun onSessionsChanged(target: AudioSessionInfo?, all: List<AudioSessionInfo>) {
                    mainHandler.post { onTargetChanged(target) }
                }
            },
        )
        monitor.globalMixFallback = prefs.globalMixFallback
        rainPlayer = RainLoopPlayer(this)
        mediaWatcher = MediaActivityWatcher(this) { count -> onMediaActivity(count) }
        ready = true
        isRunning = true
        StudioMode.addListener(studioListener)
        MediaControlBridge.addEffectStateListener(effectStateListener)
        MediaPlaybackService.addPlaybackStateListener(playbackStateListener)
        MediaPlaybackService.addSleepTimerListener(sleepTimerListener)
        monitor.start()
        mediaWatcher.start(mainHandler)
        startAdvancedPollingIfGranted()
        showBubble()
        applyEffects()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!ready) return START_NOT_STICKY
        when (intent?.action) {
            ACTION_CLOSE -> stopSelf()
            ACTION_EXPAND -> {
                isAutoOpened = false
                expand()
            }
            ACTION_AUTO_START -> Unit
            ACTION_REFRESH_OPTIONS -> {
                monitor.globalMixFallback = prefs.globalMixFallback
                startAdvancedPollingIfGranted()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        isAutoOpened = false
        if (ready) {
            prefs.saveSnapshot(state.toSnapshot())
            snapAnimator?.cancel()
            removeView(panelView)
            removeView(bubbleView)
            panelView = null
            bubbleView = null
            advancedPoller?.shutdownNow()
            advancedPoller = null
            monitor.stop()
            mediaWatcher.stop()
            rainPlayer.release()
            StudioMode.removeListener(studioListener)
            MediaControlBridge.removeEffectStateListener(effectStateListener)
            MediaPlaybackService.removePlaybackStateListener(playbackStateListener)
            MediaPlaybackService.removeSleepTimerListener(sleepTimerListener)
            StudioMode.stop(this) // fechar a Bolha desliga tudo
        }
        engine.release()
        mainHandler.removeCallbacksAndMessages(null)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!ready) return
        if (panelView != null) {
            collapse()
        } else {
            bubbleParams?.let { snapBubble(it, animate = false) }
        }
    }

    // ---------- Efeitos ----------

    private fun onTargetChanged(newTarget: AudioSessionInfo?) {
        if (!ready) return
        if (newTarget == target) return
        target = newTarget
        // Modo Estúdio ligado: o app trocou de sessão, silenciar a nova (nunca a do SlowCore)
        val studio = StudioMode.state
        if (studio.status == StudioMode.Status.ON && newTarget != null && newTarget.sessionId != studio.outputSessionId) {
            StudioMode.retarget(newTarget.sessionId)
        }
        applyEffects()
    }

    /**
     * Sessão onde ficam Reverb/Graves/EQ: a do app de música (Camada A) ou, com o Modo Estúdio
     * ligado, a do som do SlowCore (o original está mudo).
     */
    private fun effectSessionId(): Int? {
        val studio = StudioMode.state
        if (studio.status == StudioMode.Status.ON && studio.outputSessionId != null) return studio.outputSessionId
        return target?.sessionId
    }

    private fun currentMode(): BubbleMode =
        BubbleMode.choose(
            appSessionActive = MediaPlaybackService.hasAppSession,
            appPlaying = MediaPlaybackService.isAppPlaying,
            otherAppPlaying = otherMediaPlaying(),
        )

    private fun applyEffects() {
        if (!ready) return
        if (BubbleAutoShow.shouldCloseOnPlaybackEnded(isAutoOpened, MediaPlaybackService.hasAppSession)) {
            stopSelf()
            return
        }
        val mode = currentMode()
        lastMode = mode
        if (BubbleMode.shouldApplyNativeEffects(mode)) {
            val sessionId = effectSessionId()
            val plan = state.plan()
            lastStatus = if (sessionId == null || !plan.active) {
                engine.release()
                null
            } else {
                engine.apply(sessionId, plan)
            }
            updateRain()
        } else {
            // Fase 11: no SlowCore o efeito já roda na página; não aplicar AudioEffect nativo por cima
            engine.release()
            lastStatus = null
            rainPlayer.update(null, 0f, false)
        }
        if (panelView != null && panelMode != mode) {
            reopenPanelForMode(mode)
        } else {
            refreshUi()
        }
        updateNotification()
    }

    // ---------- Chuva ao lado da música (Etapa 8.2) ----------

    private fun onMediaActivity(count: Int) {
        if (!ready) return
        activeMediaPlayers = count
        if (currentMode() != lastMode) {
            applyEffects()
        } else {
            updateRain()
            refreshUi(relayout = false)
        }
        // O player do SlowCore avisa o próprio estado um pouco depois do som parar: confere de novo.
        mainHandler.removeCallbacks(rainRecheck)
        mainHandler.postDelayed(rainRecheck, RAIN_RECHECK_MS)
    }

    private val rainRecheck = Runnable {
        if (!ready) return@Runnable
        activeMediaPlayers = mediaWatcher.current()
        if (currentMode() != lastMode) {
            applyEffects()
        } else {
            updateRain()
            refreshUi(relayout = false)
        }
    }

    private fun otherMediaPlaying(): Boolean =
        RainLoop.otherMediaPlaying(activeMediaPlayers, MediaPlaybackService.isAppPlaying)

    private fun updateRain() {
        if (!ready) return
        val loop = state.rainLoop()
        val play = RainLoop.shouldPlay(loop, state.enabled, state.rainLevel, otherMediaPlaying())
        rainPlayer.update(loop, state.rainGain(), play)
    }

    private fun startAdvancedPollingIfGranted() {
        if (advancedPoller != null || !monitor.isAdvancedDetectionGranted()) return
        advancedPoller = Executors.newSingleThreadScheduledExecutor().also { executor ->
            executor.scheduleWithFixedDelay(
                { runCatching { monitor.refreshAdvanced() } },
                0,
                ADVANCED_POLL_SECONDS,
                TimeUnit.SECONDS,
            )
        }
    }

    // ---------- Janelas ----------

    private fun overlayType(): Int = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    /**
     * Janelas sobrepostas são posicionadas a partir do canto da área livre
     * (abaixo da barra de status), então x/y vão de 0 até a largura/altura dela.
     */
    private fun screenWidth(): Int = usableArea().width()

    /** Área da tela sem barra de status, barra de navegação e recorte da câmera. */
    private fun usableArea(): Rect {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            val bounds = metrics.bounds
            return Rect(insets.left, insets.top, bounds.width() - insets.right, bounds.height() - insets.bottom)
        }
        val dm = resources.displayMetrics
        return Rect(0, 0, dm.widthPixels, dm.heightPixels)
    }

    private fun dp(value: Int): Int = BubblePanelViews.dp(this, value)

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    private fun showBubble() {
        val view = LayoutInflater.from(themedContext).inflate(R.layout.bubble_collapsed, null)
        val size = dp(BUBBLE_SIZE_DP)
        val saved = prefs.loadPosition()
        val params = WindowManager.LayoutParams(
            size,
            size,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = saved?.first ?: (screenWidth() - size - dp(EDGE_MARGIN_DP))
            y = saved?.second ?: (usableArea().height() / 3)
        }
        view.setOnClickListener { expand() }
        view.setOnTouchListener(BubbleDragListener(params))
        if (!addView(view, params)) {
            stopSelf()
            return
        }
        bubbleView = view
        bubbleParams = params
        snapBubble(params, animate = false)
        refreshUi()
    }

    private inner class BubbleDragListener(
        private val params: WindowManager.LayoutParams,
    ) : View.OnTouchListener {
        private val touchSlop = ViewConfiguration.get(this@FloatingBubbleService).scaledTouchSlop
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    view.isPressed = true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                        view.isPressed = false
                    }
                    if (dragging) {
                        params.x = startX + dx.roundToInt()
                        params.y = startY + dy.roundToInt()
                        updateLayout(view, params)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    view.isPressed = false
                    if (dragging) snapBubble(params, animate = true) else view.performClick()
                }
                MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    if (dragging) snapBubble(params, animate = true)
                }
            }
            return true
        }
    }

    /** Encaixe magnético suave na borda mais próxima. */
    private fun snapBubble(params: WindowManager.LayoutParams, animate: Boolean) {
        val view = bubbleView ?: return
        val margin = dp(EDGE_MARGIN_DP)
        val targetX = BubbleSnap.snapX(params.x, params.width, screenWidth(), margin)
        val area = usableArea()
        params.y = BubbleSnap.clampY(params.y, params.height, 0, area.height(), margin)
        snapAnimator?.cancel()
        if (!animate) {
            params.x = targetX
            updateLayout(view, params)
            prefs.savePosition(params.x, params.y)
            return
        }
        snapAnimator = ValueAnimator.ofInt(params.x, targetX).apply {
            duration = SNAP_DURATION_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                params.x = it.animatedValue as Int
                updateLayout(view, params)
            }
            start()
        }
        prefs.savePosition(targetX, params.y)
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    private fun buildPanelView(mode: BubbleMode): View {
        val layoutRes = if (mode == BubbleMode.SLOWCORE) R.layout.bubble_panel_app else R.layout.bubble_panel
        val view = LayoutInflater.from(themedContext).inflate(layoutRes, null)
        if (mode == BubbleMode.SLOWCORE) bindAppPanel(view) else bindPanel(view)
        // Toque fora do card = minimizar (não rouba toques do app de baixo)
        view.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                collapse()
                true
            } else {
                false
            }
        }
        return view
    }

    private fun panelWidthPx(): Int {
        val density = resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        val screenWidthDp = (screenWidth() / density).toInt()
        return dp(
            BubbleSnap.panelWidthDp(
                baseWidthDp = PANEL_WIDTH_DP,
                fontScale = resources.configuration.fontScale,
                screenWidthDp = screenWidthDp,
                marginDp = EDGE_MARGIN_DP,
            ),
        )
    }

    private fun expand() {
        if (panelView != null || bubbleView == null) return
        val bubble = bubbleParams ?: return
        val mode = currentMode()
        lastMode = mode
        val view = buildPanelView(mode)
        // Preenche textos/avisos antes de medir: a altura depende deles
        appHintReasonActive = false
        panelTab = BubblePanelTab.EFFECTS
        panelMode = mode
        panelView = view
        refreshUi(relayout = false)
        scheduleLatencyTicker()
        scheduleSleepTicker()

        val margin = dp(EDGE_MARGIN_DP)
        val panelWidth = panelWidthPx()
        val params = WindowManager.LayoutParams(
            panelWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = BubbleSnap.panelX(bubble.x, bubble.width, panelWidth, screenWidth(), margin)
            y = bubble.y
        }
        fitPanel(view, params)
        if (!addView(view, params)) {
            panelView = null
            panelMode = null
            return
        }
        panelParams = params
        removeView(bubbleView)
    }

    /** Troca entre o painel "SlowCore" e o de "Outros apps" mantendo o card aberto no mesmo lugar. */
    private fun reopenPanelForMode(mode: BubbleMode) {
        val oldPanel = panelView ?: return
        val oldParams = panelParams ?: return
        val view = buildPanelView(mode)
        mainHandler.removeCallbacks(restoreAppHint)
        appHintReasonActive = false
        panelTab = BubblePanelTab.EFFECTS
        panelMode = mode
        panelView = view
        refreshUi(relayout = false)
        scheduleLatencyTicker()
        scheduleSleepTicker()

        val panelWidth = panelWidthPx()
        val bubble = bubbleParams
        val newParams = WindowManager.LayoutParams(
            panelWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            oldParams.flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = oldParams.gravity
            x = if (bubble != null) {
                BubbleSnap.panelX(bubble.x, bubble.width, panelWidth, screenWidth(), dp(EDGE_MARGIN_DP))
            } else {
                oldParams.x.coerceIn(0, maxOf(0, screenWidth() - panelWidth))
            }
            y = oldParams.y
        }
        fitPanel(view, newParams)
        removeView(oldPanel)
        if (!addView(view, newParams)) {
            panelView = null
            panelParams = null
            panelMode = null
            return
        }
        panelParams = newParams
    }

    /** Mede o card e o mantém inteiro dentro da área livre (acima da barra de navegação). */
    private fun fitPanel(view: View, params: WindowManager.LayoutParams) {
        val margin = dp(EDGE_MARGIN_DP)
        val areaHeight = usableArea().height()
        val maxHeight = areaHeight - margin * 2
        view.measure(
            View.MeasureSpec.makeMeasureSpec(params.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val height = minOf(view.measuredHeight, maxHeight)
        params.height = height
        params.y = BubbleSnap.clampY(params.y, height, 0, areaHeight, margin)
    }

    private fun collapse() {
        val panel = panelView ?: return
        mainHandler.removeCallbacks(restoreAppHint)
        mainHandler.removeCallbacks(sleepTicker)
        appHintReasonActive = false
        removeView(panel)
        panelView = null
        panelParams = null
        panelMode = null
        val bubble = bubbleView
        val params = bubbleParams
        if (bubble != null && params != null && bubble.parent == null) {
            if (addView(bubble, params)) snapBubble(params, animate = false)
        }
        refreshUi()
    }

    private fun populateTwoColumnGrid(
        grid: LinearLayout,
        chips: List<BubbleChip>,
        createView: (BubbleChip) -> TextView,
    ) = BubblePanelViews.populateTwoColumnGrid(themedContext, grid, chips, createView)

    private fun bindPanel(view: View) {
        ViewCompat.setAccessibilityHeading(view.findViewById(R.id.panelTitle), true)
        view.findViewById<TextView>(R.id.btnToggle).setOnClickListener {
            state.setEnabled(!state.enabled)
            persistAndApply()
        }
        populateTwoColumnGrid(view.findViewById(R.id.chipGrid), state.chips, ::createChip)

        view.findViewById<SeekBar>(R.id.sliderEcho).setOnSeekBarChangeListener(
            sliderListener { progress -> state.setEchoPercent(progress) },
        )
        view.findViewById<SeekBar>(R.id.sliderBass).setOnSeekBarChangeListener(
            sliderListener { progress -> state.setBassDb(progress / 2f + BubbleEffectState.MIN_BASS_DB) },
        )
        view.findViewById<SeekBar>(R.id.sliderRain).apply {
            max = RainLoop.LEVEL_STEPS
            setOnSeekBarChangeListener(
                sliderListener { progress -> state.setRainPercent(progress * 100 / RainLoop.LEVEL_STEPS) },
            )
        }
        val handoffRow = view.findViewById<LinearLayout>(R.id.handoffRow)
        WebHandoffPlanner.HANDOFF_PRESETS.forEachIndexed { index, (presetId, label) ->
            handoffRow.addView(
                createHandoffChip(presetId, label),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = dp(6)
                },
            )
        }
        val studioRow = view.findViewById<LinearLayout>(R.id.studioRow)
        StudioModePlanner.pitchChips(catalog).forEachIndexed { index, chip ->
            studioRow.addView(
                createStudioChip(chip),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = dp(6)
                },
            )
        }
        view.findViewById<TextView>(R.id.btnStudioFollow).setOnClickListener { onStudioFollow() }
        val slowedReal = StudioModePlanner.slowedRealSpeed(catalog)
        view.findViewById<TextView>(R.id.btnStudioSlowedReal).apply {
            if (slowedReal == null) {
                visibility = View.GONE
            } else {
                text = getString(R.string.studio_slowed_real_button, StudioModePlanner.formatSpeed(slowedReal))
                setOnClickListener { onStudioSlowedReal(slowedReal) }
            }
        }
        view.findViewById<TextView>(R.id.btnStudioOff).setOnClickListener { StudioMode.stop(this) }
        view.findViewById<TextView>(R.id.btnCollapse).setOnClickListener { collapse() }
        view.findViewById<TextView>(R.id.extTabEffects).setOnClickListener {
            selectPanelTab(BubblePanelTab.EFFECTS)
        }
        view.findViewById<TextView>(R.id.extTabMore).setOnClickListener {
            selectPanelTab(BubblePanelTab.MORE)
        }
        view.findViewById<TextView>(R.id.btnMinimize).setOnClickListener { collapse() }
        view.findViewById<TextView>(R.id.btnClose).setOnClickListener { stopSelf() }
    }

    private fun bindAppPanel(view: View) {
        ViewCompat.setAccessibilityHeading(view.findViewById(R.id.appPanelTitle), true)
        view.findViewById<TextView>(R.id.appBtnCollapse).setOnClickListener { collapse() }
        view.findViewById<TextView>(R.id.appTabEffects).setOnClickListener {
            selectPanelTab(BubblePanelTab.EFFECTS)
        }
        view.findViewById<TextView>(R.id.appTabMore).setOnClickListener {
            selectPanelTab(BubblePanelTab.MORE)
        }
        populateTwoColumnGrid(view.findViewById(R.id.appSpeedGrid), appSpeedChips, ::createAppSpeedChip)
        populateTwoColumnGrid(view.findViewById(R.id.appAmbienceGrid), appAmbienceChips, ::createAppAmbienceChip)
        view.findViewById<TextView>(R.id.appSleepBtn15).setOnClickListener {
            MediaPlaybackService.startSleepTimerMinutes(15)
        }
        view.findViewById<TextView>(R.id.appSleepBtn30).setOnClickListener {
            MediaPlaybackService.startSleepTimerMinutes(30)
        }
        view.findViewById<TextView>(R.id.appSleepBtn60).setOnClickListener {
            MediaPlaybackService.startSleepTimerMinutes(60)
        }
        view.findViewById<TextView>(R.id.appSleepBtnEnd).setOnClickListener {
            MediaPlaybackService.startSleepTimerEndOfTrack()
        }
        view.findViewById<TextView>(R.id.appBtnSleepOff).setOnClickListener {
            MediaPlaybackService.cancelSleepTimer()
        }
        view.findViewById<TextView>(R.id.appBtnMinimize).setOnClickListener { collapse() }
        view.findViewById<TextView>(R.id.appBtnClose).setOnClickListener { stopSelf() }
    }

    private fun createAppSpeedChip(chip: BubbleChip): TextView =
        BubblePanelViews.createChipView(
            context = themedContext,
            tag = APP_SPEED_TAG_PREFIX + chip.presetId,
            label = chip.label,
        ) {
            val cmd = MediaCommandScript.setPresetCommand(chip.presetId) ?: return@createChipView
            if (!MediaControlBridge.dispatch(cmd)) {
                showAppHintReason(getString(R.string.bubble_app_unavailable))
            }
        }

    private fun createAppAmbienceChip(chip: BubbleChip): TextView =
        BubblePanelViews.createChipView(
            context = themedContext,
            tag = APP_AMBIENCE_TAG_PREFIX + chip.presetId,
            label = chip.label,
        ) {
            val blocked = MediaControlBridge.effectState.blockedReason(chip.presetId)
            if (blocked != null) {
                showAppHintReason(blocked)
                return@createChipView
            }
            val cmd = MediaCommandScript.toggleAmbienceCommand(chip.presetId) ?: return@createChipView
            if (!MediaControlBridge.dispatch(cmd)) {
                showAppHintReason(getString(R.string.bubble_app_unavailable))
            }
        }

    private fun selectPanelTab(nextTab: BubblePanelTab) {
        if (panelTab == nextTab) return
        panelTab = nextTab
        val panel = panelView ?: return
        val mode = panelMode ?: return
        applyCurrentTab(panel, mode)
        relayoutPanelIfNeeded(panel, relayout = true)
    }

    private fun applyCurrentTab(panel: View, mode: BubbleMode) {
        val selectedDesc = getString(R.string.bubble_chip_selected)
        if (mode == BubbleMode.SLOWCORE) {
            val effectsTab = panel.findViewById<TextView>(R.id.appTabEffects) ?: return
            val moreTab = panel.findViewById<TextView>(R.id.appTabMore) ?: return
            val effectsSection = panel.findViewById<View>(R.id.appSectionEffects) ?: return
            val moreSection = panel.findViewById<View>(R.id.appSectionMore) ?: return
            BubblePanelViews.applyTabSelection(
                panelTab,
                effectsTab,
                moreTab,
                effectsSection,
                moreSection,
                selectedDesc,
            )
        } else {
            val effectsTab = panel.findViewById<TextView>(R.id.extTabEffects) ?: return
            val moreTab = panel.findViewById<TextView>(R.id.extTabMore) ?: return
            val effectsSection = panel.findViewById<View>(R.id.extSectionEffects) ?: return
            val moreSection = panel.findViewById<View>(R.id.extSectionMore) ?: return
            BubblePanelViews.applyTabSelection(
                panelTab,
                effectsTab,
                moreTab,
                effectsSection,
                moreSection,
                selectedDesc,
            )
        }
    }

    private fun showAppHintReason(reason: String) {
        val hint = panelView?.findViewById<TextView>(R.id.appAmbienceHint) ?: return
        mainHandler.removeCallbacks(restoreAppHint)
        appHintReasonActive = true
        hint.visibility = View.VISIBLE
        hint.text = "⚠ $reason"
        hint.setTextColor(ContextCompat.getColor(this, R.color.studio_amber))
        hint.announceForAccessibility(reason)
        mainHandler.postDelayed(restoreAppHint, CHIP_REASON_MS)
    }

    private val restoreAppHint = Runnable {
        appHintReasonActive = false
        updateAppAmbienceHint(panelView, MediaControlBridge.effectState)
    }

    private fun updateAppAmbienceHint(panel: View?, effect: EffectState) {
        val hint = panel?.findViewById<TextView>(R.id.appAmbienceHint) ?: return
        if (effect.effectsLimited) {
            hint.visibility = View.VISIBLE
            hint.setText(R.string.bubble_app_limited_notice)
            hint.setTextColor(ContextCompat.getColor(this, R.color.studio_amber))
        } else {
            hint.visibility = View.GONE
            hint.setText(R.string.bubble_app_ambience_hint)
            hint.setTextColor(ContextCompat.getColor(this, R.color.studio_muted))
        }
    }

    private fun createChip(chip: BubbleChip): TextView =
        BubblePanelViews.createChipView(
            context = themedContext,
            tag = chip.presetId,
            label = chip.label,
        ) {
            if (chip.isAmbience) {
                // Fase 8: até 2 ambientes; chip apagado só explica por quê
                val reason = state.toggleAmbience(chip.presetId)
                if (reason != null) {
                    showChipReason(reason)
                    return@createChipView
                }
            } else {
                state.selectPreset(chip.presetId)
            }
            if (!state.enabled) state.setEnabled(true)
            persistAndApply()
        }

    /**
     * Fase 8: o motivo do chip apagado aparece na linha da dica, dentro do painel (um Toast
     * ficaria escondido atrás da Bolha), e volta à dica depois de alguns segundos.
     */
    private fun showChipReason(reason: String) {
        val hint = panelView?.findViewById<TextView>(R.id.chipHint) ?: return
        mainHandler.removeCallbacks(restoreChipHint)
        hint.visibility = View.VISIBLE
        hint.text = "⚠ $reason"
        hint.setTextColor(ContextCompat.getColor(this, R.color.studio_amber))
        hint.announceForAccessibility(reason)
        mainHandler.postDelayed(restoreChipHint, CHIP_REASON_MS)
    }

    private val restoreChipHint = Runnable {
        panelView?.findViewById<TextView>(R.id.chipHint)?.apply {
            visibility = View.GONE
            setText(R.string.bubble_chips_hint)
            setTextColor(ContextCompat.getColor(context, R.color.studio_muted))
        }
    }

    private fun sliderListener(onUserChange: (Int) -> Unit): SeekBar.OnSeekBarChangeListener =
        BubblePanelViews.createSeekBarListener(
            onUserChange = { progress ->
                onUserChange(progress)
                if (!state.enabled) state.setEnabled(true)
                applyEffects()
            },
            onRelease = { prefs.saveSnapshot(state.toSnapshot()) },
        )

    private fun persistAndApply() {
        prefs.saveSnapshot(state.toSnapshot())
        applyEffects()
    }

    private fun createStudioChip(chip: StudioModePlanner.PitchChip): TextView =
        BubblePanelViews.createChipView(
            context = themedContext,
            tag = STUDIO_TAG_PREFIX + chip.presetId,
            label = chip.label,
            horizontalPaddingDp = 4,
            textSizeSp = 12f,
            contentDescription = getString(R.string.studio_chip_a11y, chip.label),
        ) { onStudioChip(chip) }

    /** Etapa 5C.4.1: com o Modo Estúdio ligado muda o tom na hora; desligado, pede para ligar. */
    private fun onStudioChip(chip: StudioModePlanner.PitchChip) {
        val studio = StudioMode.state
        if (studio.status == StudioMode.Status.ON || studio.status == StudioMode.Status.STARTING) {
            StudioMode.setPitch(chip.semitones)
            return
        }
        if (studio.status == StudioMode.Status.ASKING) return
        val current = target
        StudioMode.request(this, current?.sessionId, current?.packageName, chip.semitones)
        // o aviso de captura do Android aparece por cima: recolhe o card para não atrapalhar
        if (StudioMode.state.status == StudioMode.Status.ASKING) collapse()
    }

    /** Etapa 5C.4.2: "Seguir a velocidade do app" — liga o Modo Estúdio ou passa a seguir. */
    private fun onStudioFollow() {
        val current = target
        val speed = NowPlayingReader.readSpeed(this, current?.packageName)
        val studio = StudioMode.state
        when (studio.status) {
            StudioMode.Status.ON, StudioMode.Status.STARTING -> StudioMode.followAppSpeed(speed)
            StudioMode.Status.ASKING -> Unit
            else -> {
                val semitones = StudioModePlanner.semitonesForAppSpeed(speed) ?: 0f
                StudioMode.request(this, current?.sessionId, current?.packageName, semitones, followAppSpeed = true, appSpeed = speed)
                if (StudioMode.state.status == StudioMode.Status.ASKING) collapse()
            }
        }
    }

    /** Etapa 5C.4.3: Slowed de verdade. Precisa do acesso "ver a música" para pausar/retomar o app. */
    private fun onStudioSlowedReal(speed: Float) {
        if (!NowPlayingReader.hasAccess(this)) {
            Toast.makeText(this, R.string.studio_slowed_real_needs_access, Toast.LENGTH_LONG).show()
            return
        }
        val current = target
        when (StudioMode.state.status) {
            StudioMode.Status.ON, StudioMode.Status.STARTING -> StudioMode.slowedReal(speed)
            StudioMode.Status.ASKING -> Unit
            else -> {
                StudioMode.request(this, current?.sessionId, current?.packageName, 0f, vinylSpeed = speed)
                if (StudioMode.state.status == StudioMode.Status.ASKING) collapse()
            }
        }
    }

    /** 5C.4.4: com o card aberto e o Modo Estúdio ligado, atualiza o atraso medido a cada 1 s. */
    private val latencyTicker = object : Runnable {
        override fun run() {
            if (!ready || panelView == null || StudioMode.state.status != StudioMode.Status.ON) return
            refreshUi(relayout = false)
            mainHandler.postDelayed(this, LATENCY_TICK_MS)
        }
    }

    private fun scheduleLatencyTicker() {
        mainHandler.removeCallbacks(latencyTicker)
        if (ready && panelView != null && StudioMode.state.status == StudioMode.Status.ON) {
            mainHandler.postDelayed(latencyTicker, LATENCY_TICK_MS)
        }
    }

    private fun scheduleSpeedFollow() {
        mainHandler.removeCallbacks(speedFollower)
        val studio = StudioMode.state
        if (ready && studio.active && studio.followAppSpeed) mainHandler.postDelayed(speedFollower, SPEED_POLL_MS)
    }

    private fun studioOnText(studio: StudioMode.State): String {
        studio.vinylSpeed?.let { return getString(R.string.studio_status_slowed_real, StudioModePlanner.formatSpeed(it)) }
        val latency = StudioMode.stats?.latencyMs?.let {
            " " + getString(R.string.studio_latency, StudioModePlanner.formatSeconds(it))
        } ?: ""
        return studioLiveText(studio) + latency
    }

    private fun studioLiveText(studio: StudioMode.State): String {
        if (!studio.followAppSpeed) {
            return getString(R.string.studio_status_on, StudioModePlanner.formatSemitones(studio.semitones))
        }
        val speed = studio.appSpeed
        return when {
            !NowPlayingReader.hasAccess(this) -> getString(R.string.studio_status_following_no_access)
            speed == null -> getString(R.string.studio_status_following_waiting)
            else -> getString(
                R.string.studio_status_following,
                StudioModePlanner.formatSpeed(speed),
                StudioModePlanner.formatSemitones(studio.semitones),
            )
        }
    }

    private fun studioStatusText(studio: StudioMode.State): String = when (studio.status) {
        StudioMode.Status.OFF -> getString(R.string.studio_status_off)
        StudioMode.Status.ASKING -> getString(R.string.studio_status_asking)
        StudioMode.Status.STARTING -> getString(R.string.studio_status_starting)
        StudioMode.Status.ON -> studioOnText(studio)
        StudioMode.Status.DENIED -> getString(R.string.studio_status_denied)
        StudioMode.Status.COPY_BLOCKED -> getString(R.string.studio_status_copy_blocked)
        StudioMode.Status.BLOCKED_APP -> getString(R.string.studio_status_blocked_app, studio.appName ?: "app")
        StudioMode.Status.NO_SESSION -> getString(
            if (monitor.isAdvancedDetectionGranted()) R.string.studio_status_no_session else R.string.studio_status_no_session_advanced,
        )
        StudioMode.Status.CAPTURE_ENDED -> getString(R.string.studio_status_capture_ended)
        StudioMode.Status.ERROR -> getString(R.string.studio_status_error)
        StudioMode.Status.UNSUPPORTED -> getString(R.string.studio_status_unsupported)
    }

    private fun createHandoffChip(presetId: String, label: String): TextView =
        BubblePanelViews.createChipView(
            context = themedContext,
            label = label,
            horizontalPaddingDp = 4,
            textSizeSp = 13f,
            maxLines = 2,
            textColorRes = R.color.studio_violet_light,
            bold = true,
            contentDescription = getString(R.string.bubble_handoff_a11y, label),
        ) { handoffToSlowCore(presetId, label) }

    /**
     * Etapa 5C.1: sem root ninguém muda a velocidade de outro app, então a mesma música
     * passa a tocar no player do SlowCore (aba YouTube / YouTube Music), já com o preset.
     */
    private fun handoffToSlowCore(presetId: String, label: String) {
        val nowPlaying = NowPlayingReader.read(this)
        val info = nowPlaying?.second ?: NowPlayingInfo(
            packageName = target?.packageName,
            title = null,
            artist = null,
        )
        // Fase 8: leva os ambientes escolhidos na Bolha (até 2) junto com a velocidade
        val ambiences = WebHandoffPlanner.ambiencesFromBubble(state.selectedPresetId, state.enabled)
        val handoff = WebHandoffPlanner.plan(info, presetId, ambiences.getOrNull(0), ambiences.getOrNull(1))
        val fullLabel = (listOf(label) + listOfNotNull(handoff.ambienceId, handoff.secondAmbienceId)
            .map { state.chipLabel(it) }).joinToString(" + ")
        NowPlayingReader.pause(this, nowPlaying?.first)
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_WEB_HANDOFF)
            putExtra(MainActivity.EXTRA_HANDOFF_URL, handoff.url)
            putExtra(MainActivity.EXTRA_HANDOFF_PRESET, handoff.presetId)
            putExtra(MainActivity.EXTRA_HANDOFF_LABEL, fullLabel)
            handoff.ambienceId?.let { putExtra(MainActivity.EXTRA_HANDOFF_AMBIENCE, it) }
            handoff.secondAmbienceId?.let { putExtra(MainActivity.EXTRA_HANDOFF_SECOND_AMBIENCE, it) }
            putExtra(MainActivity.EXTRA_HANDOFF_QUERY, handoff.query)
            putExtra(MainActivity.EXTRA_HANDOFF_AUTOPLAY, handoff.autoplayFirstResult)
            handoff.resumeAtMs?.let { putExtra(MainActivity.EXTRA_HANDOFF_RESUME_MS, it) }
            handoff.expectedDurationMs?.let { putExtra(MainActivity.EXTRA_HANDOFF_DURATION_MS, it) }
        }
        collapse()
        runCatching { startActivity(intent) }
            .onFailure { Log.w(TAG, "Não foi possível abrir o SlowCore", it) }
    }

    // ---------- Interface ----------

    private fun refreshUi(relayout: Boolean = true) {
        if (!ready) return
        val mode = lastMode
        val effect = MediaControlBridge.effectState
        val bubbleActive = if (mode == BubbleMode.SLOWCORE) effect.enabled else state.enabled
        bubbleView?.let { bubble ->
            bubble.background = ContextCompat.getDrawable(
                this,
                if (bubbleActive) R.drawable.bg_bubble_on else R.drawable.bg_bubble_off,
            )
            bubble.findViewById<TextView>(R.id.bubbleState).apply {
                if (mode == BubbleMode.SLOWCORE) {
                    text = effect.speedLabel
                    setTextColor(
                        ContextCompat.getColor(
                            context,
                            when {
                                effect.enabled && effect.speed > 1.01f -> R.color.studio_cyan
                                effect.enabled -> R.color.studio_violet_light
                                else -> R.color.studio_muted
                            },
                        ),
                    )
                } else {
                    setText(if (bubbleActive) R.string.bubble_on_short else R.string.bubble_off_short)
                    setTextColor(
                        ContextCompat.getColor(
                            context,
                            if (bubbleActive) R.color.studio_violet_light else R.color.studio_muted,
                        ),
                    )
                }
            }
            bubble.contentDescription = if (mode == BubbleMode.SLOWCORE) {
                getString(
                    R.string.bubble_a11y_collapsed_slowcore,
                    BubbleMode.formatSummary(effect, catalog),
                )
            } else {
                getString(
                    R.string.bubble_a11y_collapsed,
                    getString(if (bubbleActive) R.string.bubble_a11y_on else R.string.bubble_a11y_off),
                )
            }
        }

        val panel = panelView ?: return
        if (panelMode == BubbleMode.SLOWCORE) {
            refreshAppPanel(panel, effect, relayout)
            return
        }

        val enabled = state.enabled
        panel.findViewById<TextView>(R.id.btnToggle).apply {
            setText(if (enabled) R.string.bubble_state_on else R.string.bubble_state_off)
            isSelected = enabled
            ViewCompat.setStateDescription(this, text)
        }

        val detection = BubbleDetectionText.describe(target, KnownPlayers.labelFor(target?.packageName))
        val refused = target != null && state.plan().active && lastStatus?.anyEffect == false
        panel.findViewById<TextView>(R.id.detectionText).apply {
            text = if (refused) getString(R.string.bubble_effect_refused) else "● ${detection.text}"
            setTextColor(
                ContextCompat.getColor(
                    context,
                    if (!refused && detection.tone == BubbleDetectionText.Tone.OK) {
                        R.color.studio_emerald
                    } else {
                        R.color.studio_amber
                    },
                ),
            )
        }

        val grid = panel.findViewById<LinearLayout>(R.id.chipGrid)
        state.chips.forEach { chip ->
            grid.findViewWithTag<TextView>(chip.presetId)?.let { chipView ->
                val status = state.chipStatus(chip)
                chipView.isSelected = status.active
                chipView.alpha = if (status.disabled) 0.4f else 1f
                ViewCompat.setStateDescription(
                    chipView,
                    when {
                        status.active -> getString(R.string.bubble_chip_selected)
                        status.disabled -> getString(R.string.bubble_chip_unavailable, status.reason.orEmpty())
                        else -> null
                    },
                )
            }
        }

        panel.findViewById<SeekBar>(R.id.sliderEcho).apply {
            progress = state.echoPercent
            ViewCompat.setStateDescription(this, state.echoLabel())
        }
        panel.findViewById<TextView>(R.id.valueEcho).text = state.echoLabel()
        panel.findViewById<SeekBar>(R.id.sliderBass).apply {
            progress = ((state.bassDb - BubbleEffectState.MIN_BASS_DB) * 2f).roundToInt()
            ViewCompat.setStateDescription(this, state.bassLabel())
        }
        panel.findViewById<TextView>(R.id.valueBass).text = state.bassLabel()

        val rainLoop = state.rainLoop()
        panel.findViewById<View>(R.id.rainRow).visibility = if (rainLoop == null) View.GONE else View.VISIBLE
        panel.findViewById<TextView>(R.id.rainHint).apply {
            visibility = if (rainLoop == null) View.GONE else View.VISIBLE
            setText(
                when {
                    rainPlayer.isPlaying -> R.string.bubble_rain_playing
                    MediaPlaybackService.isAppPlaying -> R.string.bubble_rain_in_app
                    else -> R.string.bubble_rain_waiting
                },
            )
        }
        if (rainLoop != null) {
            panel.findViewById<TextView>(R.id.labelRain).setText(
                if (rainLoop.presetId == "storm") R.string.bubble_storm_label else R.string.bubble_rain_label,
            )
            panel.findViewById<SeekBar>(R.id.sliderRain).apply {
                progress = state.rainPercent * RainLoop.LEVEL_STEPS / 100
                ViewCompat.setStateDescription(this, state.rainLabel())
            }
            panel.findViewById<TextView>(R.id.valueRain).text = state.rainLabel()
        }

        val studio = StudioMode.state
        val studioOn = studio.status == StudioMode.Status.ON
        panel.findViewById<TextView>(R.id.studioStatus).apply {
            text = studioStatusText(studio)
            val warn = studio.status !in setOf(StudioMode.Status.OFF, StudioMode.Status.ON, StudioMode.Status.ASKING, StudioMode.Status.STARTING)
            setTextColor(
                ContextCompat.getColor(
                    context,
                    when {
                        studioOn -> R.color.studio_emerald
                        warn -> R.color.studio_amber
                        else -> R.color.studio_muted
                    },
                ),
            )
        }
        val studioRow = panel.findViewById<LinearLayout>(R.id.studioRow)
        StudioModePlanner.pitchChips(catalog).forEach { chip ->
            studioRow.findViewWithTag<TextView>(STUDIO_TAG_PREFIX + chip.presetId)?.let { chipView ->
                val selected = studioOn && !studio.followAppSpeed && studio.vinylSpeed == null &&
                    abs(chip.semitones - studio.semitones) < 0.05f
                chipView.isSelected = selected
                ViewCompat.setStateDescription(chipView, if (selected) getString(R.string.bubble_chip_selected) else null)
            }
        }
        panel.findViewById<TextView>(R.id.btnStudioFollow).apply {
            val following = studioOn && studio.followAppSpeed
            isSelected = following
            text = studio.appSpeed?.takeIf { following }
                ?.let { getString(R.string.studio_follow_button_speed, StudioModePlanner.formatSpeed(it)) }
                ?: getString(R.string.studio_follow_button)
            ViewCompat.setStateDescription(this, if (following) getString(R.string.bubble_chip_selected) else null)
        }
        panel.findViewById<TextView>(R.id.btnStudioSlowedReal).apply {
            val vinylOn = studioOn && studio.vinylSpeed != null
            isSelected = vinylOn
            ViewCompat.setStateDescription(this, if (vinylOn) getString(R.string.bubble_chip_selected) else null)
        }
        panel.findViewById<TextView>(R.id.btnStudioOff).visibility = if (studio.active) View.VISIBLE else View.GONE

        panel.findViewById<TextView>(R.id.speedNotice).apply {
            val notice = state.ignoredFeaturesNotice()
            text = notice?.let { "⚠ $it" }
            visibility = if (notice == null) View.GONE else View.VISIBLE
        }

        // O aviso/detecção mudam a altura: reencaixa o card na tela
        applyCurrentTab(panel, BubbleMode.OTHER_APPS)
        relayoutPanelIfNeeded(panel, relayout)
    }

    private fun refreshAppPanel(panel: View, effect: EffectState, relayout: Boolean) {
        panel.findViewById<TextView>(R.id.appPanelTitle).text =
            BubbleMode.formatHeader(MediaPlaybackService.currentTrackTitle)
        panel.findViewById<TextView>(R.id.appEffectSummary).apply {
            text = BubbleMode.formatSummary(effect, catalog)
            setTextColor(
                ContextCompat.getColor(
                    context,
                    when {
                        effect.enabled && effect.speed > 1.01f -> R.color.studio_cyan
                        effect.enabled -> R.color.studio_violet_light
                        else -> R.color.studio_muted
                    },
                ),
            )
        }

        val speedGrid = panel.findViewById<LinearLayout>(R.id.appSpeedGrid)
        appSpeedChips.forEach { chip ->
            speedGrid.findViewWithTag<TextView>(APP_SPEED_TAG_PREFIX + chip.presetId)?.let { chipView ->
                val selected = if (effect.enabled) chip.presetId == effect.presetId else chip.presetId == "normal"
                chipView.isSelected = selected
                chipView.text = if (selected) "${chip.label} ✓" else chip.label
                ViewCompat.setStateDescription(
                    chipView,
                    if (selected) getString(R.string.bubble_chip_selected) else null,
                )
            }
        }

        val ambienceGrid = panel.findViewById<LinearLayout>(R.id.appAmbienceGrid)
        appAmbienceChips.forEach { chip ->
            ambienceGrid.findViewWithTag<TextView>(APP_AMBIENCE_TAG_PREFIX + chip.presetId)?.let { chipView ->
                val active = chip.presetId in effect.ambiences
                val reason = effect.blockedReason(chip.presetId)
                val disabled = !active && (effect.effectsLimited || reason != null)
                chipView.isSelected = active
                chipView.text = if (active) "${chip.label} ✓" else chip.label
                chipView.alpha = if (disabled) 0.4f else 1f
                ViewCompat.setStateDescription(
                    chipView,
                    when {
                        active -> getString(R.string.bubble_chip_selected)
                        disabled -> getString(R.string.bubble_chip_unavailable, reason.orEmpty())
                        else -> null
                    },
                )
            }
        }

        if (!appHintReasonActive) {
            updateAppAmbienceHint(panel, effect)
        }
        refreshAppSleepSection(panel)
        applyCurrentTab(panel, BubbleMode.SLOWCORE)
        relayoutPanelIfNeeded(panel, relayout)
    }

    private fun refreshAppSleepSection(panel: View) {
        val sleep = MediaPlaybackService.getSleepTimerState()
        val nowMs = android.os.SystemClock.elapsedRealtime()
        val statusView = panel.findViewById<TextView>(R.id.appSleepStatus) ?: return
        val statusText = when (sleep.mode) {
            SleepTimerMode.OFF -> getString(R.string.bubble_sleep_off_status)
            SleepTimerMode.END_OF_TRACK -> getString(R.string.bubble_sleep_end_of_track)
            SleepTimerMode.DURATION -> {
                val formatted = SleepTimerLogic.formatRemaining(sleep.remainingMs(nowMs))
                if (sleep.fadeStarted) {
                    getString(R.string.bubble_sleep_fading, formatted)
                } else {
                    getString(R.string.bubble_sleep_remaining, formatted)
                }
            }
        }
        statusView.text = statusText
        statusView.setTextColor(
            ContextCompat.getColor(
                this,
                if (sleep.active) R.color.studio_cyan else R.color.studio_muted,
            ),
        )

        val totalMinutes = if (sleep.mode == SleepTimerMode.DURATION) (sleep.totalDurationMs / 60_000L).toInt() else -1
        panel.findViewById<TextView>(R.id.appSleepBtn15)?.isSelected = totalMinutes == 15
        panel.findViewById<TextView>(R.id.appSleepBtn30)?.isSelected = totalMinutes == 30
        panel.findViewById<TextView>(R.id.appSleepBtn60)?.isSelected = totalMinutes == 60
        panel.findViewById<TextView>(R.id.appSleepBtnEnd)?.isSelected = sleep.mode == SleepTimerMode.END_OF_TRACK
        panel.findViewById<TextView>(R.id.appBtnSleepOff)?.visibility =
            if (sleep.active) View.VISIBLE else View.GONE
    }

    private fun scheduleSleepTicker() {
        mainHandler.removeCallbacks(sleepTicker)
        val state = MediaPlaybackService.getSleepTimerState()
        if (ready && panelView != null && panelMode == BubbleMode.SLOWCORE && state.mode == SleepTimerMode.DURATION) {
            mainHandler.postDelayed(sleepTicker, LATENCY_TICK_MS)
        }
    }

    private fun relayoutPanelIfNeeded(panel: View, relayout: Boolean) {
        val params = panelParams
        if (relayout && params != null && panel.parent != null) {
            val oldHeight = params.height
            val oldY = params.y
            fitPanel(panel, params)
            if (params.height != oldHeight || params.y != oldY) updateLayout(panel, params)
        }
    }

    private fun addView(view: View, params: WindowManager.LayoutParams): Boolean = try {
        windowManager.addView(view, params)
        true
    } catch (error: RuntimeException) {
        // Permissão revogada com a Bolha aberta, por exemplo
        Log.w(TAG, "Não foi possível mostrar a Bolha", error)
        false
    }

    private fun removeView(view: View?) {
        if (view?.parent == null) return
        runCatching { windowManager.removeViewImmediate(view) }
    }

    private fun updateLayout(view: View, params: WindowManager.LayoutParams) {
        if (view.parent == null) return
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    // ---------- Notificação (serviço em primeiro plano) ----------

    private fun startInForeground() {
        ensureChannel()
        val notification = buildNotification(effectLabel = null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification() {
        val label = if (lastMode == BubbleMode.SLOWCORE) {
            BubbleMode.formatNotificationEffect(MediaControlBridge.effectState, catalog)
        } else if (state.enabled && state.plan().active) {
            state.currentLabel()
        } else {
            null
        }
        val manager = getSystemService(NotificationManager::class.java)
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification(label)) }
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.bubble_notif_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { setShowBadge(false) },
            )
        }
    }

    // Tocar na notificação abre o card da Bolha por cima do app de música (de propósito)
    @SuppressLint("LaunchActivityFromNotification")
    private fun buildNotification(effectLabel: String?): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val closeIntent = PendingIntent.getService(
            this,
            REQUEST_CLOSE,
            Intent(this, FloatingBubbleService::class.java).setAction(ACTION_CLOSE),
            flags,
        )
        val expandIntent = PendingIntent.getService(
            this,
            REQUEST_EXPAND,
            Intent(this, FloatingBubbleService::class.java).setAction(ACTION_EXPAND),
            flags,
        )
        val text = effectLabel?.let { getString(R.string.bubble_notif_text_on, it) }
            ?: getString(R.string.bubble_notif_text_off)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nav_local)
            .setContentTitle(getString(R.string.bubble_notif_title))
            .setContentText(text)
            .setContentIntent(expandIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(R.drawable.ic_media_stop, getString(R.string.bubble_notif_close), closeIntent)
            .build()
    }

    companion object {
        private const val TAG = "SlowCoreBubble"
        private const val CHANNEL_ID = "slowcore_bubble"
        private const val NOTIFICATION_ID = 1002
        private const val REQUEST_CLOSE = 20
        private const val REQUEST_EXPAND = 21
        private const val BUBBLE_SIZE_DP = 52
        private const val PANEL_WIDTH_DP = 288
        private const val EDGE_MARGIN_DP = 8
        private const val SNAP_DURATION_MS = 220L
        private const val ADVANCED_POLL_SECONDS = 3L
        private const val STUDIO_TAG_PREFIX = "studio:"
        private const val APP_SPEED_TAG_PREFIX = "app-speed:"
        private const val APP_AMBIENCE_TAG_PREFIX = "app-ambience:"
        private const val SPEED_POLL_MS = 500L
        private const val LATENCY_TICK_MS = 1_000L

        const val ACTION_CLOSE = "com.slowcore.studio.bubble.CLOSE"
        const val ACTION_EXPAND = "com.slowcore.studio.bubble.EXPAND"
        const val ACTION_AUTO_START = "com.slowcore.studio.bubble.AUTO_START"
        private const val CHIP_REASON_MS = 4_000L
        private const val RAIN_RECHECK_MS = 700L
        const val ACTION_REFRESH_OPTIONS = "com.slowcore.studio.bubble.REFRESH_OPTIONS"

        /** true enquanto a Bolha estiver na tela. */
        @Volatile
        var isRunning: Boolean = false
            private set

        /** Fase 11 (Etapa 11.4): true só quando a Bolha abriu sozinha ao sair do app. */
        @Volatile
        var isAutoOpened: Boolean = false
            private set

        fun canShow(context: Context): Boolean = Settings.canDrawOverlays(context)

        /** Abre a Bolha (ou expande se já estiver aberta). Chamar com o app em primeiro plano. */
        fun start(context: Context): Boolean {
            if (!canShow(context)) return false
            val intent = Intent(context, FloatingBubbleService::class.java)
            return try {
                isAutoOpened = false
                if (isRunning) {
                    // Já está em primeiro plano: só expandir o card
                    context.startService(intent.setAction(ACTION_EXPAND))
                } else {
                    ContextCompat.startForegroundService(context, intent)
                }
                true
            } catch (error: IllegalStateException) {
                Log.w(TAG, "Android bloqueou a abertura da Bolha", error)
                false
            }
        }

        /** Etapa 11.4: abre a Bolha automaticamente ao sair do app com música tocando. */
        fun startAuto(context: Context): Boolean {
            if (!canShow(context) || isRunning) return false
            val intent = Intent(context, FloatingBubbleService::class.java).setAction(ACTION_AUTO_START)
            isAutoOpened = true
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (error: IllegalStateException) {
                isAutoOpened = false
                Log.w(TAG, "Android bloqueou a abertura automática da Bolha", error)
                false
            }
        }

        /** Etapa 11.4: fecha ao voltar para o app apenas se abriu sozinha. */
        fun stopIfAutoOpened(context: Context) {
            if (BubbleAutoShow.shouldCloseOnReturn(isAutoOpened, isRunning)) {
                isAutoOpened = false
                stop(context)
            }
        }

        fun refreshOptions(context: Context) {
            if (!isRunning) return
            runCatching {
                context.startService(
                    Intent(context, FloatingBubbleService::class.java).setAction(ACTION_REFRESH_OPTIONS),
                )
            }
        }

        fun stop(context: Context) {
            if (!isRunning) return
            context.stopService(Intent(context, FloatingBubbleService::class.java))
        }
    }
}
