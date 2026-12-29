package com.walkerware.frigdroid.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Authenticator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class EventItem(
    val id: String,
    val camera: String,
    val label: String,
    val subLabel: String,
    val score: Double,
    val startTime: Double,
    val endTime: Double?,
    val hasClip: Boolean,
    val hasSnapshot: Boolean,
)

/**
 * Frigate API client with built-in-auth login: POST /api/login returns a
 * JWT in the frigate_token cookie, replayed as a Bearer token afterwards.
 * A 401 triggers one silent re-login with the stored credentials.
 */
object FrigateClient {
    lateinit var settingsRepo: SettingsRepository
        private set

    @Volatile
    var token: String? = null
        private set

    fun init(context: Context) {
        settingsRepo = SettingsRepository(context.applicationContext)
        token = settingsRepo.token.takeIf { it.isNotEmpty() }
    }

    private val plainClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val okHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder().apply {
                    token?.let { header("Authorization", "Bearer $it") }
                }.build()
                chain.proceed(request)
            }
            .authenticator(object : Authenticator {
                override fun authenticate(route: Route?, response: Response): Request? {
                    if (responseCount(response) >= 2) return null
                    if (response.request.url.encodedPath.contains("/api/login")) return null
                    val s = settingsRepo.current()
                    if (s.username.isEmpty() || s.password.isEmpty()) return null
                    val newToken = loginBlocking(s.url, s.username, s.password) ?: return null
                    return response.request.newBuilder()
                        .header("Authorization", "Bearer $newToken")
                        .build()
                }

                private fun responseCount(response: Response): Int {
                    var count = 1
                    var prior = response.priorResponse
                    while (prior != null) {
                        count++
                        prior = prior.priorResponse
                    }
                    return count
                }
            })
            .build()
    }

    fun baseUrl(): String {
        val url = settingsRepo.current().url.trim().trimEnd('/')
        return if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
    }

    fun authHeaders(): Map<String, String> = token?.let { mapOf("Authorization" to "Bearer $it") } ?: emptyMap()

    /** Synchronous login used by the authenticator and the suspend wrapper. */
    fun loginBlocking(base: String, user: String, password: String): String? {
        val cleanBase = base.trim().trimEnd('/')
        val body = JSONObject().apply {
            put("user", user)
            put("password", password)
        }.toString()
        val request = Request.Builder()
            .url("$cleanBase/api/login")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            plainClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val fromCookie = response.headers.values("Set-Cookie").firstOrNull { it.startsWith("frigate_token=") }
                    ?.substringAfter("frigate_token=")
                    ?.substringBefore(';')
                val fromHeader = response.header("Authorization")?.removePrefix("Bearer ")
                val newToken = fromCookie ?: fromHeader ?: return null
                token = newToken
                settingsRepo.token = newToken
                newToken
            }
        } catch (e: Exception) {
            null
        }
    }

    suspend fun login(user: String, password: String, url: String = baseUrl()): Boolean =
        withContext(Dispatchers.IO) { loginBlocking(url, user, password) != null }

    suspend fun logout() {
        token = null
        settingsRepo.token = ""
        withContext(Dispatchers.IO) {
            runCatching {
                okHttp.newCall(Request.Builder().url("${baseUrl()}/api/logout").get().build()).execute().close()
            }
        }
    }

    private suspend fun getJson(path: String): JSONObject = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(baseUrl() + path).get().build()
        okHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code} for $path")
            JSONObject(response.body?.string().orEmpty())
        }
    }

    private suspend fun getJsonArray(path: String): JSONArray = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(baseUrl() + path).get().build()
        okHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code} for $path")
            JSONArray(response.body?.string().orEmpty())
        }
    }

    /** All Frigate cameras from /api/config (disabled ones included). */
    suspend fun fetchCameras(): List<String> {
        val config = getJson("/api/config")
        val cameras = config.optJSONObject("cameras") ?: return emptyList()
        val names = mutableListOf<String>()
        for (key in cameras.keys()) {
            names += key
        }
        return names.sorted()
    }

    /** All go2rtc stream names from /api/go2rtc/streams (including go2rtc-only streams). */
    suspend fun fetchGo2rtcStreams(): List<String> {
        val streams = getJson("/api/go2rtc/streams")
        val names = mutableListOf<String>()
        for (key in streams.keys()) {
            names += key
        }
        return names.sorted()
    }

    /** Per-camera enabled flags from /api/config (absent = enabled). */
    suspend fun fetchCameraEnabled(): Map<String, Boolean> {
        val config = getJson("/api/config")
        val cameras = config.optJSONObject("cameras") ?: return emptyMap()
        val result = mutableMapOf<String, Boolean>()
        for (key in cameras.keys()) {
            val cam = cameras.optJSONObject(key)
            result[key] = cam?.optBoolean("enabled", true) ?: true
        }
        return result
    }

    /** Host used for direct LAN go2rtc access: explicit LAN address if set, else the server hostname. */
    fun lanHost(): String {
        val lan = settingsRepo.lanHost
        if (lan.isNotBlank()) return lan.removePrefix("http://").removePrefix("https://").substringBefore('/').substringBefore(':')
        return Uri.parse(baseUrl()).host ?: baseUrl()
    }

    /** go2rtc HTTP API frame snapshot for a stream (LAN port 1984 on the server host). */
    fun go2rtcFrameUrl(stream: String): String = "http://${lanHost()}:1984/api/frame.jpeg?src=${Uri.encode(stream)}"

    /** LAN RTSP relay URL for a go2rtc stream (port 8554 on the server host). */
    fun rtspRelayUrl(stream: String): String = "rtsp://${lanHost()}:8554/$stream"

    /** Stream name if [url] is a go2rtc relay URL on this server's LAN host, else null. */
    fun relayStreamName(url: String): String? {
        val prefix = "rtsp://${lanHost()}:8554/"
        if (!url.startsWith(prefix)) return null
        return url.removePrefix(prefix).trim('/').substringBefore('/').takeIf { it.isNotEmpty() }
    }

    suspend fun fetchEvents(
        cameras: Set<String>,
        labels: Set<String>,
        offset: Int,
        limit: Int = 48,
        afterEpochSec: Double? = null,
    ): List<EventItem> {
        val query = mutableListOf(
            "limit=$limit",
            "offset=$offset",
            "include_thumbnails=0",
        )
        if (cameras.isNotEmpty()) query += "cameras=${Uri.encode(cameras.joinToString(","))}"
        if (labels.isNotEmpty()) query += "labels=${Uri.encode(labels.joinToString(","))}"
        if (afterEpochSec != null) query += "after=${afterEpochSec.toLong()}"
        val array = getJsonArray("/api/events?" + query.joinToString("&"))
        val events = mutableListOf<EventItem>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            events += EventItem(
                id = o.optString("id"),
                camera = o.optString("camera"),
                label = o.optString("label"),
                subLabel = if (o.isNull("sub_label")) "" else o.optString("sub_label"),
                score = if (o.has("score")) o.optDouble("score", 0.0) else 0.0,
                startTime = o.optDouble("start_time", 0.0),
                endTime = if (o.isNull("end_time")) null else o.optDouble("end_time").takeIf { it > 0 },
                hasClip = o.optBoolean("has_clip", false),
                hasSnapshot = o.optBoolean("has_snapshot", false),
            )
        }
        return events
    }

    fun latestUrl(camera: String): String = "${baseUrl()}/api/${Uri.encode(camera)}/latest.jpg"
    fun thumbnailUrl(eventId: String): String = "${baseUrl()}/api/events/${Uri.encode(eventId)}/thumbnail.jpg"
    fun snapshotUrl(eventId: String): String = "${baseUrl()}/api/events/${Uri.encode(eventId)}/snapshot.jpg"
    fun clipUrl(eventId: String): String = "${baseUrl()}/api/events/${Uri.encode(eventId)}/clip.mp4"
    fun mjpegUrl(camera: String): String = "${baseUrl()}/api/${Uri.encode(camera)}?fps=15&height=720"

    /** Continuous-recording segments for [camera] between epoch seconds. */
    suspend fun fetchRecordings(camera: String, afterEpochSec: Double, beforeEpochSec: Double): List<RecordingItem> {
        val array = getJsonArray(
            "/api/${Uri.encode(camera)}/recordings?after=${afterEpochSec.toLong()}&before=${beforeEpochSec.toLong()}",
        )
        val items = mutableListOf<RecordingItem>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val start = o.optDouble("start_time", 0.0)
            val end = o.optDouble("end_time", 0.0)
            if (start <= 0.0 || end <= start) continue
            val duration = o.optDouble("duration", end - start)
            items += RecordingItem(start, end, duration)
        }
        return items.sortedByDescending { it.startTime }
    }

    fun vodUrl(camera: String, startEpochSec: Double, endEpochSec: Double): String =
        "${baseUrl()}/vod/${Uri.encode(camera)}/start/${startEpochSec.toLong()}/end/${endEpochSec.toLong()}/index.m3u8"
}

data class RecordingItem(val startTime: Double, val endTime: Double, val duration: Double)
