package com.walkerware.frigdroid.data

import android.content.Context
import android.util.Log
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription

/** One two-way-talk session: publishes microphone audio to a go2rtc
 *  stream over WebRTC (POST SDP offer to /api/webrtc, answer SDP back).
 *  Only works for streams go2rtc has configured for two-way audio. */
class TalkSession(
    context: Context,
    private val streamName: String,
    private val onStatus: (String) -> Unit = {},
) {
    private val appContext = context.applicationContext
    private var factory: PeerConnectionFactory? = null
    private var pc: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var iceComplete: (() -> Unit)? = null

    companion object {
        @Volatile private var sharedFactory: PeerConnectionFactory? = null

        private fun getSharedFactory(context: Context): PeerConnectionFactory =
            sharedFactory ?: synchronized(this) {
                sharedFactory ?: run {
                    PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions(),
                    )
                    PeerConnectionFactory.builder().createPeerConnectionFactory()
                        .also { sharedFactory = it }
                }
            }
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun start(): Boolean = withContext(Dispatchers.Main) {
        try {
            onStatus("Connecting…")
            val f = getSharedFactory(appContext)
            factory = f

            val connection = f.createPeerConnection(
                PeerConnection.RTCConfiguration(emptyList()),
                object : PeerConnection.Observer {
                    override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
                    override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                        Log.i("FrigDroidTalk", "ICE $state")
                        onStatus("ICE $state")
                    }

                    override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                    override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
                        if (state == PeerConnection.IceGatheringState.COMPLETE) iceComplete?.invoke()
                    }

                    override fun onIceCandidate(candidate: IceCandidate?) {}
                    override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
                    override fun onAddStream(stream: MediaStream?) {}
                    override fun onRemoveStream(stream: MediaStream?) {}
                    override fun onDataChannel(channel: DataChannel?) {}
                    override fun onRenegotiationNeeded() {}
                    override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {}
                },
            ) ?: throw IllegalStateException("PeerConnection creation failed")
            pc = connection

            audioSource = f.createAudioSource(MediaConstraints())
            audioTrack = f.createAudioTrack("mic", audioSource)
            connection.addTrack(audioTrack)
            runCatching { audioTrack?.setEnabled(false) } // standby-muted until PTT press

            val offer = createOffer(connection)
            setLocal(connection, offer)
            withTimeoutOrNull(3000) {
                suspendCancellableCoroutine<Unit> { cont -> iceComplete = { if (cont.isActive) cont.resume(Unit) } }
            }
            val localSdp = connection.localDescription?.description
                ?: throw IllegalStateException("No local SDP")
            val answerSdp = withContext(Dispatchers.IO) { postOffer(localSdp) }
            setRemote(connection, SessionDescription(SessionDescription.Type.ANSWER, answerSdp))
            onStatus("Connected")
            true
        } catch (e: Exception) {
            Log.i("FrigDroidTalk", "start failed for $streamName", e)
            onStatus("Failed: ${e.message ?: e.javaClass.simpleName}")
            stop()
            false
        }
    }

    fun setMuted(muted: Boolean) {
        runCatching { audioTrack?.setEnabled(!muted) }
    }

    fun stop() {
        runCatching { pc?.close() }
        runCatching { pc?.dispose() }
        pc = null
        runCatching { audioTrack?.dispose() }
        audioTrack = null
        runCatching { audioSource?.dispose() }
        audioSource = null
        factory = null // shared factory stays alive for the process
    }

    private suspend fun postOffer(sdp: String): String {
        val host = FrigateClient.lanHost()
        val urls = listOf(
            "http://$host:1984/api/webrtc?dst=$streamName",
            "http://$host:1984/api/webrtc?src=$streamName",
        )
        var lastError: Exception? = null
        for (url in urls) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Content-Type", "application/sdp")
                    .post(sdp.toRequestBody("application/sdp".toMediaType()))
                    .build()
                http.newCall(request).execute().use { response ->
                    Log.i("FrigDroidTalk", "POST $url -> HTTP ${response.code}")
                    val body = response.body?.string().orEmpty()
                    if (response.isSuccessful && (body.contains("a=sdp") || body.contains("v=0"))) {
                        return body
                    }
                    lastError = IllegalStateException("go2rtc HTTP ${response.code}")
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Talk endpoint unreachable")
    }

    private suspend fun createOffer(connection: PeerConnection): SessionDescription =
        suspendCancellableCoroutine { cont ->
            connection.createOffer(object : SdpObserver {
                override fun onCreateSuccess(desc: SessionDescription) {
                    if (cont.isActive) cont.resume(desc)
                }

                override fun onSetSuccess() {}
                override fun onCreateFailure(error: String?) {
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("createOffer: $error"))
                }

                override fun onSetFailure(error: String?) {}
            }, MediaConstraints())
        }

    private suspend fun setLocal(connection: PeerConnection, desc: SessionDescription) =
        suspendCancellableCoroutine<Unit> { cont ->
            connection.setLocalDescription(object : SdpObserver {
                override fun onCreateSuccess(desc: SessionDescription?) {}
                override fun onSetSuccess() {
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onCreateFailure(error: String?) {}
                override fun onSetFailure(error: String?) {
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("setLocal: $error"))
                }
            }, desc)
        }

    private suspend fun setRemote(connection: PeerConnection, desc: SessionDescription) =
        suspendCancellableCoroutine<Unit> { cont ->
            connection.setRemoteDescription(object : SdpObserver {
                override fun onCreateSuccess(desc: SessionDescription?) {}
                override fun onSetSuccess() {
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onCreateFailure(error: String?) {}
                override fun onSetFailure(error: String?) {
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("setRemote: $error"))
                }
            }, desc)
        }
}
