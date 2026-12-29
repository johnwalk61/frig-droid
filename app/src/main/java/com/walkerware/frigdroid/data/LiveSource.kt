package com.walkerware.frigdroid.data

/** A live-view source: a Frigate camera (MJPEG feed) or a user-added RTSP camera. */
sealed interface LiveSource {
    val displayName: String

    data class Frigate(val camera: String) : LiveSource {
        override val displayName: String get() = camera
    }

    data class Rtsp(val custom: CustomCamera) : LiveSource {
        override val displayName: String get() = custom.name
    }
}
