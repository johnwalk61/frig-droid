package com.walkerware.frigdroid.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

private val processStartMs = System.currentTimeMillis()

/** Feeds already grabbed/attempted this launch — scroll re-entry must not
 *  re-grab (that caused tile redraw flicker while scrolling). */
val grabbedThisLaunch: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

/** On-disk thumbnail cache for custom RTSP tiles. Frames are grabbed
 *  from a hidden VLC player (see RtspThumbSlot); cache is valid for the
 *  current app launch and refreshed on the next launch. */
fun thumbCacheFile(context: Context, url: String): File =
    File(context.cacheDir, "rtspthumb_${url.hashCode()}.jpg")

/** Any cached thumbnail for this feed (shown immediately, even if stale). */
fun existingThumbUri(context: Context, url: String): Uri? {
    val file = thumbCacheFile(context, url)
    return if (file.exists()) Uri.fromFile(file) else null
}

/** True when the cached thumbnail was grabbed during this app launch. */
fun isThumbFresh(context: Context, url: String): Boolean {
    val file = thumbCacheFile(context, url)
    return file.exists() && file.lastModified() > processStartMs
}

fun saveThumbFile(context: Context, url: String, src: File): Uri? {
    val file = thumbCacheFile(context, url)
    return runCatching {
        src.copyTo(file, overwrite = true)
        Uri.fromFile(file)
    }.getOrNull()
}

fun findTextureView(view: View): android.view.TextureView? {
    if (view is android.view.TextureView) return view
    if (view is android.view.ViewGroup) {
        for (i in 0 until view.childCount) {
            findTextureView(view.getChildAt(i))?.let { return it }
        }
    }
    return null
}

private fun findSurfaceView(view: View): android.view.SurfaceView? {
    if (view is android.view.SurfaceView) return view
    if (view is android.view.ViewGroup) {
        for (i in 0 until view.childCount) {
            findSurfaceView(view.getChildAt(i))?.let { return it }
        }
    }
    return null
}

/** Copies a view's current surface (TextureView or SurfaceView backed)
 *  into a scaled bitmap. Null on any failure. */
suspend fun captureViewBitmap(view: View, width: Int, height: Int): Bitmap? {
    findTextureView(view)?.let { tv ->
        runCatching { tv.getBitmap() }.getOrNull()?.let { return scaleProportional(it, width) }
    }
    val surfaceView = findSurfaceView(view) ?: return null
    if (surfaceView.width == 0 || surfaceView.height == 0) return null
    val bmp = Bitmap.createBitmap(surfaceView.width, surfaceView.height, Bitmap.Config.ARGB_8888)
    val result = suspendCancellableCoroutine<Int> { cont ->
        try {
            PixelCopy.request(surfaceView, bmp, PixelCopy.OnPixelCopyFinishedListener { r ->
                if (cont.isActive) cont.resume(r)
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            if (cont.isActive) cont.resume(PixelCopy.ERROR_UNKNOWN)
        }
    }
    if (result != PixelCopy.SUCCESS) return null
    return scaleProportional(bmp, width)
}

private fun scaleProportional(src: Bitmap, targetWidth: Int): Bitmap {
    if (src.width <= targetWidth) return src
    val targetHeight = (src.height * targetWidth / src.width).coerceAtLeast(1)
    return Bitmap.createScaledBitmap(src, targetWidth, targetHeight, true)
        .also { if (it !== src) src.recycle() }
}

fun saveThumb(context: Context, url: String, bitmap: Bitmap): Uri? {
    val file = thumbCacheFile(context, url)
    return runCatching {
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        Uri.fromFile(file)
    }.getOrNull()
}
