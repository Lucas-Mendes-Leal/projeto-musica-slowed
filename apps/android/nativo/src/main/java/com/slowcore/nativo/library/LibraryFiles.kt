package com.slowcore.nativo.library

import java.io.File
import java.net.URI

/** N5.2b: o endereço que o tocador usa para as músicas guardadas no app. */
object LibraryFiles {
    /** "file:///…", igual ao `Uri.fromFile` do Android (sem depender dele, para testar no computador). */
    fun uriOf(path: String): String = URI("file", "", File(path).invariantSeparatorsPath, null).toASCIIString()

    /** O arquivo, só se o endereço for de uma música direto dentro de [folder]; null para todo o resto. */
    fun fileOf(uri: String, folder: File): File? {
        if (!uri.startsWith("file:///")) return null
        val file = runCatching { File(URI(uri).path) }.getOrNull() ?: return null
        return file.takeIf { it.parentFile == folder && it.name != ".." && it.name != "." }
    }
}
