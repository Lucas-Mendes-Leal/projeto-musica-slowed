package com.slowcore.nativo.library

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.playlist.PersonalPlaylistStore
import com.slowcore.studio.playlist.PersonalPlaylistTrack
import com.slowcore.studio.storage.LibraryBridgeRules

/**
 * N6.1: a biblioteca do app antigo, lida pela porta que ele abre só para apps com a mesma
 * assinatura (`LibraryBridgeProvider`). Aqui só se lê; copiar fica para a N6.1b.
 */
object OldAppLibrary {
    sealed interface Status {
        /** O app antigo não está no celular. */
        data object Missing : Status

        /** Está, mas numa versão sem a porta, ou assinado com outra chave. */
        data class NoBridge(val reason: String) : Status

        data class Ready(val tracks: List<PersonalPlaylistTrack>, val summary: LibraryBridgeRules.Summary) : Status
    }

    fun uri(vararg path: String): Uri =
        Uri.Builder().scheme("content").authority(LibraryBridgeRules.AUTHORITY).apply { path.forEach(::appendPath) }.build()

    /** Lê a lista do app antigo e compara com a deste. Faz leitura de disco: chamar fora da tela. */
    fun status(context: Context): Status {
        val pm = context.packageManager
        val installed = runCatching { pm.getPackageInfo(LibraryBridgeRules.OLD_APP_PACKAGE, 0) }.isSuccess
        if (!installed) return Status.Missing
        if (pm.resolveContentProvider(LibraryBridgeRules.AUTHORITY, 0) == null) {
            return Status.NoBridge("Atualize o app antigo do SlowCore para trazer as músicas dele.")
        }
        if (context.checkSelfPermission(LibraryBridgeRules.PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            return Status.NoBridge("O app antigo foi instalado de outro lugar e não deixa este ler as músicas. Use o backup .json.")
        }
        val raw = runCatching {
            context.contentResolver.openInputStream(uri(LibraryBridgeRules.PATH_TRACKS))?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull() ?: return Status.NoBridge("Não foi possível ler as músicas do app antigo. Abra o app antigo uma vez e tente de novo.")
        val tracks = PersonalPlaylistStore.parseTracksJson(raw)
            ?: return Status.NoBridge("A lista de músicas do app antigo veio estragada.")
        val local = PersonalPlaylistManager.getStore(context).list()
        return Status.Ready(tracks, LibraryBridgeRules.summarize(tracks, local))
    }
}
