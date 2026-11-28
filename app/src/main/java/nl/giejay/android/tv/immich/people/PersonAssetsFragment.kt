package nl.giejay.android.tv.immich.people

import android.app.AlertDialog
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.giejay.android.tv.immich.api.model.Person
import nl.giejay.android.tv.immich.plus.PlusApi
import nl.giejay.android.tv.immich.plus.currentAge
import nl.giejay.android.tv.immich.plus.editBirthday
import nl.giejay.android.tv.immich.plus.showHint
import arrow.core.Either
import nl.giejay.android.tv.immich.api.ApiClient
import nl.giejay.android.tv.immich.api.model.Asset
import nl.giejay.android.tv.immich.assets.GenericAssetFragment
import java.util.UUID

class PersonAssetsFragment : GenericAssetFragment() {
    private lateinit var personId: String
    private lateinit var personName: String
    private var birthDate: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        personId = PersonAssetsFragmentArgs.fromBundle(requireArguments()).personId
        personName = PersonAssetsFragmentArgs.fromBundle(requireArguments()).personName
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            birthDate = withContext(Dispatchers.IO) { PlusApi.get().person(personId).getOrNull()?.birthDate }
            if (isAdded) title = titleText()
        }
    }

    override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        showHint("Press ☰ Menu to set a birthday or jump to a date")
    }

    private fun titleText() = personName + (currentAge(birthDate)?.let { " · age $it" } ?: "")

    /** Menu: set birthday or jump to a date. */
    override fun onMenuKey() {
        val items = arrayOf(if (birthDate == null) "Set birthday" else "Change birthday", "Jump to date")
        AlertDialog.Builder(requireContext()).setItems(items) { _, which ->
            if (which == 1) super.onMenuKey()
            else editBirthday(Person(personName, UUID.fromString(personId), "", birthDate = birthDate)) {
                birthDate = it
                title = titleText()
            }
        }.show()
    }

    override suspend fun loadItems(
        apiClient: ApiClient,
        page: Int,
        pageCount: Int
    ): Either<String, List<Asset>> {
        return apiClient.listAssets(page,
            pageCount,
            random = false,
            order = "desc",
            endDate = jumpMonth?.atEndOfMonth()?.atTime(java.time.LocalTime.MAX),
            contentType = currentFilter,
            personIds = listOf(UUID.fromString(personId)),
            isFavorite = isFavoriteFilter).map { it.assets }
    }

    override suspend fun loadDateBuckets(apiClient: ApiClient) = apiClient.getTimeBuckets(personId = personId).getOrNull()

    override fun showMediaCount(): Boolean {
        return false
    }


    override fun setTitle(response: List<Asset>) {
        title = titleText()
    }
}
