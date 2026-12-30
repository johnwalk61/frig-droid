package com.walkerware.frigdroid.ui


import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.walkerware.frigdroid.R
import com.walkerware.frigdroid.data.CustomCamera
import com.walkerware.frigdroid.data.FrigateClient
import com.walkerware.frigdroid.data.FrigateRepository
import com.walkerware.frigdroid.data.LiveSource
import kotlinx.coroutines.delay

private sealed interface QuadItem {
    data class Stream(val name: String) : QuadItem
    data class Custom(val camera: CustomCamera) : QuadItem
}

/** Four-up live view (first four visible feeds, in your saved order).
 *  Tiles show refreshing frames; tap one to open it fullscreen. */
@Composable
fun QuadViewScreen(onBack: () -> Unit, onOpenCamera: (LiveSource) -> Unit) {
    BackHandler { onBack() }
    val cameras by FrigateRepository.cameras.collectAsState()
    val streams by FrigateRepository.streams.collectAsState()
    val customCameras by FrigateClient.settingsRepo.customCameras.collectAsState()
    val hiddenLive by FrigateClient.settingsRepo.hiddenLiveSources.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        FrigateRepository.refreshCameras()
        while (true) {
            delay(10000)
            tick++
        }
    }

    val cameraFor: (String) -> String? = { stream ->
        cameras.firstOrNull { stream == it || stream.startsWith("$it" + "_") }
    }
    val ordered = FrigateClient.settingsRepo.orderedNames(streams.ifEmpty { cameras }.filterNot { it in hiddenLive })
    val items: List<QuadItem> = (ordered.map { QuadItem.Stream(it) } + customCameras.filterNot { it.name in hiddenLive }.map { QuadItem.Custom(it) }).take(4)

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        TopAppBar(
            title = { Text(stringResource(R.string.action_quad_view)) },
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
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.live_not_connected), color = Color.White, style = MaterialTheme.typography.bodyLarge)
            }
            return@Column
        }
        items.chunked(2).forEach { rowItems ->
            Row(Modifier.weight(1f).fillMaxWidth().padding(4.dp)) {
                rowItems.forEach { item ->
                    Box(Modifier.weight(1f).fillMaxSize().padding(4.dp)) {
                        when (item) {
                            is QuadItem.Stream -> {
                                val camera = cameraFor(item.name)
                                val camEnabled = camera?.let { FrigateRepository.cameraEnabled.value[it] } ?: true
                                QuadTile(
                                    name = item.name,
                                    camera = camera,
                                    camEnabled = camEnabled,
                                    tick = tick,
                                    onClick = {
                                        if (camera != null && camEnabled) {
                                            onOpenCamera(LiveSource.Frigate(camera))
                                        } else {
                                            onOpenCamera(
                                                LiveSource.Rtsp(
                                                    CustomCamera(item.name, FrigateClient.rtspRelayUrl(item.name)),
                                                ),
                                            )
                                        }
                                    },
                                )
                            }
                            is QuadItem.Custom -> {
                                Card(
                                    onClick = { onOpenCamera(LiveSource.Rtsp(item.camera)) },
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    RtspThumbContent(
                                        url = item.camera.url,
                                        name = item.camera.name,
                                        showLabel = !FrigateClient.settingsRepo.hideLiveLabels,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                }
                if (rowItems.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun QuadTile(name: String, camera: String?, camEnabled: Boolean, tick: Int, onClick: () -> Unit) {
    var useFrame by remember(name) { mutableStateOf(camera == null || !camEnabled) }
    var frameFailed by remember(name) { mutableStateOf(false) }
    Card(onClick = onClick, modifier = Modifier.fillMaxSize()) {
        Box {
            if (!frameFailed) {
                val baseUrl = if (useFrame) FrigateClient.go2rtcFrameUrl(name) else FrigateClient.latestUrl(camera!!)
                val thumbUrl = baseUrl + (if ('?' in baseUrl) "&" else "?") + "t=" + tick
                val request = ImageRequest.Builder(LocalContext.current)
                    .data(thumbUrl)
                    .crossfade(false)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .build()
                var loading by remember(name, tick) { mutableStateOf(true) }
                AsyncImage(
                    model = request,
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    onLoading = { loading = true },
                    onSuccess = { loading = false },
                    onError = {
                        loading = false
                        if (useFrame) frameFailed = true else useFrame = true
                    },
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
                )
                if (loading) {
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                            .padding(10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.material3.CircularProgressIndicator(
                            Modifier.size(28.dp),
                            color = Color.White,
                        )
                    }
                }
            } else {
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("▶", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.secondary)
                }
            }
            if (!FrigateClient.settingsRepo.hideLiveLabels) {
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
        }
    }
}
