package com.kleargallery.core.data.edit

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.kleargallery.core.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

enum class CropAspect(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    SQUARE("1:1", 1f),
    FOUR_THREE("4:3", 4f / 3f),
    THREE_FOUR("3:4", 3f / 4f),
    SIXTEEN_NINE("16:9", 16f / 9f),
}

data class PhotoEditSpec(
    val rotationDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val cropAspect: CropAspect = CropAspect.ORIGINAL,
)

/**
 * Non-destructive photo editor helper.
 * Applies rotation, flip, and center aspect crop, saving a new copy to Pictures/KlearEdited.
 */
object PhotoEditorHelper {

    suspend fun saveEditedCopy(
        context: Context,
        item: MediaItem,
        spec: PhotoEditSpec,
    ): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val sourceUri = Uri.parse(item.contentUri)

            val exifOrientation = resolver.openInputStream(sourceUri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL

            val raw = resolver.openInputStream(sourceUri)?.use { BitmapFactory.decodeStream(it) }
                ?: return@withContext null

            val matrix = Matrix()
            applyExifMatrix(matrix, exifOrientation)
            if (spec.rotationDegrees % 360 != 0) {
                matrix.postRotate((spec.rotationDegrees % 360).toFloat())
            }
            if (spec.flipHorizontal || spec.flipVertical) {
                matrix.postScale(
                    if (spec.flipHorizontal) -1f else 1f,
                    if (spec.flipVertical) -1f else 1f,
                )
            }

            val transformed = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (transformed !== raw) raw.recycle()

            val cropped = applyAspectCrop(transformed, spec.cropAspect)
            if (cropped !== transformed) transformed.recycle()

            val baseName = item.displayName.substringBeforeLast('.')
            val fileName = "${baseName}_edit_${System.currentTimeMillis()}.jpg"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/KlearEdited")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                put(MediaStore.MediaColumns.DATE_TAKEN, System.currentTimeMillis())
            }

            val destUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (destUri == null) {
                cropped.recycle()
                return@withContext null
            }

            try {
                resolver.openOutputStream(destUri)?.use { out ->
                    cropped.compress(Bitmap.CompressFormat.JPEG, 94, out)
                }
                resolver.update(
                    destUri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null,
                )
                destUri
            } catch (t: Throwable) {
                runCatching { resolver.delete(destUri, null, null) }
                throw t
            } finally {
                cropped.recycle()
            }
        }.getOrNull()
    }

    private fun applyExifMatrix(matrix: Matrix, orientation: Int) {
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
        }
    }

    private fun applyAspectCrop(bitmap: Bitmap, aspect: CropAspect): Bitmap {
        val targetRatio = aspect.ratio ?: return bitmap
        val w = bitmap.width
        val h = bitmap.height
        val currentRatio = w.toFloat() / h.toFloat()
        val cropW: Int
        val cropH: Int
        if (currentRatio > targetRatio) {
            cropH = h
            cropW = min(w, (h * targetRatio).roundToInt()).coerceAtLeast(1)
        } else {
            cropW = w
            cropH = min(h, (w / targetRatio).roundToInt()).coerceAtLeast(1)
        }
        val x = ((w - cropW) / 2).coerceAtLeast(0)
        val y = ((h - cropH) / 2).coerceAtLeast(0)
        return Bitmap.createBitmap(bitmap, x, y, cropW, cropH)
    }
}
