package com.slowcore.studio.lab

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import com.slowcore.studio.R
import kotlin.concurrent.thread

/**
 * Spike 5C.2 (só na versão de teste). Mede, no aparelho, as três dúvidas da Camada B:
 * 1. a cópia continua com som quando o original é silenciado na sessão dele?
 * 2. o original some mesmo do alto-falante? (medido pelo microfone do celular)
 * 3. quanto atraso e quantos engasgos tem a passagem limpa (cópia → AudioTrack)?
 * Resultados no logcat, tag CaptureLab. O áudio nunca é gravado em arquivo.
 */
class CaptureLabService : Service() {

    private var worker: Thread? = null
    private val lab by lazy { LabLog(this, TAG) }
    private var pump: PassthroughPump? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || worker != null) return START_NOT_STICKY
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            stopSelf() // a cópia de áudio exige Android 10+
            return START_NOT_STICKY
        }
        start(intent)
        return START_NOT_STICKY
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun start(intent: Intent) {
        startInForeground()
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val data = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_CHECK
        val session = intent.getIntExtra(EXTRA_SESSION, 0)
        val seconds = intent.getIntExtra(EXTRA_SECONDS, 12).coerceIn(3, 120)
        if (data == null) {
            stopSelf()
            return
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = manager.getMediaProjection(resultCode, data)
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                lab.i("captura encerrada pelo sistema")
                pump?.stopRequested = true
            }
        }, Handler(Looper.getMainLooper()))
        lab.reset()
        worker = thread(name = "capture-lab") {
            try {
                runMode(mode, projection, session, seconds)
            } catch (error: RuntimeException) {
                lab.e("falhou: ${error.javaClass.simpleName}: ${error.message}")
            } finally {
                projection.stop()
                Handler(Looper.getMainLooper()).post { stopSelf() }
            }
        }
    }

    override fun onDestroy() {
        pump?.stopRequested = true
        super.onDestroy()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    @SuppressLint("MissingPermission") // conferida em hasRecordAudio()
    private fun runMode(mode: String, projection: MediaProjection, session: Int, seconds: Int) {
        if (!hasRecordAudio()) {
            lab.e("sem RECORD_AUDIO: adb shell pm grant $packageName android.permission.RECORD_AUDIO")
            return
        }
        val muter = if (session > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) SessionMuter(session) else null
        val capture = AudioRecord.Builder()
            .setAudioFormat(pcmFormat(AudioFormat.CHANNEL_IN_STEREO))
            .setBufferSizeInBytes(bufferBytes())
            .setAudioPlaybackCaptureConfig(
                AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .excludeUid(Process.myUid()) // nunca copiar o próprio SlowCore (eco infinito)
                    .build(),
            )
            .build()
        val track = if (mode == MODE_PASSTHROUGH) buildTrack() else null
        val mic = MicMeter(lab)
        lab.i("INICIO modo=$mode sessao=$session segundos=$seconds")
        try {
            mic.start()
            val pump = PassthroughPump(capture, track, SAMPLE_RATE, 2) { lab.i(it) }.also { this.pump = it }
            when (mode) {
                MODE_CHECK -> runCheck(pump, muter, mic, seconds)
                MODE_PASSTHROUGH -> {
                    val muted = muter?.mute() ?: false
                    lab.i("original mudo=$muted")
                    mic.phase = if (muted) "mudo+copia" else "original+copia"
                    report("passagem", pump.run(seconds.toDouble()), mic.average(mic.phase))
                }
                else -> report("copia", pump.run(seconds.toDouble()), mic.average(mic.phase))
            }
        } finally {
            mic.stop()
            muter?.release()
            capture.release()
            track?.release()
            lab.i("FIM")
        }
    }

    /** Três trechos iguais: original ligado, mudo, ligado de novo. */
    @RequiresApi(Build.VERSION_CODES.P)
    private fun runCheck(pump: PassthroughPump, muter: SessionMuter?, mic: MicMeter, seconds: Int) {
        val segment = (seconds / 3).coerceAtLeast(2)
        val phases = listOf("ligado", "mudo", "ligado2")
        val copyByPhase = phases.associateWith { RunningMean() }
        mic.phase = phases[0]
        pump.run(segment * 3.0) { second, rmsDb ->
            val phase = phases[(second / segment).coerceAtMost(2)]
            copyByPhase.getValue(phase).add(rmsDb)
            val nextPhase = phases[((second + 1) / segment).coerceAtMost(2)]
            if (nextPhase != phase) {
                if (nextPhase == "mudo") lab.i("mute=${muter?.mute()}") else muter?.unmute()
                mic.phase = nextPhase
            }
        }
        for (phase in phases) {
            lab.i(
                "RESUMO fase=$phase copia=${"%.1f".format(copyByPhase.getValue(phase).mean())} dBFS " +
                    "microfone=${"%.1f".format(mic.average(phase))} dBFS",
            )
        }
    }

    private fun report(label: String, summary: PassthroughPump.Summary, micDb: Double) {
        lab.i(
            "RESUMO $label tempo=${"%.1f".format(summary.seconds)}s copia=${"%.1f".format(summary.avgRmsDb)} dBFS " +
                "silencio=${"%.1f".format(summary.silentPercent)}% engasgos=${summary.underruns} " +
                "atraso_mediano=${summary.medianLatencyMs?.let { "%.0f ms".format(it) } ?: "-"} " +
                "microfone=${"%.1f".format(micDb)} dBFS",
        )
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun buildTrack(): AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)
                .build(),
        )
        .setAudioFormat(pcmFormat(AudioFormat.CHANNEL_OUT_STEREO))
        .setBufferSizeInBytes(
            AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT) * 2,
        )
        .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()

    private fun pcmFormat(channelMask: Int) = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(SAMPLE_RATE)
        .setChannelMask(channelMask)
        .build()

    private fun bufferBytes() =
        AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT) * 2

    private fun hasRecordAudio() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Laboratório de captura", NotificationManager.IMPORTANCE_LOW))
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("SlowCore · laboratório de captura")
            .setContentText("Medindo a cópia do áudio (nada é gravado)")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        }
    }

    /** Microfone do celular: mede se o som do alto-falante sumiu. Só a média por trecho é guardada. */
    private class MicMeter(private val lab: LabLog) {
        @Volatile
        var phase: String = ""
        private val means = mutableMapOf<String, RunningMean>()
        private var record: AudioRecord? = null
        private var reader: Thread? = null

        @Volatile
        private var running = false

        @SuppressLint("MissingPermission") // conferida antes de criar
        fun start() {
            val size = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2
            val mic = runCatching {
                AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }
            if (mic == null) {
                lab.e("microfone indisponível")
                return
            }
            record = mic
            running = true
            mic.startRecording()
            reader = thread(name = "capture-lab-mic") {
                val buffer = ShortArray(SAMPLE_RATE / 10)
                val window = RmsWindow()
                var frames = 0
                while (running) {
                    val read = mic.read(buffer, 0, buffer.size)
                    if (read <= 0) break
                    window.add(buffer, read)
                    frames += read
                    if (frames >= SAMPLE_RATE) {
                        val db = window.dbfs()
                        synchronized(means) { means.getOrPut(phase) { RunningMean() }.add(db) }
                        lab.i("microfone=${"%.1f".format(db)} dBFS fase=$phase")
                        window.reset()
                        frames = 0
                    }
                }
            }
        }

        fun average(phase: String): Double = synchronized(means) { means[phase]?.mean() ?: Double.NaN }

        fun stop() {
            running = false
            runCatching { record?.stop() }
            reader?.join(1000)
            record?.release()
        }
    }

    private class RunningMean {
        private var sum = 0.0
        private var count = 0
        fun add(value: Double) {
            sum += value
            count += 1
        }
        fun mean(): Double = if (count == 0) Double.NaN else sum / count
    }

    companion object {
        const val TAG = "CaptureLab"
        const val EXTRA_MODE = "mode"
        const val EXTRA_SESSION = "session"
        const val EXTRA_SECONDS = "seconds"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_RESULT_DATA = "resultData"
        const val MODE_CHECK = "check"
        const val MODE_PASSTHROUGH = "passthrough"
        const val MODE_COPY = "copy"
        const val MODE_STOP = "stop"
        private const val SAMPLE_RATE = 48_000
        private const val CHANNEL = "slowcore_capture_lab"
        private const val NOTIFICATION_ID = 5202
    }
}
