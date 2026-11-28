package nl.giejay.android.tv.immich.home

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.leanback.app.BrowseSupportFragment
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.ClassPresenterSelector
import androidx.leanback.widget.DividerPresenter
import androidx.leanback.widget.DividerRow
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRowPresenter
import androidx.leanback.widget.PageRow
import androidx.leanback.widget.PresenterSelector
import androidx.leanback.widget.Row
import androidx.leanback.widget.RowHeaderPresenter
import androidx.leanback.widget.SectionRow
import nl.giejay.android.tv.immich.ImmichApplication
import nl.giejay.android.tv.immich.R
import nl.giejay.android.tv.immich.album.AlbumFragment
import nl.giejay.android.tv.immich.assets.AllAssetFragment
import nl.giejay.android.tv.immich.assets.FolderFragment
import nl.giejay.android.tv.immich.assets.RandomAssetsFragment
import nl.giejay.android.tv.immich.plus.ForYouFragment
import nl.giejay.android.tv.immich.plus.SearchFragment
import nl.giejay.android.tv.immich.people.PeopleFragment
import nl.giejay.android.tv.immich.settings.SettingsFragment
import nl.giejay.android.tv.immich.shared.fragment.GridFragment
import nl.giejay.android.tv.immich.shared.prefs.HIDDEN_HOME_ITEMS
import nl.giejay.android.tv.immich.shared.prefs.PreferenceManager
import nl.giejay.android.tv.immich.timeline.TimelineFragment
import nl.giejay.android.tv.immich.timeline.TimelineJump
import timber.log.Timber

class HomeFragment : BrowseSupportFragment() {
    private lateinit var mRowsAdapter: ArrayObjectAdapter
    private lateinit var rows: List<PageRow>
    val immichRowPresenter = ImmichRowPresenter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Timber.i("Loaded Home")

        setupUi()
        loadData()

        mainFragmentRegistry.registerFragment(PageRow::class.java, PageRowFragmentFactory())
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        headersSupportFragment.setOnHeaderViewSelectedListener { _, row ->
            selectedPosition = row?.let { mRowsAdapter.indexOf(it) } ?: 0
            val name = row?.headerItem?.name ?: "-"
            // Timeline is a full-bleed mosaic — never show the Leanback page title there
            // (it flashes and slides away when entering the page).
            if (name == getString(R.string.timeline) || name == FOR_YOU || name == SEARCH) {
                title = ""
                showTitle(false)
            } else {
                title = name
            }
        }

        headersSupportFragment.setOnHeaderClickedListener { _, row ->
            if (row.headerItem.name == getString(R.string.edit)) {
                immichRowPresenter.editMode = !immichRowPresenter.editMode
                if(immichRowPresenter.editMode){
                    mRowsAdapter.clear()
                    mRowsAdapter.addAll(0, rows.filter { it.headerItem.name != getString(R.string.settings) })
                } else {
                    mRowsAdapter.clear();
                    mRowsAdapter.addAll(0, rows.filter { !PreferenceManager.itemInStringSet(it.headerItem.name, HIDDEN_HOME_ITEMS) })
                }
                adapter.notifyItemRangeChanged(0, mRowsAdapter.size());
            } else if(immichRowPresenter.editMode){
                PreferenceManager.toggleStringSetItem(row.headerItem.name, HIDDEN_HOME_ITEMS)
                adapter.notifyItemRangeChanged(0, mRowsAdapter.size())
            } else{
                if (!this.isInHeadersTransition) {
                    this.startHeadersTransition(false)
//                    this.mainFragment.requireView().requestFocus()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (TimelineJump.requested) {
            TimelineJump.requested = false
            val index = (0 until mRowsAdapter.size()).firstOrNull {
                (mRowsAdapter.get(it) as Row).headerItem.name == getString(R.string.timeline)
            } ?: return
            showTimelinePage(index, attemptsLeft = 15)
        }
    }

    /** Leanback may still be building the page, so keep retrying until the menu is closed on Timeline. */
    private fun showTimelinePage(index: Int, attemptsLeft: Int) {
        val v = view ?: return
        v.postDelayed({
            if (!isAdded) return@postDelayed
            val onTimeline = mRowsAdapter.size() > index &&
                (mRowsAdapter.get(index) as Row).headerItem.name == getString(R.string.timeline) &&
                selectedPosition == index
            if (!onTimeline) setSelectedPosition(index, false)
            if (isShowingHeaders && !isInHeadersTransition) startHeadersTransition(false)
            if ((!onTimeline || isShowingHeaders) && attemptsLeft > 0) showTimelinePage(index, attemptsLeft - 1)
        }, 150)
    }

    private fun setupUi() {
        headersState = HEADERS_ENABLED
        isHeadersTransitionOnBackEnabled = true
        brandColor = resources.getColor(android.R.color.black)
        // First page is Timeline, which never shows a Browse title.
        title = ""
        showTitle(false)
//        setOnSearchClickedListener {
//            Toast.makeText(
//                activity, "Search!", Toast.LENGTH_SHORT
//            ).show()
//        }

        // Lines of code to be added
        val sHeaderPresenter: PresenterSelector = ClassPresenterSelector()
            .addClassPresenter(DividerRow::class.java, DividerPresenter())
            .addClassPresenter(
                SectionRow::class.java,
                RowHeaderPresenter()
            )
            .addClassPresenter(Row::class.java, immichRowPresenter)

        setHeaderPresenterSelector(sHeaderPresenter)
    }

    private fun loadData() {
        mRowsAdapter = ArrayObjectAdapter(ListRowPresenter())
        adapter = mRowsAdapter
        rows = createRows()
        mRowsAdapter.addAll(0, rows.filter { !PreferenceManager.itemInStringSet(it.headerItem.name, HIDDEN_HOME_ITEMS) })
    }

    private fun createRows(): List<PageRow> {
        return HEADERS.mapIndexed { index, header -> PageRow(HeaderItem(index.toLong(), header.name)) }
    }

    private class PageRowFragmentFactory : FragmentFactory<Fragment>() {
        override fun createFragment(rowObj: Any): Fragment {
            val row = rowObj as Row
            Timber.i("Going to show page: ${row.headerItem.name}")
            return HEADERS[row.headerItem.id.toInt()].fragment()
        }
    }

    companion object {
        const val FOR_YOU = "For you"
        const val SEARCH = "Search"
        private val HEADERS: List<Header> = listOf(
            Header(FOR_YOU) { ForYouFragment() },
            Header(SEARCH) { SearchFragment() },
            Header(ImmichApplication.appContext!!.getString(R.string.timeline)) { TimelineFragment() },
            Header(ImmichApplication.appContext!!.getString(R.string.albums)) {
                AlbumFragment().apply {
                    arguments = bundleOf("selectionMode" to false)
                }
            },
            Header(ImmichApplication.appContext!!.getString(R.string.photos)) { AllAssetFragment() },
            Header(ImmichApplication.appContext!!.getString(R.string.random)) { RandomAssetsFragment() },
            Header(ImmichApplication.appContext!!.getString(R.string.people)) { PeopleFragment() },
            Header(ImmichApplication.appContext!!.getString(R.string.folders)) { FolderFragment() },
            Header(ImmichApplication.appContext!!.getString(R.string.settings)) { SettingsFragment() },
        )
    }
}

class Header(val name: String, var show: Boolean = false, val fragment: () -> Fragment)
