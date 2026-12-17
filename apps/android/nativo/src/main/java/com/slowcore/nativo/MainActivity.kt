package com.slowcore.nativo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.slowcore.nativo.ui.AppScaffold
import com.slowcore.nativo.ui.SlowCoreTheme

/** Fase 18 · N2.1: esqueleto do app nativo (telas reais chegam na N5). */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // barras do sistema transparentes com ícones claros (o fundo é sempre escuro)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            SlowCoreTheme {
                AppScaffold()
            }
        }
    }
}
