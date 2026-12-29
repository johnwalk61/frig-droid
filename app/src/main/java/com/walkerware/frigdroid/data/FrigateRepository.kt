package com.walkerware.frigdroid.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object FrigateRepository {
    val cameras = MutableStateFlow<List<String>>(emptyList())
    val streams = MutableStateFlow<List<String>>(emptyList())
    val cameraEnabled = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val loggedIn = MutableStateFlow(false)
    val lastError = MutableStateFlow<String?>(null)

    suspend fun refreshCameras(): Boolean {
        return try {
            cameras.value = FrigateClient.fetchCameras()
            cameraEnabled.value = runCatching { FrigateClient.fetchCameraEnabled() }.getOrDefault(emptyMap())
            streams.value = runCatching { FrigateClient.fetchGo2rtcStreams() }.getOrDefault(emptyList())
            lastError.value = null
            true
        } catch (e: Exception) {
            lastError.value = e.message
            false
        }
    }

    suspend fun login(): Boolean {
        val s = FrigateClient.settingsRepo.current()
        val ok = FrigateClient.login(s.username, s.password, s.url)
        loggedIn.value = ok
        if (ok) refreshCameras()
        return ok
    }

    suspend fun logout() {
        FrigateClient.logout()
        loggedIn.value = false
        cameras.value = emptyList()
        streams.value = emptyList()
        cameraEnabled.value = emptyMap()
    }
}
