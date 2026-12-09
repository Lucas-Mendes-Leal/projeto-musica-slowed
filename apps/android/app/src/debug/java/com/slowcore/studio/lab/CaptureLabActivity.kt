package com.slowcore.studio.lab

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Spike 5C.2 (só na versão de teste, sem tela): pede a captura ao Android e entrega o resultado
 * ao [CaptureLabService]. Aberto pelo ADB; protegida pela permissão DUMP, que o shell tem.
 *
 * Exemplo:
 * adb shell am start -n com.slowcore.studio/.lab.CaptureLabActivity --es mode check --ei session 123
 * Modos: check (cópia e microfone com o original ligado/mudo/ligado), passthrough (original mudo e
 * cópia tocada de volta), level (compara o volume da cópia com o original), copy (só mede a cópia),
 * stop. Extras da 5C.3: --es steps "normal:5,nightcore:8" (roteiro de tom) e --ef gaindb 2.0.
 */
class CaptureLabActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra(CaptureLabService.EXTRA_MODE) ?: CaptureLabService.MODE_CHECK
        if (mode == CaptureLabService.MODE_STOP) {
            stopService(Intent(this, CaptureLabService::class.java))
            finish()
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Log.w(CaptureLabService.TAG, "a cópia de áudio exige Android 10+")
            finish()
            return
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
    }

    @Deprecated("Activity simples de laboratório")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CAPTURE) return
        if (resultCode != RESULT_OK || data == null) {
            Log.w(CaptureLabService.TAG, "captura recusada (resultCode=$resultCode)")
            finish()
            return
        }
        val service = Intent(this, CaptureLabService::class.java)
            .putExtras(intent)
            .putExtra(CaptureLabService.EXTRA_RESULT_CODE, resultCode)
            .putExtra(CaptureLabService.EXTRA_RESULT_DATA, data)
        ContextCompat.startForegroundService(this, service)
        finish()
    }

    private companion object {
        const val REQUEST_CAPTURE = 52
    }
}
