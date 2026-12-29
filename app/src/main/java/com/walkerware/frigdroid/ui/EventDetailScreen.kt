package com.walkerware.frigdroid.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.walkerware.frigdroid.R
import com.walkerware.frigdroid.data.EventItem
import com.walkerware.frigdroid.data.FrigateClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val FULL_FORMAT = SimpleDateFormat("EEE, MMM d, yyyy HH:mm:ss", Locale.getDefault())

@Composable
fun EventDetailScreen(
    event: EventItem,
    onBack: () -> Unit,
    onPrev: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .pointerInput(event.id, onPrev, onNext) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onHorizontalDrag = { _, amount -> total += amount },
                    onDragEnd = {
                        when {
                            total < -140f -> onNext?.invoke()
                            total > 140f -> onPrev?.invoke()
                        }
                    },
                )
            }
    ) {
        Row(Modifier.fillMaxWidth().padding(8.dp)) {
            TextButton(onClick = onBack) {
                Text("‹ " + stringResource(R.string.action_back))
            }
            Text(
                "${event.camera} · ${event.label}",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 10.dp),
            )
            Spacer(Modifier.weight(1f))
            if (onPrev != null) {
                TextButton(onClick = onPrev) {
                    Text("‹ " + stringResource(R.string.event_prev))
                }
            }
            if (onNext != null) {
                TextButton(onClick = onNext) {
                    Text(stringResource(R.string.event_next) + " ›")
                }
            }
        }
        val snapshotRequest = ImageRequest.Builder(context)
            .data(FrigateClient.snapshotUrl(event.id))
            .crossfade(true)
            .build()
        AsyncImage(
            model = snapshotRequest,
            contentDescription = event.label,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        )
        Column(Modifier.padding(16.dp)) {
            MetaRow(stringResource(R.string.event_camera), event.camera)
            MetaRow(stringResource(R.string.event_object), if (event.subLabel.isNotEmpty()) "${event.label} (${event.subLabel})" else event.label)
            if (event.score > 0.0) {
                MetaRow(stringResource(R.string.event_score), "${(event.score * 100).toInt()}%")
            }
            MetaRow(stringResource(R.string.event_started), FULL_FORMAT.format(Date((event.startTime * 1000).toLong())))
            event.endTime?.let { end ->
                val secs = (end - event.startTime).toInt()
                MetaRow(stringResource(R.string.event_duration), "${secs}s")
            }
        }
        if (event.hasClip) {
            ClipPlayer(event)
        }
    }
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Text("$label:  ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun ClipPlayer(event: EventItem) {
    val context = LocalContext.current
    val player = remember(event.id) {
        val dataSource = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(FrigateClient.authHeaders())
            .setAllowCrossProtocolRedirects(true)
        val source = ProgressiveMediaSource.Factory(dataSource)
            .createMediaSource(MediaItem.fromUri(FrigateClient.clipUrl(event.id)))
        ExoPlayer.Builder(context).build().apply {
            setMediaSource(source)
            prepare()
            playWhenReady = true
        }
    }
    var muted by remember(event.id) { mutableStateOf(false) }
    LaunchedEffect(muted) {
        player.volume = if (muted) 0f else 1f
    }
    DisposableEffect(event.id) {
        onDispose { player.release() }
    }
    Column {
        AndroidView(
            factory = { ctx: Context ->
                PlayerView(ctx).apply {
                    setPlayer(player)
                    useController = true
                }
            },
            update = { it.setPlayer(player) },
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).padding(horizontal = 12.dp, vertical = 8.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            TextButton(onClick = { muted = !muted }) {
                Text(stringResource(if (muted) R.string.action_unmute else R.string.action_mute))
            }
        }
    }
}
