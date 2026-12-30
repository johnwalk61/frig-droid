package com.walkerware.frigdroid.ui

import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class, androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun LiveScreen(onOpenCamera: (com.walkerware.frigdroid.data.LiveSource) -> Unit, onOpenSettings: () -> Unit, modifier: Modifier = Modifier, onOpenQuad: () -> Unit = {}) {
    val cameras by FrigateRepository.cameras.collectAsState()
    val streams by FrigateRepository.streams.collectAsState()
    val customCameras by com.walkerware.frigdroid.data.FrigateClient.settingsRepo.customCameras.collectAsState()
    // Live entries are go2rtc streams (all of them, enabled or not); streams
    // belonging to a Frigate camera show its latest frame, go2rtc-only
    // streams show an RTSP relay card. Fall back to camera names.
    val hiddenLive by FrigateClient.settingsRepo.hiddenLiveSources.collectAsState()
    val entryNames = FrigateClient.settingsRepo.orderedNames(streams.ifEmpty { cameras }.filterNot { it in hiddenLive })
    val cameraFor: (String) -> String? = { stream ->
        cameras.firstOrNull { stream == it || stream.startsWith("$it" + "_") }
    }
    val loggedIn by FrigateRepository.loggedIn.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var menuTarget by remember { mutableStateOf<CameraMenuTarget?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        FrigateRepository.refreshCameras()
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10000)
            tick++
        }
    }

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.tab_live),
                style = MaterialTheme.typography.headlineMedium,
            )
            Spacer(Modifier.weight(1f))
            androidx.compose.material3.TextButton(onClick = onOpenQuad) {
                Text(stringResource(R.string.action_quad_view))
            }
        }
        if (entryNames.isEmpty() && customCameras.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = if (loggedIn) stringResource(R.string.live_no_cameras) else stringResource(R.string.live_not_connected),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Button(onClick = onOpenSettings) { Text(stringResource(R.string.action_open_settings)) }
                }
            }
        } else {
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = {
                    scope.launch {
                        refreshing = true
                        tick++
                        refreshKey++
                        FrigateRepository.refreshCameras()
                        refreshing = false
                    }
                },
                modifier = Modifier.fillMaxSize(),
            ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(FrigateClient.settingsRepo.liveColumns.coerceIn(1, 2)),
                contentPadding = PaddingValues(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(entryNames, key = { it }) { stream ->
                    val camera = cameraFor(stream)
                    val camEnabled = camera?.let { FrigateRepository.cameraEnabled.value[it] } ?: true
                    var useFrame by remember(stream) { mutableStateOf(camera == null || !camEnabled) }
                    var frameFailed by remember(stream) { mutableStateOf(false) }
                    Card(
                        modifier = Modifier.combinedClickable(
                            onClick = {
                                if (camera != null && camEnabled) {
                                    onOpenCamera(com.walkerware.frigdroid.data.LiveSource.Frigate(camera))
                                } else {
                                    onOpenCamera(
                                        com.walkerware.frigdroid.data.LiveSource.Rtsp(
                                            CustomCamera(stream, FrigateClient.rtspRelayUrl(stream))
                                        )
                                    )
                                }
                            },
                            onLongClick = { menuTarget = CameraMenuTarget.Stream(stream) },
                        ),
                    ) {
                        Box {
                            if (!frameFailed) {
                                val baseUrl = if (useFrame) {
                                    FrigateClient.go2rtcFrameUrl(stream)
                                } else {
                                    FrigateClient.latestUrl(camera!!)
                                }
                                val thumbUrl = baseUrl + (if ('?' in baseUrl) "&" else "?") + "t=" + tick
                                var loading by remember(stream, tick) { mutableStateOf(true) }
                                // Every refresh (auto tick or manual pull)
                                // slides the new frame in from the bottom
                                // once it has loaded; first frame just sets.
                                var displayUrl by remember(stream) { mutableStateOf<String?>(null) }
                                var slideUrl by remember(stream) { mutableStateOf<String?>(null) }
                                val slideProgress = remember(stream) { androidx.compose.animation.core.Animatable(1f) }
                                val ctx = LocalContext.current
                                BoxWithConstraints(
                                    Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))
                                ) {
                                    val tileH = maxHeight
                                    val settled = displayUrl
                                    if (settled != null) {
                                        val settledReq = remember(settled) {
                                            ImageRequest.Builder(ctx)
                                                .data(settled)
                                                .crossfade(false)
                                                .diskCachePolicy(CachePolicy.DISABLED)
                                                .memoryCachePolicy(CachePolicy.ENABLED)
                                                .build()
                                        }
                                        AsyncImage(
                                            model = settledReq,
                                            contentDescription = stream,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    val incomingReq = remember(thumbUrl) {
                                        ImageRequest.Builder(ctx)
                                            .data(thumbUrl)
                                            .crossfade(false)
                                            .diskCachePolicy(CachePolicy.DISABLED)
                                            .memoryCachePolicy(CachePolicy.ENABLED)
                                            .build()
                                    }
                                    AsyncImage(
                                        model = incomingReq,
                                        contentDescription = stream,
                                        contentScale = ContentScale.Crop,
                                        onLoading = { loading = true },
                                        onSuccess = {
                                            loading = false
                                            if (displayUrl != thumbUrl) {
                                                if (displayUrl != null) {
                                                    scope.launch {
                                                        slideProgress.snapTo(0f)
                                                        slideUrl = thumbUrl
                                                        slideProgress.animateTo(
                                                            1f,
                                                            androidx.compose.animation.core.tween(600)
                                                        )
                                                        displayUrl = thumbUrl
                                                        slideUrl = null
                                                    }
                                                } else {
                                                    displayUrl = thumbUrl
                                                }
                                            }
                                        },
                                        onError = {
                                            loading = false
                                            if (useFrame) frameFailed = true else useFrame = true
                                        },
                                        modifier = Modifier.fillMaxSize().then(
                                            if (slideUrl == thumbUrl) {
                                                Modifier.offset(y = tileH * (1f - slideProgress.value))
                                            } else {
                                                Modifier.alpha(0f)
                                            }
                                        ),
                                    )
                                }
                                if (loading) {
                                    Box(
                                        Modifier
                                            .align(Alignment.Center)
                                            .clip(androidx.compose.foundation.shape.CircleShape)
                                            .background(Color.Black.copy(alpha = 0.45f))
                                            .padding(10.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator(
                                            Modifier.size(28.dp),
                                            color = Color.White,
                                        )
                                    }
                                }
                            } else {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("▶", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.secondary)
                                        Text(
                                            stringResource(R.string.rtsp_badge),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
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
                                    Text(stream, style = MaterialTheme.typography.labelLarge, color = Color.White)
                                }
                            }
                        }
                    }
                }
                items(customCameras.filterNot { it.name in hiddenLive }, key = { "rtsp:" + it.name }) { cam ->
                    Card(
                        modifier = Modifier.combinedClickable(
                            onClick = { onOpenCamera(com.walkerware.frigdroid.data.LiveSource.Rtsp(cam)) },
                            onLongClick = { menuTarget = CameraMenuTarget.Custom(cam) },
                        ),
                    ) {
                        RtspThumbContent(
                            url = cam.url,
                            name = cam.name,
                            showLabel = !FrigateClient.settingsRepo.hideLiveLabels,
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                            refreshKey = refreshKey,
                        )
                    }
                }
            }
            }
        }
    }

    menuTarget?.let { target ->
        val targetName = when (target) {
            is CameraMenuTarget.Stream -> target.name
            is CameraMenuTarget.Custom -> target.cam.name
        }
        var renameText by remember(target) { mutableStateOf(targetName) }
        var confirmDelete by remember(target) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { menuTarget = null },
            title = { Text(targetName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (target is CameraMenuTarget.Custom) {
                        OutlinedTextField(
                            value = renameText,
                            onValueChange = { renameText = it },
                            label = { Text(stringResource(R.string.action_rename)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextButton(onClick = {
                            if (FrigateClient.settingsRepo.renameCustomCamera(target.cam.name, renameText)) {
                                menuTarget = null
                            }
                        }) { Text(stringResource(R.string.action_save)) }
                    }
                    TextButton(onClick = {
                        FrigateClient.settingsRepo.setLiveSourceHidden(targetName, true)
                        menuTarget = null
                    }) { Text(stringResource(R.string.menu_hide)) }
                    if (target is CameraMenuTarget.Custom) {
                        if (!confirmDelete) {
                            TextButton(onClick = { confirmDelete = true }) {
                                Text(stringResource(R.string.gallery_delete), color = MaterialTheme.colorScheme.error)
                            }
                        } else {
                            TextButton(onClick = {
                                FrigateClient.settingsRepo.removeCustomCamera(target.cam.name)
                                menuTarget = null
                            }) {
                                Text(stringResource(R.string.menu_delete_confirm), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { menuTarget = null }) { Text(stringResource(R.string.action_back)) }
            },
        )
    }
}

private sealed interface CameraMenuTarget {
    data class Stream(val name: String) : CameraMenuTarget
    data class Custom(val cam: CustomCamera) : CameraMenuTarget
}
