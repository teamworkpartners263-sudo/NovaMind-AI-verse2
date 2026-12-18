package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import kotlin.math.max

private const val TAG = "ImageUtils"
private const val CAMERA_DIR_NAME = "camera_photos"
private const val MAX_IMAGE_DIMENSION = 1600

/**
 * Creates a temporary FileProvider URI in app cache for full-resolution camera capture.
 */
fun createTempCameraImageUri(context: Context): Uri {
    val photoDir = File(context.cacheDir, CAMERA_DIR_NAME).apply { mkdirs() }
    val photoFile = File.createTempFile("math_problem_", ".jpg", photoDir)
    return FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        photoFile,
    )
}

/**
 * Safely decodes, downsamples, and EXIF-rotates an image URI into a Bitmap well below
 * the 20MB inline multimodal payload limit.
 */
fun loadOrientedBitmap(context: Context, uri: Uri): Bitmap? {
    return try {
        val resolver = context.contentResolver

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: return null

        val maxSide = max(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (maxSide / sampleSize > MAX_IMAGE_DIMENSION) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: return null

        val rotationDegrees = resolver.openInputStream(uri)?.use { stream ->
            readExifRotation(stream)
        } ?: 0f

        val rotated = if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            val result = Bitmap.createBitmap(
                decoded,
                0,
                0,
                decoded.width,
                decoded.height,
                matrix,
                true,
            )
            if (result !== decoded) decoded.recycle()
            result
        } else {
            decoded
        }

        // Final exact scale down if slightly above MAX_IMAGE_DIMENSION after sampling.
        val currentMax = max(rotated.width, rotated.height)
        if (currentMax > MAX_IMAGE_DIMENSION) {
            val scale = MAX_IMAGE_DIMENSION.toFloat() / currentMax.toFloat()
            val targetW = (rotated.width * scale).toInt().coerceAtLeast(1)
            val targetH = (rotated.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(rotated, targetW, targetH, true)
            if (scaled !== rotated) rotated.recycle()
            scaled
        } else {
            rotated
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to decode image from URI: $uri", e)
        null
    }
}

private fun readExifRotation(inputStream: java.io.InputStream): Float {
    return try {
        val exif = ExifInterface(inputStream)
        when (
            exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        ) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    } catch (_: Exception) {
        0f
    }
}
