package app.upforphotos.media

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import app.upforphotos.sync.MediaItem
import app.upforphotos.sync.MediaSource
import java.io.FileNotFoundException
import java.io.InputStream

enum class MediaAccess { NONE, SELECTED_ONLY, NO_LOCATION, FULL }

class PhoneMedia(private val context: Context) : MediaSource {
    private val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)

    override fun scan(): List<MediaItem> {
        val columns = arrayOf(
            FileColumns._ID, FileColumns.RELATIVE_PATH, FileColumns.DISPLAY_NAME, FileColumns.SIZE,
            FileColumns.DATE_MODIFIED, FileColumns.DATE_ADDED, FileColumns.MEDIA_TYPE,
        )
        val where = "${FileColumns.MEDIA_TYPE} IN (${FileColumns.MEDIA_TYPE_IMAGE}, ${FileColumns.MEDIA_TYPE_VIDEO})"
        val items = ArrayList<MediaItem>()
        context.contentResolver.query(collection, columns, where, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(2) ?: continue
                items += MediaItem(
                    id = c.getLong(0), folder = c.getString(1).orEmpty(), name = name, size = c.getLong(3),
                    modifiedSec = c.getLong(4), addedSec = c.getLong(5),
                    isVideo = c.getInt(6) == FileColumns.MEDIA_TYPE_VIDEO,
                )
            }
        }
        return items
    }

    /** Opens the untouched file. Without this request Android silently removes the GPS position. */
    override fun open(item: MediaItem): InputStream {
        val base = if (item.isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val uri = MediaStore.setRequireOriginal(ContentUris.withAppendedId(base, item.id))
        return context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(item.path)
    }

    companion object {
        fun permissions(): Array<String> = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED, Manifest.permission.ACCESS_MEDIA_LOCATION,
            )
            Build.VERSION.SDK_INT >= 33 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
            )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION)
        }

        fun access(context: Context): MediaAccess {
            fun has(name: String) = context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
            val media = if (Build.VERSION.SDK_INT >= 33) {
                has(Manifest.permission.READ_MEDIA_IMAGES) && has(Manifest.permission.READ_MEDIA_VIDEO)
            } else {
                has(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            return when {
                !media && Build.VERSION.SDK_INT >= 34 && has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ->
                    MediaAccess.SELECTED_ONLY
                !media -> MediaAccess.NONE
                !has(Manifest.permission.ACCESS_MEDIA_LOCATION) -> MediaAccess.NO_LOCATION
                else -> MediaAccess.FULL
            }
        }
    }
}
