package nl.giejay.android.tv.immich.api.model

import java.util.UUID

data class Person(
    val name: String?,
    val id: UUID,
    val thumbnailPath: String,
    val assetCount: Int? = null,
    val birthDate: String? = null
)

data class PersonStatistics(val assets: Int)

data class PeopleResponse(val total: Int,
                          val hasNextPage: Boolean,
                          val people: List<Person>)