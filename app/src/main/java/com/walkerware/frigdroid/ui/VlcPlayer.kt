package com.walkerware.frigdroid.ui

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.view.View
import android.view.ViewGroup
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer

internal fun findTextureView(view: View): android.view.TextureView? {
    if (view is android.view.TextureView) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            findTextureView(view.getChildAt(i))?.let { return it }
        }
    }
    return null
}

/** libVLC-based RTSP playback for custom/public feeds whose servers reject
 *  Media3's RTSP SETUP (400) or hang on UDP. Relay streams keep ExoPlayer. */
@Composable
fun VlcRtspPlayer(url: String, modifier: Modifier = Modifier, muted: Boolean = false, onTextureView: (android.view.TextureView?) -> Unit = {}, onPlaying: () -> Unit = {}, mediaOptions: List<String> = emptyList(), onVideoLayout: (View?) -> Unit = {}) {
    val context = LocalContext.current
    var error by remember(url) { mutableStateOf<String?>(null) }
    val libVlc = remember(url) { LibVLC(context, ArrayList<String>()) }
    val mediaPlayer = remember(url) { MediaPlayer(libVlc) }

    DisposableEffect(url) {
        val media = Media(libVlc, Uri.parse(url))
        media.setHWDecoderEnabled(true, true)
        media.addOption(":network-caching=1500")
        media.addOption(":rtsp-tcp")
        mediaOptions.forEach { media.addOption(it) }
        mediaPlayer.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.EncounteredError -> error = "Stream error"
                MediaPlayer.Event.Playing -> {
                    error = null
                    onPlaying()
                }
            }
        }
        mediaPlayer.setMedia(media)
        mediaPlayer.play()
        onDispose {
            mediaPlayer.stop()
            mediaPlayer.release()
            media.release()
            libVlc.release()
        }
    }
    LaunchedEffect(muted) {
        mediaPlayer.volume = if (muted) 0 else 100
    }

    var attachedPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    Box(modifier.background(Color.Black)) {
        AndroidView(
            factory = { ctx: Context -> org.videolan.libvlc.util.VLCVideoLayout(ctx) },
            update = { layout ->
                if (attachedPlayer !== mediaPlayer) {
                    mediaPlayer.attachViews(layout, null, false, false)
                    attachedPlayer = mediaPlayer
                }
                onTextureView(findTextureView(layout))
                onVideoLayout(layout)
            },
            modifier = Modifier.fillMaxSize(),
        )
        error?.let {
            Text(
                it,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(14.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}
