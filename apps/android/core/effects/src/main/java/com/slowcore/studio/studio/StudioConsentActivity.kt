package com.slowcore.studio.studio

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.slowcore.core.effects.R

/**
 * Pedido do Modo Estúdio (Etapa 5C.4.1), sem tela própria: permissão de áudio (só na primeira
 * vez) e o aviso de captura do Android (a cada vez que liga). Depois entrega ao serviço.
 */
class StudioConsentActivity : ComponentActivity() {

    private var sessionId = 0
    private var semitones = 0f

    private val audioPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) askCapture() else deny()
    }

    private val capture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode != RESULT_OK || data == null) {
            deny()
            return@registerForActivityResult
        }
        StudioMode.update(StudioMode.state.copy(status = StudioMode.Status.STARTING))
        val service = Intent(this, StudioModeService::class.java)
            .putExtra(StudioMode.EXTRA_SESSION, sessionId)
            .putExtra(StudioMode.EXTRA_SEMITONES, semitones)
            .putExtra(StudioMode.EXTRA_RESULT_CODE, result.resultCode)
            .putExtra(StudioMode.EXTRA_RESULT_DATA, data)
        runCatching { ContextCompat.startForegroundService(this, service) }
            .onFailure { StudioMode.update(StudioMode.state.copy(status = StudioMode.Status.ERROR)) }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sessionId = intent.getIntExtra(StudioMode.EXTRA_SESSION, 0)
        semitones = intent.getFloatExtra(StudioMode.EXTRA_SEMITONES, 0f)
        if (savedInstanceState != null) return // os pedidos em andamento continuam após girar a tela
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || sessionId <= 0) {
            deny()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            askCapture()
        } else {
            Toast.makeText(this, R.string.studio_permission_reason, Toast.LENGTH_LONG).show()
            audioPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun askCapture() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        capture.launch(manager.createScreenCaptureIntent())
    }

    private fun deny() {
        StudioMode.update(StudioMode.state.copy(status = StudioMode.Status.DENIED))
        finish()
    }
}
