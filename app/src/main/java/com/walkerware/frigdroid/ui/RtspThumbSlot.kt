package com.walkerware.frigdroid.ui

import android.net.Uri
import androidx.compose.animation.togetherWith
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.walkerware.frigdroid.R
import coil.request.ImageRequest
import com.walkerware.frigdroid.data.captureViewBitmap
import com.walkerware.frigdroid.data.existingThumbUri
import com.walkerware.frigdroid.data.grabbedThisLaunch
import com.walkerware.frigdroid.data.isThumbFresh
import com.walkerware.frigdroid.data.saveThumb
import kotlinx.coroutines.delay

/** Tile content for a custom RTSP feed: a frame grabbed in the background
 *  from a hidden muted VLC player (PixelCopy of its layout, cached on
 *  disk per launch), falling back to the ▶ placeholder when the feed
 *  won’t play. Opening the camera fullscreen refreshes the frame. */
@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun RtspThumbContent(url: String, name: String, showLabel: Boolean, modifier: Modifier = Modifier, refreshKey: Int = 0) {
    val context = LocalContext.current
    var thumbUri by remember(url) { mutableStateOf<Uri?>(existingThumbUri(context, url)) }
    var needsGrab by remember(url, refreshKey) {
        mutableStateOf(refreshKey > 0 || (!isThumbFresh(context, url) && url !in grabbedThisLaunch))
    }
    var playing by remember(url) { mutableStateOf(false) }
    var videoView by remember(url, refreshKey) { mutableStateOf<View?>(null) }
    // Grab time shown in the pill. Set explicitly only AFTER a capture is
    // saved (or re-read from disk when a grab finishes), never derived
    // from a remember that can be computed before the capture lands.
    var grabMs by remember(url) {
        mutableStateOf<Long?>(
            com.walkerware.frigdroid.data.thumbCacheFile(context, url)
                .takeIf { it.exists() }?.lastModified()
        )
    }

    LaunchedEffect(needsGrab) {
        if (!needsGrab) {
            val f = com.walkerware.frigdroid.data.thumbCacheFile(context, url)
            if (f.exists()) grabMs = f.lastModified()
        }
    }

    LaunchedEffect(url, playing) {
        if (playing) {
            // First frame can lag the Playing event (network caching +
            // connect), so retry a few times before giving up this visit.
            var bmp: android.graphics.Bitmap? = null
            var attempt = 0
            while (bmp == null && attempt < 6) {
                delay(1500)
                bmp = videoView?.let { captureViewBitmap(it, 480, 270) }
                attempt++
            }
            if (bmp != null) {
                // Cache-busting query so Coil reloads the refreshed file.
                val saved = saveThumb(context, url, bmp)
                thumbUri = saved?.let {
                    Uri.parse(it.toString() + "?v=" + System.currentTimeMillis())
                }
                if (saved != null) {
                    // Pill time updates only now that the capture is saved.
                    grabMs = com.walkerware.frigdroid.data.thumbCacheFile(context, url)
                        .lastModified().takeIf { it > 0 } ?: System.currentTimeMillis()
                }
                grabbedThisLaunch.add(url)
            }
            needsGrab = false
            playing = false
        }
    }

    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        val thumb = thumbUri
        if (thumb != null) {
            // New capture: the old frame slides up out of the tile while
            // the new one scrolls in from the bottom. First appearance
            // (initial cache) doesn't animate — only thumb changes do.
            androidx.compose.animation.AnimatedContent(
                targetState = thumb,
                modifier = Modifier.fillMaxSize().clipToBounds(),
                label = "rtspThumbSlide",
                transitionSpec = {
                    androidx.compose.animation.slideInVertically(
                        animationSpec = androidx.compose.animation.core.tween(600)
                    ) { it } togetherWith androidx.compose.animation.slideOutVertically(
                        animationSpec = androidx.compose.animation.core.tween(600)
                    ) { -it }
                },
            ) { uri ->
                AsyncImage(
                    model = remember(uri) {
                        ImageRequest.Builder(context)
                            .data(uri)
                            .crossfade(false)
                            .build()
                    },
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
            Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (needsGrab) {
                    androidx.compose.material3.CircularProgressIndicator(
                        Modifier.size(28.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text("▶", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.secondary)
                }
                Text(name, style = MaterialTheme.typography.labelLarge)
                Text(
                    stringResource(R.string.rtsp_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (needsGrab) {
            Box(Modifier.fillMaxSize()) {
                VlcRtspPlayer(
                    url = url,
                    muted = true,
                    onPlaying = { playing = true },
                    onVideoLayout = { videoView = it },
                )
            }
        }
        if (showLabel) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(name, style = MaterialTheme.typography.labelLarge, color = Color.White)
            }
        }
        if (thumb != null) {
            val stampText = grabMs?.let { ms ->
                val cal = java.util.Calendar.getInstance().apply { timeInMillis = ms }
                val now = java.util.Calendar.getInstance()
                val pattern = if (
                    cal.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) &&
                    cal.get(java.util.Calendar.DAY_OF_YEAR) == now.get(java.util.Calendar.DAY_OF_YEAR)
                ) "HH:mm" else "MMM d HH:mm"
                java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()).format(cal.time)
            }
            if (stampText != null || needsGrab) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    if (needsGrab) {
                        androidx.compose.foundation.layout.Row(
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.CircularProgressIndicator(
                                Modifier.size(12.dp),
                                color = Color.White,
                                strokeWidth = 2.dp,
                            )
                            Text(
                                " Refreshing…",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                            )
                        }
                    } else if (stampText != null) {
                        Text(stampText, style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                }
            }
        }
    }
}
