package com.slowcore.studio.storage

import java.io.File

/**
 * Higiene de disco e checagem de espaço mínimo livre para downloads e importações locais.
 * Remove apenas entradas `tmp_*` antigas deixadas por morte de processo ou falha abrupta,
 * preservando pastas temporárias recentes em uso e todos os arquivos reais do usuário.
 */
object StorageHygiene {
    const val DEFAULT_TMP_MAX_AGE_MS = 10L * 60 * 1000
    const val MIN_DOWNLOAD_FREE_BYTES = 50L * 1024 * 1024
    const val MIN_IMPORT_FREE_BYTES = 20L * 1024 * 1024

    fun cleanupStaleTempEntries(
        rootDir: File,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_TMP_MAX_AGE_MS,
    ): Int {
        if (!rootDir.isDirectory) return 0
        var removed = 0
        val safeMaxAge = maxAgeMs.coerceAtLeast(0L)
        for (entry in rootDir.listFiles().orEmpty()) {
            if (!entry.name.startsWith("tmp_")) continue
            val ageMs = nowMs - entry.lastModified()
            if (ageMs < safeMaxAge) continue
            val deleted = if (entry.isDirectory) entry.deleteRecursively() else entry.delete()
            if (deleted) {
                removed += 1
            }
        }
        return removed
    }

    fun hasEnoughFreeSpace(usableBytes: Long, minRequiredBytes: Long): Boolean =
        usableBytes >= minRequiredBytes

    fun hasEnoughFreeSpace(dir: File, minRequiredBytes: Long): Boolean {
        var probe: File? = dir
        while (probe != null && !probe.exists()) {
            probe = probe.parentFile
        }
        val target = probe ?: return true
        return hasEnoughFreeSpace(target.usableSpace, minRequiredBytes)
    }
}
