package com.walkerware.frigdroid.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.content.ContentValues
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.TextureView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.PlayerView
import com.walkerware.frigdroid.R
import com.walkerware.frigdroid.data.FrigateClient
import com.walkerware.frigdroid.data.FrameRecorder
import com.walkerware.frigdroid.data.LiveSource
import com.walkerware.frigdroid.data.TalkSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Fullscreen live view. Frigate cameras use the MJPEG feed
 *  (/api/<camera>?fps=15&height=720) decoded frame by frame; user-added
 *  RTSP cameras play through ExoPlayer. In landscape the app bar and
 *  system bars hide for true fullscreen viewing. */
@Composable
fun LiveCameraScreen(source: LiveSource, onBack: () -> Unit, onOpenRecordings: (String) -> Unit = {}) {
    BackHandler { onBack() }
    var bitmap by remember(source) { mutableStateOf<Bitmap?>(null) }
    var error by remember(source) { mutableStateOf<String?>(null) }
    var rtspFailed by remember(source) { mutableStateOf(false) }
    var muted by remember(source) { mutableStateOf(FrigateClient.settingsRepo.defaultMuted) }
    val zoom = remember(source) { ZoomState() }
    var recording by remember(source) { mutableStateOf(false) }
    var recElapsedSec by remember(source) { mutableIntStateOf(0) }
    var playerTextureView by remember { mutableStateOf<TextureView?>(null) }
    var playerVideoLayout by remember { mutableStateOf<View?>(null) }
    var savedRecordingUri by remember(source) { mutableStateOf<Uri?>(null) }
    var talking by remember(source) { mutableStateOf(false) }
    var talkSession by remember(source) { mutableStateOf<TalkSession?>(null) }
    val talkStream = (source as? LiveSource.Rtsp)?.let { FrigateClient.relayStreamName(it.custom.url) }
    val scope = rememberCoroutineScope()
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val context = LocalContext.current
    val activity = context as? Activity
    val title = source.displayName

    DisposableEffect(isLandscape) {
        val controller = activity?.window?.let { WindowInsetsControllerCompat(it, it.decorView) }
        if (isLandscape) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    if (source is LiveSource.Frigate) {
        val camera = source.camera
        LaunchedEffect(camera) {
            withContext(Dispatchers.IO) {
                try {
                    val request = Request.Builder().url(FrigateClient.mjpegUrl(camera)).get().build()
                    FrigateClient.okHttp.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            withContext(Dispatchers.Main) { error = "HTTP ${response.code}" }
                            return@withContext
                        }
                        val sourceStream = response.body?.source() ?: return@withContext
                        val acc = ByteArrayOutputStream()
                        val chunk = ByteArray(16 * 1024)
                        while (isActive) {
                            val read = sourceStream.read(chunk)
                            if (read == -1) break
                            acc.write(chunk, 0, read)
                            var bytes = acc.toByteArray()
                            while (true) {
                                val soi = findMarker(bytes, 0, true)
                                if (soi < 0) {
                                    if (bytes.size > 1) {
                                        acc.reset()
                                        acc.write(bytes, bytes.size - 1, 1)
                                    }
                                    break
                                }
                                val eoi = findMarker(bytes, soi + 2, false)
                                if (eoi < 0) {
                                    if (soi > 0) {
                                        acc.reset()
                                        acc.write(bytes, soi, bytes.size - soi)
                                    }
                                    break
                                }
                                val bmp = BitmapFactory.decodeByteArray(bytes, soi, eoi + 2 - soi)
                                val rest = bytes.copyOfRange(eoi + 2, bytes.size)
                                acc.reset()
                                acc.write(rest)
                                if (bmp != null) {
                                    withContext(Dispatchers.Main) { bitmap = bmp }
                                }
                                bytes = acc.toByteArray()
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) { error = e.message ?: "Stream failed" }
                }
            }
        }
    }

    suspend fun captureCurrentFrame(): Bitmap? = when (val s = source) {
        is LiveSource.Frigate -> bitmap
        is LiveSource.Rtsp -> {
            val relay = FrigateClient.relayStreamName(s.custom.url)
            if (relay != null) {
                fetchFrameBitmap(FrigateClient.go2rtcFrameUrl(relay))
            } else {
                val tv = playerTextureView ?: playerVideoLayout?.let { findTextureView(it) }
                val bmp = tv?.let { runCatching { it.getBitmap(854, 480) }.getOrNull() }
                    ?: playerVideoLayout?.let { com.walkerware.frigdroid.data.captureViewBitmap(it, 854, 480) }
                if (bmp != null) {
                    // Cache as the grid tile thumbnail (refreshed each launch).
                    withContext(kotlinx.coroutines.Dispatchers.IO) {
                        com.walkerware.frigdroid.data.saveThumb(context, s.custom.url, bmp)
                    }
                }
                bmp
            }
        }
    }

    fun takeSnapshot() {
        scope.launch {
            val bmp = captureCurrentFrame()
            val ok = bmp != null && saveSnapshotToPictures(context, bmp)
            Toast.makeText(
                context,
                if (ok) "Snapshot saved to Pictures/FrigDroid" else "Snapshot failed",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun shareRecording(uri: Uri) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }

    // Push-to-talk: the WebRTC session connects on first press and then
    // stays connected standby-muted; holding un-mutes, releasing re-mutes,
    // double-tap hangs up.
    fun startTalk(unmuteOnReady: Boolean) {
        val stream = talkStream ?: return
        scope.launch {
            val session = TalkSession(context, stream)
            talkSession = session
            val ok = session.start()
            if (ok) {
                if (unmuteOnReady) {
                    session.setMuted(false)
                    talking = true
                }
            } else {
                talkSession = null
                talking = false
                Toast.makeText(context, "Talk failed — this stream may not support two-way audio", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun stopTalk() {
        talkSession?.stop()
        talkSession = null
        talking = false
    }

    val micLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startTalk(unmuteOnReady = false)
    }

    fun onTalkPress() {
        val session = talkSession
        if (session != null) {
            session.setMuted(false)
            talking = true
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startTalk(unmuteOnReady = true)
        } else {
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun onTalkRelease() {
        talkSession?.setMuted(true)
        talking = false
    }

    @Composable
    fun ActionButton(text: String, onClick: () -> Unit, active: Boolean = false) {
        Button(
            onClick = onClick,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (active) Color.Red.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.16f),
                contentColor = Color.White,
            ),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 13.dp, vertical = 10.dp),
            modifier = Modifier.padding(horizontal = 3.dp).height(52.dp),
        ) {
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
        }
    }

    @Composable
    fun TalkButton() {
        Box(
            Modifier.pointerInput(talkStream) {
                detectTapGestures(
                    onPress = {
                        onTalkPress()
                        tryAwaitRelease()
                        onTalkRelease()
                    },
                    onDoubleTap = { stopTalk() },
                )
            }
                .shadow(4.dp, RoundedCornerShape(50))
                .background(
                    if (talking) Color.Red.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.18f),
                    RoundedCornerShape(50),
                )
                .height(52.dp)
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(if (talking) R.string.action_talking else R.string.action_talk),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }

    DisposableEffect(source) {
        onDispose { talkSession?.stop() }
    }

    // Grab a tile thumbnail shortly after opening a custom RTSP camera.
    LaunchedEffect(source) {
        if (source is LiveSource.Rtsp && FrigateClient.relayStreamName(source.custom.url) == null) {
            delay(3500)
            captureCurrentFrame()
        }
    }

    // Recording loop: capture the current picture every ~125 ms and encode
    // to MP4. Leaving the screen (or tapping Stop) finalises and publishes
    // the file to Movies/FrigDroid.
    LaunchedEffect(recording, source) {
        if (!recording) return@LaunchedEffect
        savedRecordingUri = null
        val recorder = FrameRecorder(context)
        val startedAt = System.currentTimeMillis()
        try {
            while (isActive) {
                recElapsedSec = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
                val frame = captureCurrentFrame()
                if (frame != null) recorder.writeFrame(frame)
                delay(125)
            }
        } finally {
            withContext(NonCancellable) {
                val uri = recorder.stopAndPublish()
                withContext(Dispatchers.Main) {
                    if (uri != null) savedRecordingUri = uri
                    Toast.makeText(
                        context,
                        if (uri != null) "Recording saved to Movies/FrigDroid" else "Recording discarded",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        if (!isLandscape) {
            Row(
                Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Text("‹", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                }
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Box(if (isLandscape) Modifier.fillMaxSize() else Modifier.weight(1f).fillMaxWidth()) {
            when (val s = source) {
                is LiveSource.Rtsp -> {
                    val relayStream = FrigateClient.relayStreamName(s.custom.url)
                    if (relayStream != null && !rtspFailed) {
                        RtspPlayer(url = s.custom.url, modifier = Modifier.fillMaxSize(), muted = muted, onToggleMute = { muted = !muted }, videoModifier = Modifier.zoomableState(zoom), showMuteButton = false, onTextureView = { playerTextureView = it }, onError = { rtspFailed = true })
                    } else if (relayStream != null) {
                        FramePollingView(stream = relayStream, modifier = Modifier.fillMaxSize().zoomableState(zoom))
                    } else {
                        VlcRtspPlayer(url = s.custom.url, modifier = Modifier.fillMaxSize().zoomableState(zoom), muted = muted, onTextureView = { playerTextureView = it }, onVideoLayout = { playerVideoLayout = it })
                    }
                }
                is LiveSource.Frigate -> {
                    val bmp = bitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().zoomableState(zoom),
                        )
                    } else if (error != null) {
                        Text(
                            error!!,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(24.dp),
                        )
                    } else {
                        Text(
                            stringResource(R.string.live_connecting),
                            color = Color.White,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            }
            if (recording) {
                Text(
                    "● REC " + formatElapsed(recElapsedSec),
                    color = Color.Red,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            savedRecordingUri?.let { uri ->
                if (!recording) {
                    TextButton(
                        onClick = { shareRecording(uri) },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 54.dp)
                            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
                    ) {
                        Text("↗ " + stringResource(R.string.action_share_recording), color = Color.White)
                    }
                }
            }
            if (isLandscape) {
                Row(
                    Modifier
                        .padding(10.dp)
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                ) {
                    TextButton(onClick = onBack) {
                        Text("‹ " + stringResource(R.string.action_back), color = Color.White)
                    }
                }
                Row(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                ) {
                    if (talkStream != null) {
                        TalkButton()
                    }
                    if (source is LiveSource.Frigate) {
                        ActionButton(
                            text = stringResource(R.string.action_history),
                            onClick = { onOpenRecordings((source as LiveSource.Frigate).camera) },
                        )
                    }
                    ActionButton(
                        text = stringResource(R.string.action_snapshot),
                        onClick = { takeSnapshot() },
                    )
                    ActionButton(
                        text = (if (recording) "■ " + stringResource(R.string.action_record_stop) else "● " + stringResource(R.string.action_record)),
                        onClick = { recording = !recording },
                        active = recording,
                    )
                    if (source is LiveSource.Rtsp) {
                        ActionButton(
                            text = stringResource(if (muted) R.string.action_unmute else R.string.action_mute),
                            onClick = { muted = !muted },
                        )
                    }
                }
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(14.dp)
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        if (!isLandscape) {
            Row(
                Modifier.fillMaxWidth().background(Color.Black).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (talkStream != null) {
                    TalkButton()
                }
                if (source is LiveSource.Rtsp) {
                    ActionButton(
                        text = stringResource(if (muted) R.string.action_unmute else R.string.action_mute),
                        onClick = { muted = !muted },
                    )
                }
                if (source is LiveSource.Frigate) {
                    ActionButton(
                        text = stringResource(R.string.action_history),
                        onClick = { onOpenRecordings((source as LiveSource.Frigate).camera) },
                    )
                }
                ActionButton(
                    text = stringResource(R.string.action_snapshot),
                    onClick = { takeSnapshot() },
                )
                ActionButton(
                    text = (if (recording) "■ " + stringResource(R.string.action_record_stop) else "● " + stringResource(R.string.action_record)),
                    onClick = { recording = !recording },
                    active = recording,
                )
            }
        }
    }
}

/** Fullscreen slideshow from the go2rtc frame endpoint (~1.4 fps over LAN).
 *  Used for go2rtc relay streams, whose RTSP transport ExoPlayer can't always
 *  negotiate through Docker-published ports (UDP RTP media isn't mapped). */
@Composable
private fun FramePollingView(stream: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var tick by remember(stream) { mutableIntStateOf(0) }
    LaunchedEffect(stream) {
        while (true) {
            kotlinx.coroutines.delay(700)
            tick++
        }
    }
    val request = coil.request.ImageRequest.Builder(context)
        .data(FrigateClient.go2rtcFrameUrl(stream) + "&t=" + tick)
        .diskCachePolicy(coil.request.CachePolicy.DISABLED)
        .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
        .crossfade(false)
        .build()
    coil.compose.AsyncImage(
        model = request,
        contentDescription = stream,
        contentScale = ContentScale.Fit,
        modifier = modifier,
    )
}

@Composable
private fun RtspPlayer(url: String, modifier: Modifier = Modifier, muted: Boolean = false, onToggleMute: () -> Unit = {}, videoModifier: Modifier = Modifier, showMuteButton: Boolean = true, forceTcp: Boolean = true, onTextureView: (TextureView?) -> Unit = {}, onError: (() -> Unit)? = null) {
    val context = LocalContext.current
    var error by remember(url) { mutableStateOf<String?>(null) }
    val player = remember(url, forceTcp) {
        ExoPlayer.Builder(context).build().apply {
            // Relay streams force RTP-over-TCP: UDP media ports aren't
            // published through Docker/Tailscale, but the RTSP relay control
            // port (8554) is. Custom/public cams use the default transport
            // (UDP with TCP fallback) — some reject forced-TCP SETUP (400).
            val factory = RtspMediaSource.Factory()
            if (forceTcp) factory.setForceUseRtpTcp(true)
            setMediaSource(factory.createMediaSource(MediaItem.fromUri(url)))
            prepare()
            playWhenReady = true
            addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                    error = e.message
                    onError?.invoke()
                }
            })
        }
    }
    LaunchedEffect(muted) {
        player.volume = if (muted) 0f else 1f
    }
    DisposableEffect(url) {
        onDispose { player.release() }
    }
    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth().then(videoModifier)) {
            AndroidView(
                factory = { ctx ->
                    LayoutInflater.from(ctx).inflate(R.layout.player_texture_view, null, false) as PlayerView
                },
                update = { pv ->
                    pv.setPlayer(player)
                    onTextureView(pv.videoSurfaceView as? TextureView)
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
        if (showMuteButton) {
            Row(
                Modifier.fillMaxWidth().background(Color.Black).padding(end = 6.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onToggleMute) {
                    Text(
                        stringResource(if (muted) R.string.action_unmute else R.string.action_mute),
                        color = Color.White,
                    )
                }
            }
        }
    }
}

/** Pinch-zoom/pan state for the single-camera view. Scale is clamped to
 *  1x-6x and panning is clamped so the zoomed image always covers the
 *  viewport edges. Double-tap resets. */
private class ZoomState {
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    var viewport by mutableStateOf(IntSize.Zero)

    var peek by mutableStateOf(false)
    var peekPoint by mutableStateOf(Offset.Zero)

    fun reset() {
        scale = 1f
        offset = Offset.Zero
        peek = false
    }

    fun clampOffset(proposed: Offset, s: Float): Offset {
        if (s <= 1f || viewport == IntSize.Zero) return Offset.Zero
        val maxX = viewport.width * (s - 1f) / 2f
        val maxY = viewport.height * (s - 1f) / 2f
        return Offset(proposed.x.coerceIn(-maxX, maxX), proposed.y.coerceIn(-maxY, maxY))
    }

    fun onDoubleTap(point: Offset) {
        if (scale > 1.05f) {
            reset()
        } else if (viewport != IntSize.Zero) {
            val s = 2.5f
            scale = s
            offset = clampOffset(
                Offset((viewport.width / 2f - point.x) * s, (viewport.height / 2f - point.y) * s),
                s,
            )
        }
    }

    fun onPress(point: Offset) {
        if (scale <= 1.05f) {
            peekPoint = point
            peek = true
        }
    }

    fun onPressEnd() {
        peek = false
    }

    fun onTransform(pan: Offset, zoom: Float) {
        val newScale = (scale * zoom).coerceIn(1f, 6f)
        scale = newScale
        offset = clampOffset(Offset(offset.x + pan.x, offset.y + pan.y), newScale)
    }
}

private fun Modifier.zoomableState(state: ZoomState): Modifier = this
    .onSizeChanged { state.viewport = it }
    .pointerInput(state) {
        detectTransformGestures { _, pan, zoom, _ -> state.onTransform(pan, zoom) }
    }
    .pointerInput(state) {
        detectTapGestures(
            onDoubleTap = { state.onDoubleTap(it) },
            onPress = { offset ->
                state.onPress(offset)
                tryAwaitRelease()
                state.onPressEnd()
            },
        )
    }
    .graphicsLayer {
        val peeking = state.peek && state.scale <= 1.05f
        val effScale = if (peeking) 2f else state.scale
        val effOffset = if (peeking) {
            state.clampOffset(
                Offset(
                    (state.viewport.width / 2f - state.peekPoint.x) * 2f,
                    (state.viewport.height / 2f - state.peekPoint.y) * 2f,
                ),
                2f,
            )
        } else {
            state.offset
        }
        scaleX = effScale
        scaleY = effScale
        translationX = effOffset.x
        translationY = effOffset.y
    }

private suspend fun fetchFrameBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val request = Request.Builder().url(url).get().build()
        FrigateClient.okHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null
            else response.body?.bytes()?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        }
    }.getOrNull()
}

private fun formatElapsed(totalSec: Int): String = "%d:%02d".format(totalSec / 60, totalSec % 60)

private fun saveSnapshotToPictures(context: android.content.Context, bitmap: Bitmap): Boolean {
    val name = "frigdroid_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
    return try {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/FrigDroid")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            context.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) } ?: return false
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.cacheDir
            File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        }
    } catch (e: Exception) {
        false
    }
}

private fun findMarker(bytes: ByteArray, from: Int, start: Boolean): Int {
    val m1: Byte = -1 // 0xFF
    val m2: Byte = if (start) -40 else -39 // 0xD8 SOI, 0xD9 EOI (signed bytes)
    for (i in from until bytes.size - 1) {
        if (bytes[i] == m1 && bytes[i + 1] == m2) return i
    }
    return -1
}
