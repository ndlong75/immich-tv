package nl.giejay.android.tv.immich.plus

import android.app.AlertDialog
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.giejay.android.tv.immich.api.ApiClient
import nl.giejay.android.tv.immich.api.ApiClientConfig

typealias MenuItem = Pair<String, () -> Unit>

/** Simple list menu for the ☰ Menu button. */
fun Fragment.showMenu(items: List<MenuItem>) {
    if (items.isEmpty()) return
    AlertDialog.Builder(requireContext())
        .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
        .show()
}

fun Fragment.hideHint() {
    val root = view as? android.widget.FrameLayout ?: return
    root.findViewWithTag<android.view.View>("plus_hint")?.let { root.removeView(it) }
}

/** "Add to album": pick an existing album or make a new one, then offer to send that album to a phone. */
fun Fragment.addToAlbum(assetIds: List<String>, onDone: () -> Unit = {}) {
    if (assetIds.isEmpty()) return
    lifecycleScope.launch {
        val albums = withContext(Dispatchers.IO) {
            ApiClient.getClient(ApiClientConfig.fromPrefs()).listAlbums().getOrNull().orEmpty()
        }.sortedByDescending { it.updatedAt }
        if (!isAdded) return@launch
        val items = listOf<MenuItem>("➕  New album…" to {
            askText("Name of the new album", button = "Create") { name ->
                saveToAlbum(assetIds, onDone, "\"$name\"") { PlusApi.get().createAlbum(name, assetIds).map { it.id to it.albumName } }
            }
        }) + albums.map { album ->
            "${album.albumName}  (${album.assetCount})" to {
                saveToAlbum(assetIds, onDone, "\"${album.albumName}\"") {
                    PlusApi.get().addToAlbum(album.id, assetIds).map { album.id to album.albumName }
                }
            }
        }
        AlertDialog.Builder(requireContext())
            .setTitle("Add ${assetIds.size} to album")
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .show()
    }
}

private fun Fragment.saveToAlbum(
    assetIds: List<String>,
    onDone: () -> Unit,
    label: String,
    save: suspend () -> arrow.core.Either<String, Pair<String, String>>
) {
    val ctx = requireContext()
    lifecycleScope.launch {
        val result = withContext(Dispatchers.IO) { save() }
        if (!isAdded) return@launch
        result.fold(
            { Toast.makeText(ctx, "Could not save to album: $it", Toast.LENGTH_LONG).show() },
            { (albumId, albumName) ->
                onDone()
                AlertDialog.Builder(ctx)
                    .setTitle("Added ${assetIds.size} to $label")
                    .setMessage("Send the whole album to a phone?")
                    .setPositiveButton("Send album to phone") { _, _ -> sendAlbumToPhone(albumId, albumName) }
                    .setNegativeButton("Done", null)
                    .show()
            }
        )
    }
}
