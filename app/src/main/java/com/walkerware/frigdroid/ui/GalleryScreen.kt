package com.walkerware.frigdroid.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.walkerware.frigdroid.R
import com.walkerware.frigdroid.data.GalleryItem
import com.walkerware.frigdroid.data.MediaGallery
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

private val GALLERY_TIME = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

/** Recordings (Movies/FrigDroid) and snapshots (Pictures/FrigDroid):
 *  browse, tap to play/view, delete per item. */
@Composable
fun GalleryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<GalleryItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<GalleryItem?>(null) }
    val scope = rememberCoroutineScope()

    fun shareItem(item: GalleryItem) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = if (item.isVideo) "video/mp4" else "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }

    fun deleteItem(item: GalleryItem) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) { MediaGallery.delete(context, item) }
            if (ok) {
                items = items.filterNot { it.uri == item.uri }
                if (selected?.uri == item.uri) selected = null
                Toast.makeText(context, "Deleted", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Delete failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        items = withContext(Dispatchers.IO) { MediaGallery.load(context) }
        loading = false
    }

    BackHandler(enabled = selected != null) { selected = null }
    BackHandler(enabled = selected == null) { onBack() }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        TopAppBar(
            title = { Text(selected?.name ?: stringResource(R.string.action_gallery)) },
            navigationIcon = {
                IconButton(onClick = { if (selected != null) selected = null else onBack() }) {
                    Text("‹", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Black,
                titleContentColor = Color.White,
                navigationIconContentColor = Color.White,
            ),
        )

        val sel = selected
        if (sel != null) {
            if (sel.isVideo) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    GalleryVideoPlayer(sel)
                }
            } else {
                AsyncImage(
                    model = sel.uri,
                    contentDescription = sel.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = { shareItem(sel) }) {
                    Text(stringResource(R.string.action_share), color = Color.White)
                }
                TextButton(onClick = { deleteItem(sel) }) {
                    Text(stringResource(R.string.gallery_delete), color = MaterialTheme.colorScheme.error)
                }
            }
            return@Column
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.gallery_empty), color = Color.White, style = MaterialTheme.typography.bodyLarge)
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(items, key = { it.uri.toString() }) { item ->
                    Card(onClick = { selected = item }) {
                        Column {
                            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(MaterialTheme.colorScheme.surfaceVariant)) {
                                AsyncImage(
                                    model = item.uri,
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (item.isVideo) {
                                    Text(
                                        "▶",
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleLarge,
                                        modifier = Modifier.align(Alignment.Center),
                                    )
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        item.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val dur = if (item.isVideo && item.durationMs > 0) {
                                        val s = item.durationMs / 1000
                                        " · ${s / 60}:${(s % 60).toString().padStart(2, '0')}"
                                    } else {
                                        ""
                                    }
                                    Text(
                                        GALLERY_TIME.format(Date(item.dateAddedSec * 1000)) + dur,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { shareItem(item) }) {
                                    Text(stringResource(R.string.action_share))
                                }
                                TextButton(onClick = { deleteItem(item) }) {
                                    Text(stringResource(R.string.gallery_delete), color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryVideoPlayer(item: GalleryItem) {
    val context = LocalContext.current
    val player = remember(item.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(item.uri))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(item.uri) {
        onDispose { player.release() }
    }
    AndroidView(
        factory = { ctx: Context ->
            PlayerView(ctx).apply {
                setPlayer(player)
                useController = true
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}
