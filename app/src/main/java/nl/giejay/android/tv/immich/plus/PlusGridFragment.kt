package nl.giejay.android.tv.immich.plus

import android.os.Bundle
import android.widget.Toast
import androidx.leanback.app.VerticalGridSupportFragment
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.FocusHighlight
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.leanback.widget.VerticalGridPresenter
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Photo grid for one place (city). */
class PlusGridFragment : VerticalGridSupportFragment() {

    private val items = ArrayObjectAdapter(PlusCardPresenter(170, 170))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val city = requireArguments().getString(ARG_CITY).orEmpty()
        title = city
        setGridPresenter(VerticalGridPresenter(FocusHighlight.ZOOM_FACTOR_NONE, false).apply {
            numberOfColumns = 5
            shadowEnabled = false
        })
        adapter = items
        onItemViewClickedListener = OnItemViewClickedListener { _, item, _, _ -> handlePlusClick(this, item) }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { PlusApi.get().inCity(city) }
            if (!isAdded) return@launch
            result.fold(
                { Toast.makeText(requireContext(), it, Toast.LENGTH_LONG).show() },
                { assets -> items.addAll(0, assets.map { PlusItem.Photo(it, assets) }) }
            )
        }
    }

    companion object {
        const val ARG_CITY = "city"
    }
}
