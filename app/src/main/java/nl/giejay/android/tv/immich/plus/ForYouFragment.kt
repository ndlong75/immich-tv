package nl.giejay.android.tv.immich.plus

import android.os.Bundle
import androidx.leanback.app.RowsSupportFragment
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.FocusHighlight
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ListRowPresenter
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.leanback.widget.Presenter
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.giejay.android.tv.immich.api.ApiClient
import nl.giejay.android.tv.immich.api.ApiClientConfig
import nl.giejay.android.tv.immich.timeline.MemoryLabels
import timber.log.Timber
import java.time.LocalDate

/**
 * "For you" start page, Google Photos style: a wide memories carousel on top,
 * then Recent, People, Places, Favorites and Albums rows. The last result is kept
 * in memory so coming back is instant; it refreshes in the background.
 */
class ForYouFragment : RowsSupportFragment() {

    private val rowsAdapter = ArrayObjectAdapter(plusRowPresenter())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        adapter = rowsAdapter
        onItemViewClickedListener = OnItemViewClickedListener { _, item, _, _ -> onClick(item) }
        cache?.let { show(it) }
        load()
    }

    private fun load() {
        lifecycleScope.launch {
            val started = System.currentTimeMillis()
            val rows = withContext(Dispatchers.IO) { fetchRows() }
            Timber.i("ForYou: loaded ${rows.size} rows in ${System.currentTimeMillis() - started} ms")
            if (rows.isEmpty()) return@launch
            cache = rows
            if (isAdded) show(rows)
        }
    }

    private fun show(rows: List<Pair<RowSpec, List<PlusItem>>>) {
        val firstLoad = rowsAdapter.size() == 0
        rowsAdapter.clear()
        rows.forEachIndexed { i, (spec, items) ->
            val row = ArrayObjectAdapter(spec.presenter).apply { addAll(0, items) }
            rowsAdapter.add(ListRow(HeaderItem(i.toLong(), spec.title), row))
        }
        if (firstLoad) mainFragmentAdapter.fragmentHost?.notifyDataReady(mainFragmentAdapter)
    }

    private suspend fun fetchRows(): List<Pair<RowSpec, List<PlusItem>>> = kotlinx.coroutines.coroutineScope {
        val api = ApiClient.getClient(ApiClientConfig.fromPrefs())
        val plus = PlusApi.get()
        val memories = async { api.getMemories().getOrNull().orEmpty() }
        val recent = async { plus.recent(40).getOrNull().orEmpty() }
        val people = async { api.listPeople().getOrNull().orEmpty() }
        val places = async { plus.cities().getOrNull().orEmpty() }
        val favorites = async { plus.favorites(40).getOrNull().orEmpty() }
        val albums = async { api.listAlbums().getOrNull().orEmpty() }

        val nowYear = LocalDate.now().year
        buildList {
            memories.await().filter { it.assets.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let { list ->
                add(RowSpec("Memories", heroPresenter) to list.map {
                    val years = MemoryLabels.yearsAgo(nowYear, it.data.year)
                    PlusItem.MemoryItem(it, if (years == 1) "1 year ago" else "$years years ago")
                })
            }
            recent.await().takeIf { it.isNotEmpty() }?.let { list ->
                add(RowSpec("Recent", photoPresenter) to list.map { PlusItem.Photo(it, list) })
            }
            people.await().sortedByDescending { it.assetCount ?: 0 }.take(30).takeIf { it.isNotEmpty() }?.let { list ->
                add(RowSpec("People", personPresenter) to list.map { PlusItem.PersonItem(it) })
            }
            places.await().take(30).takeIf { it.isNotEmpty() }?.let { list ->
                add(RowSpec("Places", placePresenter) to list.map { PlusItem.PlaceItem(it.exifInfo!!.city!!, it) })
            }
            favorites.await().takeIf { it.isNotEmpty() }?.let { list ->
                add(RowSpec("Favorites", photoPresenter) to list.map { PlusItem.Photo(it, list) })
            }
            albums.await().sortedByDescending { it.updatedAt }.take(20).takeIf { it.isNotEmpty() }?.let { list ->
                add(RowSpec("Albums", albumPresenter) to list.map { PlusItem.AlbumItem(it) })
            }
        }
    }

    private fun onClick(item: Any?) = handlePlusClick(this, item)

    // Start rows near the top instead of below Leanback's title area.
    override fun setAlignment(windowAlignOffsetFromTop: Int) = super.setAlignment(plusTopOffset())

    data class RowSpec(val title: String, val presenter: Presenter)

    companion object {
        private var cache: List<Pair<RowSpec, List<PlusItem>>>? = null
        private val heroPresenter = PlusCardPresenter(560, 315, preview = true)
        val photoPresenter = PlusCardPresenter(200, 200)
        val personPresenter = PlusCardPresenter(130, 130, circle = true, captionInside = false)
        val placePresenter = PlusCardPresenter(240, 160)
        private val albumPresenter = PlusCardPresenter(240, 160)
    }
}

internal fun plusTopOffset(): Int = (56 * android.content.res.Resources.getSystem().displayMetrics.density).toInt()

/** Rows without Leanback's zoom/dim/shadow; the cards animate themselves. */
fun plusRowPresenter() = ListRowPresenter(FocusHighlight.ZOOM_FACTOR_NONE, false).apply {
    shadowEnabled = false
    selectEffectEnabled = false
}

/** Shared click handling for every PlusItem. */
fun handlePlusClick(fragment: androidx.fragment.app.Fragment, item: Any?) {
    when (item) {
        is PlusItem.MemoryItem -> fragment.openPlusSlider(item.memory.assets, 0, story = true)
        is PlusItem.Photo -> fragment.openPlusSlider(item.group, item.group.indexOf(item.asset))
        is PlusItem.PersonItem -> fragment.openPerson(item.person.id.toString(), item.person.name)
        is PlusItem.PlaceItem -> fragment.openPlace(item.city)
        is PlusItem.AlbumItem -> fragment.openAlbum(item.album.id, item.album.albumName)
        is PlusItem.Chip -> item.onClick()
    }
}
