package com.kleargallery.core.data.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

enum class ShareMode {
    ORIGINAL,
    STRIP_EXIF,
    COMPACT_STRIP_EXIF,
}

data class ExifSummary(
    val camera: String?,
    val aperture: String?,
    val iso: String?,
    val exposure: String?,
    val focalLength: String?,
    val hasGps: Boolean,
    val coordinates: String?,
)

object SafeShareHelper {

    private const val SHARED_DIR = "shared_clean"
    private const val COMPACT_MAX_DIM = 1920

    suspend fun readExifSummary(context: Context, item: MediaItem): ExifSummary? =
        withContext(Dispatchers.IO) {
            if (item.mediaType != MediaType.IMAGE) return@withContext null
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(item.contentUri))?.use { stream ->
                    val exif = ExifInterface(stream)
                    val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim()
                    val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim()
                    val camera = listOfNotNull(make, model)
                        .distinct()
                        .joinToString(" ")
                        .takeIf { it.isNotBlank() }
                    val fNum = exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { "f/$it" }
                    val iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { "ISO $it" }
                    val exposure = exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.toDoubleOrNull()?.let { sec ->
                        if (sec in 0.0001..0.5) "1/${(1.0 / sec).roundToInt()}s" else "${sec}s"
                    }
                    val focal = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0)
                        .takeIf { it > 0.0 }
                        ?.let { String.format("%.1f mm", it) }
                    val latLong = exif.latLong
                    val coords = latLong?.let { String.format("%.5f, %.5f", it[0], it[1]) }
                    ExifSummary(
                        camera = camera,
                        aperture = fNum,
                        iso = iso,
                        exposure = exposure,
                        focalLength = focal,
                        hasGps = latLong != null,
                        coordinates = coords,
                    )
                }
            }.getOrNull()
        }

    suspend fun buildShareIntent(
        context: Context,
        items: List<MediaItem>,
        mode: ShareMode,
    ): Intent? = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext null
        cleanupOldCache(context)

        val uris = ArrayList<Uri>(items.size)
        for (item in items) {
            val uri = when {
                mode == ShareMode.ORIGINAL || item.mediaType != MediaType.IMAGE -> Uri.parse(item.contentUri)
                mode == ShareMode.STRIP_EXIF -> sanitizeImage(context, item, maxDim = null, quality = 95)
                else -> sanitizeImage(context, item, maxDim = COMPACT_MAX_DIM, quality = 82)
            }
            if (uri != null) uris.add(uri)
        }

        if (uris.isEmpty()) return@withContext null

        val mimeType = when {
            items.all { it.mediaType == MediaType.IMAGE } -> if (mode == ShareMode.ORIGINAL) "image/*" else "image/jpeg"
            items.all { it.mediaType == MediaType.VIDEO } -> "video/*"
            else -> "*/*"
        }

        val shareIntent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mimeType
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        Intent.createChooser(
            shareIntent,
            when (mode) {
                ShareMode.ORIGINAL -> "Share original (${uris.size})"
                ShareMode.STRIP_EXIF -> "Share without EXIF/GPS (${uris.size})"
                ShareMode.COMPACT_STRIP_EXIF -> "Share compact without EXIF (${uris.size})"
            },
        )
    }

    private fun sanitizeImage(
        context: Context,
        item: MediaItem,
        maxDim: Int?,
        quality: Int,
    ): Uri? = runCatching {
        val sourceUri = Uri.parse(item.contentUri)
        val orientation = context.contentResolver.openInputStream(sourceUri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(sourceUri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }

        var sampleSize = 1
        if (maxDim != null && bounds.outWidth > 0 && bounds.outHeight > 0) {
            val longest = max(bounds.outWidth, bounds.outHeight)
            while (longest / (sampleSize * 2) >= maxDim) {
                sampleSize *= 2
            }
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(sourceUri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        val oriented = applyExifOrientation(decoded, orientation)
        if (oriented !== decoded) decoded.recycle()

        val finalBitmap = if (maxDim != null && max(oriented.width, oriented.height) > maxDim) {
            val scale = maxDim.toFloat() / max(oriented.width, oriented.height).toFloat()
            val targetW = (oriented.width * scale).roundToInt().coerceAtLeast(1)
            val targetH = (oriented.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(oriented, targetW, targetH, true).also {
                if (it !== oriented) oriented.recycle()
            }
        } else {
            oriented
        }

        val outDir = File(context.cacheDir, SHARED_DIR).apply { mkdirs() }
        val baseName = item.displayName.substringBeforeLast('.').replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val outFile = File(outDir, "${baseName}_clean_${System.currentTimeMillis()}.jpg")

        try {
            FileOutputStream(outFile).use { fos ->
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, quality, fos)
            }
        } finally {
            finalBitmap.recycle()
        }

        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }.getOrNull()

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun cleanupOldCache(context: Context) {
        val dir = File(context.cacheDir, SHARED_DIR)
        if (!dir.exists()) return
        val cutoff = System.currentTimeMillis() - 60L * 60L * 1000L
        dir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) {
                runCatching { file.delete() }
            }
        }
    }
}
