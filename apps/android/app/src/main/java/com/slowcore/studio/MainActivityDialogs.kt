package com.slowcore.studio

import android.text.InputFilter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.playlist.PersonalPlaylistTrack
import com.slowcore.studio.playlist.PlaylistCollectionStore

/**
 * Diálogos nativos auxiliares usados pela MainActivity (compartilhamento externo e playlists).
 */
internal object MainActivityDialogs {

    fun showYouTubeShareDialog(activity: MainActivity, target: SharedTarget) {
        val (tabId, hostMarker, url) = when (target) {
            is SharedTarget.YouTubeMobile ->
                Triple(R.id.nav_youtube, MainActivity.YOUTUBE_MOBILE_HOST, target.url)
            is SharedTarget.YouTubeMusic ->
                Triple(R.id.nav_ytmusic, MainActivity.YOUTUBE_MUSIC_HOST, target.url)
            else -> return
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.share_yt_title)
            .setMessage(R.string.share_yt_message)
            .setPositiveButton(R.string.share_yt_action_play) { _, _ ->
                activity.openWebUrl(tabId, hostMarker, url)
            }
            .setNeutralButton(R.string.share_yt_action_download) { _, _ ->
                activity.showPlaylistsTab()
                val started = PersonalPlaylistManager.startDownload(activity, url)
                val msgRes = if (started) {
                    R.string.playlist_download_started
                } else {
                    R.string.playlist_download_busy
                }
                Toast.makeText(activity, msgRes, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.share_yt_action_cancel, null)
            .show()
    }

    fun showDrmShareNotice(activity: MainActivity, serviceName: String) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.share_drm_title, serviceName))
            .setMessage(activity.getString(R.string.share_drm_message))
            .setPositiveButton(R.string.share_drm_action_local) { _, _ -> activity.showLocalTab() }
            .setNeutralButton(R.string.share_drm_action_bubble) { _, _ ->
                activity.requestFloatingBubble()
            }
            .setNegativeButton(R.string.share_drm_action_close, null)
            .show()
    }

    /** Janela nativa pós-download: funciona com segurança tanto na aba Playlists quanto na gaveta do YouTube. */
    fun showAddToPlaylistDialog(activity: MainActivity, track: PersonalPlaylistTrack) {
        if (activity.isFinishing || activity.isDestroyed) return
        val collectionStore = PersonalPlaylistManager.getCollectionStore(activity)
        val playlists = collectionStore.list()
        val labels = playlists.map { it.name }.toTypedArray()
        val checked = BooleanArray(playlists.size) { index ->
            track.id in playlists[index].trackIds
        }

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.add_to_playlist_title)
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton(R.string.add_to_playlist_save) { _, _ ->
                val selectedIds = playlists.indices
                    .filter { checked[it] }
                    .map { playlists[it].id }
                    .toSet()
                collectionStore.setTrackMembership(track.id, selectedIds)
                PersonalPlaylistManager.notifyCollectionsChanged()
                val msg = if (selectedIds.isEmpty()) {
                    activity.getString(R.string.add_to_playlist_saved_none)
                } else {
                    activity.getString(R.string.add_to_playlist_saved, track.title)
                }
                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton(R.string.add_to_playlist_new) { _, _ ->
                val selectedIds = playlists.indices
                    .filter { checked[it] }
                    .map { playlists[it].id }
                    .toSet()
                showCreatePlaylistForTrackDialog(activity, track, selectedIds)
            }
            .setNegativeButton(R.string.share_yt_action_cancel, null)
            .show()
    }

    fun showCreatePlaylistForTrackDialog(
        activity: MainActivity,
        track: PersonalPlaylistTrack,
        selectedPlaylistIds: Set<String>,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val padding = (20 * activity.resources.displayMetrics.density).toInt()
        val input = EditText(activity).apply {
            isSingleLine = true
            hint = activity.getString(R.string.add_to_playlist_new_hint)
            filters = arrayOf(InputFilter.LengthFilter(PlaylistCollectionStore.MAX_NAME_LENGTH))
        }
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, 0)
            addView(input)
        }

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.add_to_playlist_new_title)
            .setView(container)
            .setPositiveButton(R.string.add_to_playlist_new_create) { _, _ ->
                val collectionStore = PersonalPlaylistManager.getCollectionStore(activity)
                val created = collectionStore.save(
                    id = null,
                    name = input.text?.toString().orEmpty(),
                )
                if (created == null) {
                    Toast.makeText(
                        activity,
                        R.string.add_to_playlist_new_empty,
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@setPositiveButton
                }
                collectionStore.setTrackMembership(track.id, selectedPlaylistIds + created.id)
                PersonalPlaylistManager.notifyCollectionsChanged()
                Toast.makeText(
                    activity,
                    activity.getString(R.string.add_to_playlist_created, created.name),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            .setNegativeButton(R.string.share_yt_action_cancel, null)
            .show()
    }
}
