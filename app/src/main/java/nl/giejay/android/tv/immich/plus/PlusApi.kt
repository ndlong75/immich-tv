package nl.giejay.android.tv.immich.plus

import arrow.core.Either
import nl.giejay.android.tv.immich.api.ApiClientConfig
import nl.giejay.android.tv.immich.api.ApiClientFactory
import nl.giejay.android.tv.immich.api.model.Album
import nl.giejay.android.tv.immich.api.model.Asset
import nl.giejay.android.tv.immich.api.model.Person
import nl.giejay.android.tv.immich.api.model.SearchResponse
import nl.giejay.android.tv.immich.api.util.ApiUtil.executeAPICall
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.http.Query
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

/** Endpoints used only by this fork's extra screens (Immich v3 API). Kept apart from upstream's ApiService. */
interface PlusService {
    @POST("search/smart")
    suspend fun smart(@Body body: SmartSearchBody): Response<SearchResponse>

    @POST("search/metadata")
    suspend fun metadata(@Body body: MetadataSearchBody): Response<SearchResponse>

    @GET("search/cities")
    suspend fun cities(): Response<List<Asset>>

    @GET("search/person")
    suspend fun people(@Query("name") name: String): Response<List<Person>>

    @GET("people/{id}")
    suspend fun person(@Path("id") id: String): Response<Person>

    @PUT("people/{id}")
    suspend fun updatePerson(@Path("id") id: String, @Body body: RequestBody): Response<Person>

    @GET("server/config")
    suspend fun serverConfig(): Response<ServerConfig>

    @POST("albums")
    suspend fun createAlbum(@Body body: CreateAlbumBody): Response<Album>

    @PUT("albums/{id}/assets")
    suspend fun addToAlbum(@Path("id") id: String, @Body body: BulkIdsBody): Response<List<com.google.gson.JsonObject>>

    @POST("shared-links")
    suspend fun shareLink(@Body body: ShareLinkBody): Response<ShareLinkResponse>
}

data class SmartSearchBody(
    val query: String,
    val size: Int = 60,
    val page: Int = 1,
    val withExif: Boolean = true,
    val visibility: String = "timeline"
)

data class MetadataSearchBody(
    val city: String? = null,
    val ocr: String? = null,
    val isFavorite: Boolean? = null,
    val size: Int = 60,
    val page: Int = 1,
    val order: String = "desc",
    val withExif: Boolean = true,
    val visibility: String = "timeline"
)

data class ShareLinkBody(
    val assetIds: List<String>? = null,
    val albumId: String? = null,
    val type: String = if (albumId != null) "ALBUM" else "INDIVIDUAL",
    val allowDownload: Boolean = true,
    val showMetadata: Boolean = true,
    val expiresAt: String = Instant.now().plus(7, ChronoUnit.DAYS).toString()
)

data class ShareLinkResponse(val key: String?, val slug: String?)

data class ServerConfig(val externalDomain: String?)

data class CreateAlbumBody(val albumName: String, val assetIds: List<String>)

data class BulkIdsBody(val ids: List<String>)

/** Public address for share links when the server has no "External domain" set. */
const val PUBLIC_SHARE_HOST = "https://pic.lovahari.net"

class PlusApi private constructor(val config: ApiClientConfig) {
    private val service: PlusService = Retrofit.Builder()
        // Smart search waits for the server to load its CLIP model on the first query (10-30 s).
        .client(ApiClientFactory.getClient(config.disableSslVerification, config.apiKey, config.debugMode)
            .newBuilder().readTimeout(60, TimeUnit.SECONDS).build())
        .addConverterFactory(GsonConverterFactory.create())
        .baseUrl("${config.hostName}/api/")
        .build()
        .create(PlusService::class.java)

    suspend fun smartSearch(query: String, size: Int = 60): Either<String, List<Asset>> =
        executeAPICall(200) { service.smart(SmartSearchBody(query, size)) }.map { it.assets.items }

    /** Tiny query so the server loads its search model before the user types. */
    suspend fun warmUp() { smartSearch("photo", 1) }

    suspend fun textInPhotos(text: String, size: Int = 30): Either<String, List<Asset>> =
        executeAPICall(200) { service.metadata(MetadataSearchBody(ocr = text, size = size)) }.map { it.assets.items }

    suspend fun inCity(city: String, size: Int = 200): Either<String, List<Asset>> =
        executeAPICall(200) { service.metadata(MetadataSearchBody(city = city, size = size)) }.map { it.assets.items }

    suspend fun favorites(size: Int = 40): Either<String, List<Asset>> =
        executeAPICall(200) { service.metadata(MetadataSearchBody(isFavorite = true, size = size)) }.map { it.assets.items }

    suspend fun recent(size: Int = 40): Either<String, List<Asset>> =
        executeAPICall(200) { service.metadata(MetadataSearchBody(size = size)) }.map { it.assets.items }

    /** One asset per city, as cover photos. */
    suspend fun cities(): Either<String, List<Asset>> =
        executeAPICall(200) { service.cities() }.map { list -> list.filter { !it.exifInfo?.city.isNullOrBlank() } }

    suspend fun people(name: String): Either<String, List<Person>> =
        executeAPICall(200) { service.people(name) }.map { list -> list.filter { !it.name.isNullOrBlank() } }

    suspend fun person(id: String): Either<String, Person> = executeAPICall(200) { service.person(id) }

    /** [date] as yyyy-MM-dd, or null to remove. Sent as raw JSON because Gson drops nulls. */
    suspend fun setBirthDate(personId: String, date: String?): Either<String, Person> {
        val json = "{\"birthDate\":${date?.let { "\"$it\"" } ?: "null"}}"
        return executeAPICall(200) { service.updatePerson(personId, json.toRequestBody("application/json".toMediaType())) }
    }

    suspend fun createAlbum(name: String, assetIds: List<String>): Either<String, Album> =
        executeAPICall(201) { service.createAlbum(CreateAlbumBody(name, assetIds)) }

    suspend fun addToAlbum(albumId: String, assetIds: List<String>): Either<String, Int> =
        executeAPICall(200) { service.addToAlbum(albumId, BulkIdsBody(assetIds)) }
            .map { r -> r.count { it.get("success")?.asBoolean == true } }

    /** Public link to some photos, valid for 7 days. */
    suspend fun shareUrl(assetIds: List<String>): Either<String, String> = share(ShareLinkBody(assetIds = assetIds))

    /** Public link to a whole album, valid for 7 days. */
    suspend fun shareAlbumUrl(albumId: String): Either<String, String> = share(ShareLinkBody(albumId = albumId))

    /** Link on the server's external domain, else [PUBLIC_SHARE_HOST]. */
    private suspend fun share(body: ShareLinkBody): Either<String, String> {
        val host = executeAPICall(200) { service.serverConfig() }.getOrNull()?.externalDomain
            ?.takeIf { it.isNotBlank() } ?: PUBLIC_SHARE_HOST
        return executeAPICall(201) { service.shareLink(body) }.fold({ Either.Left(it) }, { r ->
            val path = r.slug?.let { "s/$it" } ?: r.key?.let { "share/$it" }
            if (path == null) Either.Left("No link returned") else Either.Right("${host.trimEnd('/')}/$path")
        })
    }

    companion object {
        @Volatile private var instance: PlusApi? = null
        fun get(): PlusApi {
            val config = ApiClientConfig.fromPrefs()
            return instance?.takeIf { it.config == config } ?: PlusApi(config).also { instance = it }
        }
    }
}
