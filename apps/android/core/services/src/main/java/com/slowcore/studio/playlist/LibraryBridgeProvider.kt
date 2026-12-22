package com.slowcore.studio.playlist

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.slowcore.studio.storage.LibraryBridgeRules
import java.io.File
import java.io.FileNotFoundException

/**
 * N6.1: a porta do app antigo para o app novo copiar a biblioteca. Só leitura, e só para apps
 * com a mesma assinatura (a permissão `signature` no manifesto, conferida de novo aqui).
 * Entrega a lista de músicas, o backup `.json` e o áudio e a capa de cada música da lista.
 */
class LibraryBridgeProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException()
        if (ctx.checkCallingOrSelfPermission(LibraryBridgeRules.PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Só o SlowCore pode ler a biblioteca.")
        }
        if (mode != "r") throw SecurityException("A biblioteca é só para leitura.")
        val segments = uri.pathSegments
        return when {
            segments == listOf(LibraryBridgeRules.PATH_TRACKS) ->
                pipe(PersonalPlaylistManager.getStore(ctx).toJsonArrayString())
            segments == listOf(LibraryBridgeRules.PATH_BACKUP) ->
                pipe(PersonalPlaylistManager.exportBackupJson(ctx, null))
            segments.size == 2 && segments[0] == LibraryBridgeRules.PATH_FILE ->
                ParcelFileDescriptor.open(servable(ctx, segments[1]), ParcelFileDescriptor.MODE_READ_ONLY)
            else -> throw FileNotFoundException()
        }
    }

    /** O arquivo pedido, se ele é o áudio ou a capa de uma música da lista e está dentro da pasta. */
    private fun servable(ctx: android.content.Context, name: String): File {
        val tracks = PersonalPlaylistManager.getStore(ctx).list()
        if (name !in LibraryBridgeRules.servableFiles(tracks)) throw FileNotFoundException()
        val dir = PersonalPlaylistManager.playlistDir(ctx).canonicalFile
        val file = File(dir, name).canonicalFile
        if (file.parentFile != dir || !file.isFile) throw FileNotFoundException()
        return file
    }

    private fun pipe(text: String): ParcelFileDescriptor {
        val (read, write) = ParcelFileDescriptor.createPipe()
        Thread {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write(text.toByteArray()) }
            }.onFailure { Log.w(TAG, "a lista não foi até o fim", it) }
        }.apply { name = "slowcore-library-bridge" }.start()
        return read
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private companion object {
        const val TAG = "SlowCoreBridge"
    }
}
