package com.slowcore.nativo.export

import android.content.Context
import android.util.Log
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.storage.StorageHygiene
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * N5.5d: a limpeza dos temporários, ao abrir o app. As sobras `tmp_*` dos downloads e importações (`StorageHygiene`, a
 * mesma do app antigo), uma exportação que morreu no meio, os arquivos já compartilhados e as capas da internet antigas.
 * Nunca mexe nas músicas, nas capas delas nem nos dados.
 */
object TempCleanup {
    private const val TAG = "SlowCoreCleanup"
    private val STALE_MS = StorageHygiene.DEFAULT_TMP_MAX_AGE_MS
    private val SHARED_MS = TimeUnit.DAYS.toMillis(1)
    private val THUMB_MS = TimeUnit.DAYS.toMillis(30)
    const val MAX_THUMBS = 300

    /** Fora da linha da tela. Devolve quantos itens saíram. */
    fun run(context: Context, nowMs: Long = System.currentTimeMillis()): Int {
        val cache = context.cacheDir
        val removed = StorageHygiene.cleanupStaleTempEntries(PersonalPlaylistManager.playlistDir(context), nowMs) +
            olderThan(File(cache, "export.tmp"), nowMs, STALE_MS) +
            folder(File(cache, "shares"), nowMs, SHARED_MS, Int.MAX_VALUE) +
            folder(File(cache, "web-thumbs"), nowMs, THUMB_MS, MAX_THUMBS)
        if (removed > 0) Log.i(TAG, "temporários apagados: $removed")
        return removed
    }

    /** Apaga o arquivo se ninguém escreve nele há [ageMs] (a exportação escreve sem parar enquanto roda). */
    internal fun olderThan(file: File, nowMs: Long, ageMs: Long): Int =
        if (file.isFile && nowMs - file.lastModified() >= ageMs && file.delete()) 1 else 0

    /**
     * Na pasta: some o que tem mais de [ageMs], os `.part` parados e, se ainda passar de [keep], os mais antigos.
     * Pastas dentro dela ficam (aqui só há arquivos).
     */
    internal fun folder(dir: File, nowMs: Long, ageMs: Long, keep: Int): Int {
        val files = dir.listFiles()?.filter { it.isFile } ?: return 0
        var removed = 0
        val left = files.filter { file ->
            val age = nowMs - file.lastModified()
            val stale = age >= ageMs || (file.name.endsWith(".part") && age >= STALE_MS)
            if (stale && file.delete()) removed++
            !stale
        }
        left.sortedByDescending { it.lastModified() }.drop(keep).forEach { if (it.delete()) removed++ }
        return removed
    }
}
