package com.walkerware.frigdroid.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class ServerSettings(val url: String, val username: String, val password: String)

/** A user-added RTSP camera, played directly (not via Frigate). Stored locally only. */
data class CustomCamera(val name: String, val url: String)

class SettingsRepository(context: Context) {
    // Local-only storage for the server URL and login credentials/token.
    private val prefs = context.applicationContext.getSharedPreferences("frigdroid_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<ServerSettings> = _settings

    fun current(): ServerSettings = _settings.value

    fun save(url: String, username: String, password: String) {
        val cleanUrl = url.trim().trimEnd('/')
        prefs.edit()
            .putString(KEY_URL, cleanUrl)
            .putString(KEY_USERNAME, username.trim())
            .putString(KEY_PASSWORD, password)
            .apply()
        _settings.value = ServerSettings(cleanUrl, username.trim(), password)
    }

    var token: String
        get() = prefs.getString(KEY_TOKEN, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_TOKEN, value).apply()
        }

    /** Optional LAN IP/hostname of the Frigate server, used for go2rtc
     *  frame snapshots (port 1984) and the RTSP relay (port 8554) when on
     *  the home network, where the public hostname doesn't resolve locally. */
    var lanHost: String
        get() = prefs.getString(KEY_LAN_HOST, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_LAN_HOST, value.trim()).apply()
        }

    /** Live-grid column count (1 or 2), local only. */
    var liveColumns: Int
        get() = prefs.getInt(KEY_LIVE_COLUMNS, 2).coerceIn(1, 2)
        set(value) {
            prefs.edit().putInt(KEY_LIVE_COLUMNS, value.coerceIn(1, 2)).apply()
        }

    private val _customCameras = MutableStateFlow(loadCustomCameras())
    val customCameras: StateFlow<List<CustomCamera>> = _customCameras

    fun addCustomCamera(name: String, url: String): List<CustomCamera> {
        val cleanName = name.trim()
        val cleanUrl = url.trim()
        if (cleanName.isEmpty() || !cleanUrl.startsWith("rtsp://")) return _customCameras.value
        val updated = (_customCameras.value.filterNot { it.name == cleanName } + CustomCamera(cleanName, cleanUrl))
            .sortedBy { it.name.lowercase() }
        saveCustomCameras(updated)
        return updated
    }

    fun removeCustomCamera(name: String): List<CustomCamera> {
        val updated = _customCameras.value.filterNot { it.name == name }
        saveCustomCameras(updated)
        return updated
    }

    private val _hiddenLiveSources = MutableStateFlow(loadHiddenLiveSources())
    val hiddenLiveSources: StateFlow<Set<String>> = _hiddenLiveSources

    /** Live-grid visibility per stream/camera name (local only; Frigate's own enabled flags are ignored). */
    fun setLiveSourceHidden(name: String, hidden: Boolean) {
        val updated = if (hidden) _hiddenLiveSources.value + name else _hiddenLiveSources.value - name
        prefs.edit().putStringSet(KEY_HIDDEN_LIVE, updated).apply()
        _hiddenLiveSources.value = updated
    }

    private fun loadHiddenLiveSources(): Set<String> =
        prefs.getStringSet(KEY_HIDDEN_LIVE, emptySet())?.toSet() ?: emptySet()

    private fun loadCustomCameras(): List<CustomCamera> {
        val raw = prefs.getString(KEY_CUSTOM_CAMERAS, "").orEmpty()
        if (raw.isEmpty()) return emptyList()
        return runCatching {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name")
                val url = o.optString("url")
                if (name.isEmpty() || url.isEmpty()) null else CustomCamera(name, url)
            }
        }.getOrDefault(emptyList())
    }

    private fun saveCustomCameras(cameras: List<CustomCamera>) {
        val array = org.json.JSONArray()
        cameras.forEach { array.put(org.json.JSONObject().put("name", it.name).put("url", it.url)) }
        prefs.edit().putString(KEY_CUSTOM_CAMERAS, array.toString()).apply()
        _customCameras.value = cameras
    }

    private fun load(): ServerSettings = ServerSettings(
        url = prefs.getString(KEY_URL, DEFAULT_URL).orEmpty().ifBlank { DEFAULT_URL },
        username = prefs.getString(KEY_USERNAME, "").orEmpty(),
        password = prefs.getString(KEY_PASSWORD, "").orEmpty(),
    )

    companion object {
        const val DEFAULT_URL = "https://frigate.johnwalker.ca"
        private const val KEY_URL = "server_url"
        private const val KEY_USERNAME = "username"
        private const val KEY_PASSWORD = "password"
        private const val KEY_TOKEN = "token"
        private const val KEY_CUSTOM_CAMERAS = "custom_cameras"
        private const val KEY_HIDDEN_LIVE = "hidden_live_sources"
        private const val KEY_LAN_HOST = "lan_host"
        private const val KEY_LIVE_COLUMNS = "live_columns"
    }
}
