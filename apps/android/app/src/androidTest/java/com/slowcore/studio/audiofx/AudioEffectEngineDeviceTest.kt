package com.slowcore.studio.audiofx

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.audiofx.AudioEffect
import android.os.Build
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Roda no aparelho real: liga os efeitos nativos numa sessão de áudio de verdade
 * (um AudioTrack silencioso) e confere o que o aparelho aceitou.
 */
@RunWith(AndroidJUnit4::class)
class AudioEffectEngineDeviceTest {

    private lateinit var context: Context
    private lateinit var track: AudioTrack
    private lateinit var catalog: List<NativePresetSettings>

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        catalog = PresetCatalog.load(context)
        val sampleRate = 48000
        val frames = sampleRate // 1 s de silêncio em loop
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(frames * 4)
            .build()
        track.write(ShortArray(frames * 2), 0, frames * 2)
        track.setLoopPoints(0, frames, -1)
        track.play()
    }

    @After
    fun tearDown() {
        runCatching { track.stop() }
        track.release()
    }

    private fun plan(id: String) = AudioEffectPresetMapper.map(catalog.first { it.id == id })

    @Test
    fun catalogAssetShipsInsideApk() {
        assertEquals(13, catalog.size)
    }

    @Test
    fun modernPathUsesDynamicsProcessingWithLimiterAndReverb() {
        val engine = AudioEffectEngine()
        try {
            val status = engine.apply(track.audioSessionId, plan("slowed-reverb"))
            Log.i(TAG, "moderno slowed-reverb: $status")
            assertEquals(track.audioSessionId, status.sessionId)
            assertTrue("algum efeito deveria ligar: ${status.errors}", status.anyEffect)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                assertTrue("DynamicsProcessing: ${status.errors}", status.dynamicsProcessing)
                assertFalse(status.equalizer)
            }
            assertNotEquals("Reverb: ${status.errors}", AudioEffectEngine.ReverbKind.NONE, status.reverb)

            // Trocar de preset atualiza na mesma sessão, sem recriar
            val bass = engine.apply(track.audioSessionId, plan("bass-boost"))
            Log.i(TAG, "moderno bass-boost: $bass")
            assertTrue(bass.anyEffect)
            assertEquals("bass-boost não tem reverb", AudioEffectEngine.ReverbKind.NONE, bass.reverb)
        } finally {
            engine.release()
        }
    }

    @Test
    fun legacyPathUsesNormalizedEqualizer() {
        val engine = AudioEffectEngine(sdkInt = Build.VERSION_CODES.O_MR1)
        try {
            val status = engine.apply(track.audioSessionId, plan("underwater"))
            Log.i(TAG, "antigo underwater: $status")
            assertFalse(status.dynamicsProcessing)
            assertTrue("Equalizer ou BassBoost: ${status.errors}", status.equalizer || status.bassBoost)
            assertNotEquals(AudioEffectEngine.ReverbKind.NONE, status.reverb)
        } finally {
            engine.release()
        }
    }

    @Test
    fun normalPresetReleasesEverything() {
        val engine = AudioEffectEngine()
        engine.apply(track.audioSessionId, plan("lofi"))
        val status = engine.apply(track.audioSessionId, plan("normal"))
        assertFalse(status.active)
        assertFalse(status.anyEffect)
        assertNull(status.sessionId)
    }

    @Test
    fun monitorPicksUpOfficialEqualizerBroadcast() {
        val latch = CountDownLatch(1)
        var target: AudioSessionInfo? = null
        val monitor = AudioSessionMonitor(
            context,
            object : AudioSessionMonitor.Listener {
                override fun onSessionsChanged(target0: AudioSessionInfo?, all: List<AudioSessionInfo>) {
                    if (target0 != null) {
                        target = target0
                        latch.countDown()
                    }
                }
            },
        )
        monitor.start()
        try {
            context.sendBroadcast(
                Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                    .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, track.audioSessionId)
                    .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, "com.exemplo.player"),
            )
            assertTrue("broadcast não chegou", latch.await(5, TimeUnit.SECONDS))
            assertEquals(track.audioSessionId, target?.sessionId)
            assertEquals(SessionSource.BROADCAST, target?.source)
            Log.i(TAG, "Camada 3 liberada? ${monitor.isAdvancedDetectionGranted()}")
        } finally {
            monitor.stop()
        }
    }

    private companion object {
        const val TAG = "SlowCoreAudioFxTest"
    }
}
