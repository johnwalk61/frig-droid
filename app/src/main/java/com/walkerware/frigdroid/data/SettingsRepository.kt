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

    private val _keepScreenOn = MutableStateFlow(prefs.getBoolean(KEY_KEEP_SCREEN_ON, false))
    val keepScreenOn: StateFlow<Boolean> = _keepScreenOn

    fun setKeepScreenOn(value: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, value).apply()
        _keepScreenOn.value = value
    }

    /** Start RTSP live videos muted (on by default). */
    var defaultMuted: Boolean
        get() = prefs.getBoolean(KEY_DEFAULT_MUTED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_DEFAULT_MUTED, value).apply()
        }

    /** Hide stream/camera name labels on Live tiles. */
    var hideLiveLabels: Boolean
        get() = prefs.getBoolean(KEY_HIDE_LABELS, false)
        set(value) {
            prefs.edit().putBoolean(KEY_HIDE_LABELS, value).apply()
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

    /** Imports RTSP URLs (one per line). A preceding `# name` comment names
     *  the next feed (as written by Export); otherwise feeds are named
     *  Cam1, Cam2, ... continuing after the highest existing CamN so
     *  re-imports never reuse a name. Duplicate URLs are skipped.
     *  Returns how many were added. */
    fun importRtspLines(lines: List<String>): Int {
        val existingUrls = _customCameras.value.map { it.url }.toSet()
        val takenNames = _customCameras.value.map { it.name }.toMutableSet()
        val camNumber = Regex("^Cam(\\d+)$")
        var next = (_customCameras.value.mapNotNull { camNumber.matchEntire(it.name)?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull() ?: 0) + 1
        val added = mutableListOf<CustomCamera>()
        var pendingName: String? = null
        for (raw in lines) {
            val line = raw.trim().trimEnd('\r')
            if (line.startsWith("#")) {
                pendingName = line.removePrefix("#").trim().takeIf { it.isNotEmpty() }
                continue
            }
            if (line.isEmpty() || !line.startsWith("rtsp://")) continue
            if (line in existingUrls) {
                pendingName = null
                continue
            }
            val name = pendingName?.takeIf { it !in takenNames } ?: run {
                while ("Cam$next" in takenNames) next++
                "Cam$next".also { next++ }
            }
            pendingName = null
            takenNames.add(name)
            added += CustomCamera(name, line)
        }
        if (added.isEmpty()) return 0
        saveCustomCameras((_customCameras.value + added).sortedBy { it.name.lowercase() })
        return added.size
    }

    /** Renames a custom camera, migrating its hidden flag. False when the
     *  new name is blank, unchanged, or already taken. */
    fun renameCustomCamera(oldName: String, newName: String): Boolean {
        val clean = newName.trim()
        if (clean.isEmpty() || clean == oldName) return false
        val current = _customCameras.value
        if (current.any { it.name == clean }) return false
        val updated = current.map { if (it.name == oldName) it.copy(name = clean) else it }
            .sortedBy { it.name.lowercase() }
        saveCustomCameras(updated)
        val hidden = _hiddenLiveSources.value
        if (oldName in hidden) {
            val newHidden = (hidden - oldName) + clean
            prefs.edit().putStringSet(KEY_HIDDEN_LIVE, newHidden).apply()
            _hiddenLiveSources.value = newHidden
        }
        return true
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

    private val _sourceOrder = MutableStateFlow(loadSourceOrder())
    val sourceOrder: StateFlow<List<String>> = _sourceOrder

    /** Live-grid ordering: saved names first (in saved order), rest appended. */
    fun orderedNames(names: List<String>, order: List<String> = _sourceOrder.value): List<String> {
        if (order.isEmpty()) return names
        return names.sortedBy { order.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    }

    fun moveSource(name: String, up: Boolean, current: List<String>) {
        val base = (_sourceOrder.value.ifEmpty { current }).toMutableList()
        if (name !in base) base.add(name)
        val idx = base.indexOf(name)
        val swapWith = if (up) idx - 1 else idx + 1
        if (swapWith !in base.indices) return
        val tmp = base[idx]
        base[idx] = base[swapWith]
        base[swapWith] = tmp
        saveSourceOrder(base)
    }

    private fun loadSourceOrder(): List<String> {
        val raw = prefs.getString(KEY_SOURCE_ORDER, "").orEmpty()
        if (raw.isEmpty()) return emptyList()
        return runCatching {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { i -> array.optString(i).takeIf { it.isNotEmpty() } }
        }.getOrDefault(emptyList())
    }

    private fun saveSourceOrder(order: List<String>) {
        val array = org.json.JSONArray()
        order.forEach { array.put(it) }
        prefs.edit().putString(KEY_SOURCE_ORDER, array.toString()).apply()
        _sourceOrder.value = order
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
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_DEFAULT_MUTED = "default_muted"
        private const val KEY_HIDE_LABELS = "hide_live_labels"
        private const val KEY_SOURCE_ORDER = "source_order"
    }
}
