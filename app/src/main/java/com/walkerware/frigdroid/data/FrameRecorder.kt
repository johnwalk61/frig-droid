package com.walkerware.frigdroid.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Surface
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Records a live camera view to MP4 by encoding captured frames
 *  (854x480 H.264) through a MediaCodec surface encoder. Frames are
 *  timestamped by the encoder surface; the muxed file is published to
 *  Movies/FrigDroid in the media store on stop. */
class FrameRecorder(context: Context, private val width: Int = 854, private val height: Int = 480, private val fps: Int = 8) {
    private val appContext = context.applicationContext
    private val startMillis = System.currentTimeMillis()
    private val outFile = File(appContext.cacheDir, "frigdroid-rec-$startMillis.mp4")

    private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private val muxer: MediaMuxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val surface: Surface
    private var trackIndex = -1
    @Volatile private var muxerStarted = false
    @Volatile private var draining = true
    private var framesWritten = 0
    private val drainThread: Thread

    init {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 2_500_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        codec.configure(format, null, null, 1) // MediaCodec.CONFIGURE_ENCODER
        surface = codec.createInputSurface()
        codec.start()
        drainThread = Thread { drainLoop() }.apply { isDaemon = true; start() }
    }

    fun writeFrame(src: Bitmap) {
        val scale = maxOf(width.toFloat() / src.width, height.toFloat() / src.height)
        val scaledW = (src.width * scale).toInt().coerceAtLeast(width)
        val scaledH = (src.height * scale).toInt().coerceAtLeast(height)
        val scaled = Bitmap.createScaledBitmap(src, scaledW, scaledH, true)
        val left = (scaledW - width) / 2
        val top = (scaledH - height) / 2
        var canvas: Canvas? = null
        try {
            canvas = surface.lockCanvas(null)
            canvas.drawColor(Color.BLACK)
            canvas.drawBitmap(scaled, Rect(left, top, left + width, top + height), Rect(0, 0, width, height), null)
            surface.unlockCanvasAndPost(canvas)
            canvas = null
            framesWritten++
        } catch (e: Exception) {
            // Surface may be torn down during stop; drop the frame.
        } finally {
            if (canvas != null) runCatching { surface.unlockCanvasAndPost(canvas) }
            if (scaled !== src) scaled.recycle()
        }
    }

    private fun drainLoop() {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val idx = try {
                codec.dequeueOutputBuffer(info, 10_000)
            } catch (e: Exception) {
                break
            }
            when {
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                }
                idx >= 0 -> {
                    val outBuf = codec.getOutputBuffer(idx)
                    if (outBuf != null && info.size > 0 && muxerStarted) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        runCatching { muxer.writeSampleData(trackIndex, outBuf, info) }
                    }
                    codec.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
                !draining -> break
            }
        }
    }

    /** Stops encoding and publishes the MP4 to Movies/FrigDroid.
     *  Returns the saved video Uri, or null when nothing playable was saved. */
    fun stopAndPublish(): Uri? {
        runCatching { codec.signalEndOfInputStream() }
        drainThread.join(5000)
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { surface.release() }
        if (!muxerStarted || framesWritten == 0) {
            runCatching { muxer.release() }
            outFile.delete()
            return null
        }
        runCatching { muxer.stop() }
        runCatching { muxer.release() }
        if (!outFile.exists() || outFile.length() == 0L) return null
        return publishToMovies()
    }

    private fun publishToMovies(): Uri? {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(startMillis))
        val name = "frigdroid_$stamp.mp4"
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/FrigDroid")
                }
                val uri: Uri = appContext.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    outFile.inputStream().use { input -> input.copyTo(out) }
                } ?: return null
                outFile.delete()
                uri
            } else {
                val dir = appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: appContext.cacheDir
                val dest = File(dir, name)
                outFile.copyTo(dest, overwrite = true)
                outFile.delete()
                FileProvider.getUriForFile(appContext, "${appContext.packageName}.share", dest)
            }
        } catch (e: Exception) {
            null
        }
    }
}
