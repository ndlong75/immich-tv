package nl.giejay.android.tv.immich.plus

import android.os.Bundle
import androidx.leanback.app.RowsSupportFragment
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.giejay.android.tv.immich.api.ApiClient
import nl.giejay.android.tv.immich.api.ApiClientConfig
import nl.giejay.android.tv.immich.shared.prefs.PreferenceManager

/**
 * Search page: a search box plus one-press suggestions (recent searches, ideas, people, places).
 * A query runs Immich smart search (CLIP), text-in-photo (OCR), people and place matching at once.
 */
class SearchFragment : RowsSupportFragment() {

    private val rowsAdapter = ArrayObjectAdapter(plusRowPresenter())
    private val chipPresenter = PlusChipPresenter()
    private var people: List<PlusItem.PersonItem> = emptyList()
    private var places: List<PlusItem.PlaceItem> = emptyList()
    private var query: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        adapter = rowsAdapter
        onItemViewClickedListener = OnItemViewClickedListener { _, item, _, _ -> handlePlusClick(this, item) }
        renderSuggestions()
        mainFragmentAdapter.fragmentHost?.notifyDataReady(mainFragmentAdapter)
        lifecycleScope.launch {
            val api = ApiClient.getClient(ApiClientConfig.fromPrefs())
            val (p, c) = withContext(Dispatchers.IO) {
                coroutineScope {
                    val p = async { api.listPeople().getOrNull().orEmpty() }
                    val c = async { PlusApi.get().cities().getOrNull().orEmpty() }
                    p.await() to c.await()
                }
            }
            people = p.sortedByDescending { it.assetCount ?: 0 }.map { PlusItem.PersonItem(it) }
            places = c.map { PlusItem.PlaceItem(it.exifInfo!!.city!!, it) }
            if (isAdded && query == null) renderSuggestions()
        }
    }

    private fun searchBox() = PlusItem.Chip(query?.let { "\"$it\" - search again" } ?: "Search your photos", primary = true) {
        askText("Search your photos") { run(it) }
    }

    private fun renderSuggestions() {
        rowsAdapter.clear()
        addRow("Search", listOf(searchBox()) + recent().map { q -> PlusItem.Chip(q) { run(q) } }, chipPresenter)
        addRow("Ideas", IDEAS.map { q -> PlusItem.Chip(q) { run(q) } }, chipPresenter)
        if (people.isNotEmpty()) addRow("People", people.take(20), ForYouFragment.personPresenter)
        if (places.isNotEmpty()) addRow("Places", places.take(20), ForYouFragment.placePresenter)
    }

    private fun run(q: String) {
        query = q
        remember(q)
        rowsAdapter.clear()
        addRow("Search", listOf(searchBox(), PlusItem.Chip("Clear") { query = null; renderSuggestions() }), chipPresenter)
        lifecycleScope.launch {
            val plus = PlusApi.get()
            val (smart, ocr) = withContext(Dispatchers.IO) {
                coroutineScope {
                    val s = async { plus.smartSearch(q, 80).getOrNull().orEmpty() }
                    val o = async { plus.textInPhotos(q, 40).getOrNull().orEmpty() }
                    s.await() to o.await()
                }
            }
            if (!isAdded || query != q) return@launch
            val needle = q.lowercase()
            val matchPeople = people.filter { it.person.name.orEmpty().lowercase().contains(needle) }
            val matchPlaces = places.filter { it.city.lowercase().contains(needle) }
            if (matchPeople.isNotEmpty()) addRow("People", matchPeople, ForYouFragment.personPresenter)
            if (matchPlaces.isNotEmpty()) addRow("Places", matchPlaces, ForYouFragment.placePresenter)
            if (smart.isNotEmpty()) addRow("Photos matching \"$q\"", smart.map { PlusItem.Photo(it, smart) }, ForYouFragment.photoPresenter)
            val ocrOnly = ocr.filter { a -> smart.none { it.id == a.id } }
            if (ocrOnly.isNotEmpty()) addRow("Text in photos", ocrOnly.map { PlusItem.Photo(it, ocrOnly) }, ForYouFragment.photoPresenter)
            if (smart.isEmpty() && ocrOnly.isEmpty() && matchPeople.isEmpty() && matchPlaces.isEmpty()) {
                addRow("No results for \"$q\"", IDEAS.map { idea -> PlusItem.Chip(idea) { run(idea) } }, chipPresenter)
            }
            setSelectedPosition(if (rowsAdapter.size() > 1) 1 else 0, true)
        }
    }

    private fun addRow(title: String, items: List<PlusItem>, presenter: androidx.leanback.widget.Presenter) {
        val row = ArrayObjectAdapter(presenter).apply { addAll(0, items) }
        rowsAdapter.add(ListRow(HeaderItem(rowsAdapter.size().toLong(), title), row))
    }

    private fun recent(): List<String> =
        PreferenceManager.sharedPreference.getString(RECENT_KEY, "").orEmpty().split('\n').filter { it.isNotBlank() }

    private fun remember(q: String) {
        val list = (listOf(q) + recent().filter { !it.equals(q, ignoreCase = true) }).take(8)
        PreferenceManager.sharedPreference.edit().putString(RECENT_KEY, list.joinToString("\n")).apply()
    }

    companion object {
        private const val RECENT_KEY = "plus_recent_searches"
        private val IDEAS = listOf("Beach", "Birthday", "Food", "Mountains", "Sunset", "Dog", "Cat", "Flowers", "Snow", "Selfie", "Car", "Christmas")
    }
}
