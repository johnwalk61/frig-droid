package com.walkerware.frigdroid.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

data class GalleryItem(
    val uri: Uri,
    val name: String,
    val isVideo: Boolean,
    val dateAddedSec: Long,
    val durationMs: Long,
)

object MediaGallery {
    /** Videos in Movies/FrigDroid and snapshots in Pictures/FrigDroid,
     *  newest first. */
    fun load(context: Context): List<GalleryItem> {
        return if (Build.VERSION.SDK_INT >= 29) loadViaMediaStore(context)
        else loadViaFiles(context)
    }

    /** Publishes an exported MP4 file into Movies/FrigDroid. */
    fun publishVideo(context: Context, src: File, displayName: String): Boolean = try {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/FrigDroid")
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            context.contentResolver.openOutputStream(uri)?.use { out ->
                src.inputStream().use { input -> input.copyTo(out) }
            } ?: return false
            src.delete()
            true
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.cacheDir
            src.copyTo(File(dir, displayName), overwrite = true)
            src.delete()
            true
        }
    } catch (e: Exception) {
        false
    }

    fun delete(context: Context, item: GalleryItem): Boolean = runCatching {
        context.contentResolver.delete(item.uri, null) > 0
    }.getOrDefault(false)

    private fun loadViaMediaStore(context: Context): List<GalleryItem> {
        val items = mutableListOf<GalleryItem>()
        val resolver = context.contentResolver

        val videoCols = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DURATION,
        )
        resolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            videoCols,
            "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?",
            arrayOf("Movies/FrigDroid/%"),
            "${MediaStore.Video.Media.DATE_ADDED} DESC",
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val dateCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            val durCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                items += GalleryItem(
                    uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                    name = c.getString(nameCol) ?: "video",
                    isVideo = true,
                    dateAddedSec = c.getLong(dateCol),
                    durationMs = c.getLong(durCol),
                )
            }
        }

        val imageCols = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
        )
        resolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            imageCols,
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?",
            arrayOf("Pictures/FrigDroid/%"),
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val dateCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                items += GalleryItem(
                    uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                    name = c.getString(nameCol) ?: "image",
                    isVideo = false,
                    dateAddedSec = c.getLong(dateCol),
                    durationMs = 0,
                )
            }
        }
        return items.sortedByDescending { it.dateAddedSec }
    }

    private fun loadViaFiles(context: Context): List<GalleryItem> {
        val items = mutableListOf<GalleryItem>()
        fun scan(dir: File?, prefix: String, isVideo: Boolean) {
            val files = dir?.listFiles()?.filter { it.name.startsWith(prefix) } ?: return
            files.forEach { f ->
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", f)
                items += GalleryItem(uri, f.name, isVideo, f.lastModified() / 1000, 0)
            }
        }
        scan(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "frigdroid_", true)
        scan(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "frigdroid_", false)
        return items.sortedByDescending { it.dateAddedSec }
    }
}
