package com.walkerware.frigdroid.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.PlayerView
import com.walkerware.frigdroid.R
import com.walkerware.frigdroid.data.FrigateClient
import com.walkerware.frigdroid.data.RecordingItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val REC_TIME = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
private val REC_TIME_SHORT = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

/** Last-24-hours continuous recordings for one Frigate camera, newest
 *  first. Tapping a segment plays it via Frigate's VOD HLS endpoint. */
@Composable
fun RecordingsScreen(camera: String, onBack: () -> Unit) {
    BackHandler { onBack() }
    var items by remember(camera) { mutableStateOf<List<RecordingItem>>(emptyList()) }
    var loading by remember(camera) { mutableStateOf(true) }
    var error by remember(camera) { mutableStateOf<String?>(null) }
    var playUrl by remember(camera) { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(playUrl) {
        if (playUrl != null) listState.animateScrollToItem(0)
    }

    LaunchedEffect(camera) {
        loading = true
        try {
            val now = System.currentTimeMillis() / 1000.0
            items = FrigateClient.fetchRecordings(camera, now - 24 * 3600, now)
            error = null
        } catch (e: Exception) {
            error = e.message
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        TopAppBar(
            title = { Text(stringResource(R.string.recordings_title, camera)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Text("‹", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Black,
                titleContentColor = Color.White,
                navigationIconContentColor = Color.White,
            ),
        )
        playUrl?.let { url ->
            RecordingPlayer(url)
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            error != null && items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(error!!, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = onBack) { Text(stringResource(R.string.action_back)) }
                }
            }
            items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.recordings_empty), color = Color.White, style = MaterialTheme.typography.bodyLarge)
            }
            else -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(items, key = { it.startTime }) { item ->
                    Card(onClick = { playUrl = FrigateClient.vodUrl(camera, item.startTime, item.endTime) }) {
                        Text(
                            "${REC_TIME.format(Date((item.startTime * 1000).toLong()))} – " +
                                "${REC_TIME_SHORT.format(Date((item.endTime * 1000).toLong()))} · ${item.duration.toInt()}s",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingPlayer(url: String) {
    val context = LocalContext.current
    var buffering by remember(url) { mutableStateOf(true) }
    val player = remember(url) {
        val dataSource = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(FrigateClient.authHeaders())
            .setAllowCrossProtocolRedirects(true)
        val source = HlsMediaSource.Factory(dataSource).createMediaSource(MediaItem.fromUri(url))
        ExoPlayer.Builder(context).build().apply {
            setMediaSource(source)
            prepare()
            playWhenReady = true
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    buffering = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
                }
            })
        }
    }
    DisposableEffect(url) {
        onDispose { player.release() }
    }
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
        AndroidView(
            factory = { ctx: Context ->
                PlayerView(ctx).apply {
                    setPlayer(player)
                    useController = true
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (buffering) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}
