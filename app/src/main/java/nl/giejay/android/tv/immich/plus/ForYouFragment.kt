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
import nl.giejay.android.tv.immich.api.model.Album
import nl.giejay.android.tv.immich.api.model.Asset
import nl.giejay.android.tv.immich.api.model.Memory
import nl.giejay.android.tv.immich.api.model.Person
import nl.giejay.android.tv.immich.timeline.MemoryLabels
import timber.log.Timber
import java.time.LocalDate

/**
 * "For you" start page, Google Photos style: a wide memories carousel on top,
 * then Recent, People, Places, Favorites and Albums rows. The last result is kept
 * in memory and on disk so the page is instant; it refreshes in the background.
 */
class ForYouFragment : RowsSupportFragment() {

    private val rowsAdapter = ArrayObjectAdapter(plusRowPresenter())
    private var shown: ForYouData? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        adapter = rowsAdapter
        onItemViewClickedListener = OnItemViewClickedListener { _, item, _, _ -> onClick(item) }
        lifecycleScope.launch {
            // Last result first (memory, else disk) so the page is instant, then refresh quietly.
            val cached = memoryCache ?: withContext(Dispatchers.IO) { readDisk() }
            cached?.let { show(it) }
            val started = System.currentTimeMillis()
            val fresh = withContext(Dispatchers.IO) { fetchData() }
            Timber.i("ForYou: refreshed in ${System.currentTimeMillis() - started} ms, cached=${cached != null}")
            if (fresh.isEmpty()) return@launch
            memoryCache = fresh
            withContext(Dispatchers.IO) { writeDisk(fresh) }
            if (isAdded && fresh != shown) show(fresh)
        }
        if (!updateChecked) {
            updateChecked = true
            offerUpdateIfAny()
        }
    }

    private fun show(data: ForYouData) {
        val firstLoad = shown == null
        shown = data
        rowsAdapter.clear()
        toRows(data).forEachIndexed { i, (spec, items) ->
            val row = ArrayObjectAdapter(spec.presenter).apply { addAll(0, items) }
            rowsAdapter.add(ListRow(HeaderItem(i.toLong(), spec.title), row))
        }
        if (firstLoad) {
            setSelectedPosition(0, false)
            mainFragmentAdapter.fragmentHost?.notifyDataReady(mainFragmentAdapter)
        }
    }

    private suspend fun fetchData(): ForYouData = kotlinx.coroutines.coroutineScope {
        val api = ApiClient.getClient(ApiClientConfig.fromPrefs())
        val plus = PlusApi.get()
        val memories = async { api.getMemories().getOrNull().orEmpty() }
        val recent = async { plus.recent(40).getOrNull().orEmpty() }
        val people = async { api.listPeople().getOrNull().orEmpty() }
        val places = async { plus.cities().getOrNull().orEmpty() }
        val favorites = async { plus.favorites(40).getOrNull().orEmpty() }
        val albums = async { api.listAlbums().getOrNull().orEmpty() }
        ForYouData(
            memories.await().filter { it.assets.isNotEmpty() },
            recent.await(),
            people.await().sortedByDescending { it.assetCount ?: 0 }.take(30),
            places.await().take(30),
            favorites.await(),
            albums.await().sortedByDescending { it.updatedAt }.take(20)
        )
    }

    private fun toRows(d: ForYouData): List<Pair<RowSpec, List<PlusItem>>> {
        val nowYear = LocalDate.now().year
        return buildList {
            if (d.memories.isNotEmpty()) add(RowSpec("Memories", heroPresenter) to d.memories.map {
                val years = MemoryLabels.yearsAgo(nowYear, it.data.year)
                PlusItem.MemoryItem(it, if (years == 1) "1 year ago" else "$years years ago")
            })
            if (d.recent.isNotEmpty()) add(RowSpec("Recent", photoPresenter) to d.recent.map { PlusItem.Photo(it, d.recent) })
            if (d.people.isNotEmpty()) add(RowSpec("People", personPresenter) to d.people.map { PlusItem.PersonItem(it) })
            val places = d.places.filter { !it.exifInfo?.city.isNullOrBlank() }
            if (places.isNotEmpty()) add(RowSpec("Places", placePresenter) to places.map { PlusItem.PlaceItem(it.exifInfo!!.city!!, it) })
            if (d.favorites.isNotEmpty()) add(RowSpec("Favorites", photoPresenter) to d.favorites.map { PlusItem.Photo(it, d.favorites) })
            if (d.albums.isNotEmpty()) add(RowSpec("Albums", albumPresenter) to d.albums.map { PlusItem.AlbumItem(it) })
        }
    }

    private fun cacheFile() = java.io.File(requireContext().cacheDir, "plus_foryou.json")

    private fun readDisk(): ForYouData? = runCatching {
        cacheFile().takeIf { it.exists() }?.reader()?.use { gson.fromJson(it, ForYouData::class.java) }
    }.getOrNull()

    private fun writeDisk(d: ForYouData) {
        runCatching { cacheFile().writer().use { gson.toJson(d, it) } }
    }

    private fun onClick(item: Any?) = handlePlusClick(this, item)

    // Start rows near the top instead of below Leanback's title area.
    override fun setAlignment(windowAlignOffsetFromTop: Int) = super.setAlignment(plusTopOffset())

    data class RowSpec(val title: String, val presenter: Presenter)

    data class ForYouData(
        val memories: List<Memory>,
        val recent: List<Asset>,
        val people: List<Person>,
        val places: List<Asset>,
        val favorites: List<Asset>,
        val albums: List<Album>
    ) {
        fun isEmpty() = memories.isEmpty() && recent.isEmpty() && people.isEmpty() && albums.isEmpty()
    }

    companion object {
        private var memoryCache: ForYouData? = null
        private var updateChecked = false
        private val gson = com.google.gson.GsonBuilder().setDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ").create()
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
