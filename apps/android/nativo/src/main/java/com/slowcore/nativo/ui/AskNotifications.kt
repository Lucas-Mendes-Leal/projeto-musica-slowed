package com.slowcore.nativo.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/**
 * Antes de um trabalho com andamento na barra, pede a permissão do aviso (Android 13+). Sem ela, [action] roda do
 * mesmo jeito.
 */
@Composable
internal fun rememberAskNotifications(action: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { action() }
    return {
        val needsToAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsToAsk) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else action()
    }
}
