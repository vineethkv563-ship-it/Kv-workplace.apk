package com.example.device

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Secure app-private photograph storage for complaint evidence and after-cleaning verification.
 * Uses FileProvider for Camera capture and zero-permission Photo Picker imports.
 */
object PhotoStorageManager {

    private val stampFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    fun createTempCameraCaptureUri(context: Context, prefix: String = "hk"): Pair<Uri, File> {
        val dir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
        val file = File(dir, "${prefix}_${stampFormat.format(Date())}_${UUID.randomUUID().toString().take(6)}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return uri to file
    }

    /**
     * Copies and downscales any picked or captured image URI into private internal storage
     * (`filesDir/housekeeping_photos/`) and returns the absolute local file path.
     */
    fun persistCompressedPhoto(context: Context, sourceUri: Uri, tag: String): String? {
        return runCatching {
            val bytes = context.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
                ?: return null
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val scaled = scaleDownIfNeeded(decoded, maxDimension = 1280)

            val outDir = File(context.filesDir, "housekeeping_photos").apply { mkdirs() }
            val outFile = File(outDir, "${tag}_${stampFormat.format(Date())}_${UUID.randomUUID().toString().take(6)}.jpg")
            FileOutputStream(outFile).use { stream ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 85, stream)
            }
            if (scaled !== decoded) {
                scaled.recycle()
            }
            decoded.recycle()
            outFile.absolutePath
        }.getOrNull()
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longest = maxOf(w, h)
        if (longest <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / longest.toFloat()
        val newW = (w * ratio).toInt().coerceAtLeast(1)
        val newH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }
}
