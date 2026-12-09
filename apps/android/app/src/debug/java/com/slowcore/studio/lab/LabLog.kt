package com.slowcore.studio.lab

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Registro do laboratório: logcat (tag CaptureLab) e uma cópia em texto em files/capture-lab.txt,
 * porque o mixer do Android pode inundar o logcat durante a captura. Só números, nunca áudio.
 * Ler com: adb shell run-as com.slowcore.studio cat files/capture-lab.txt
 */
class LabLog(context: Context, private val tag: String) {
    private val file = File(context.filesDir, FILE_NAME)

    fun reset() {
        runCatching { file.writeText("") }
    }

    fun i(message: String) {
        Log.i(tag, message)
        runCatching { synchronized(this) { file.appendText(message + "\n") } }
    }

    fun e(message: String) {
        Log.e(tag, message)
        runCatching { synchronized(this) { file.appendText("ERRO " + message + "\n") } }
    }

    companion object {
        const val FILE_NAME = "capture-lab.txt"
    }
}
