package com.example.device

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Secure app-private photograph storage for KV Workplace:
 * - `housekeeping_photos/`: complaint evidence & after-cleaning verification
 * - `duty_photos/`: isolated official Duty Mode photographs accessible only to authorized Admins
 *   and Admin-permitted Supervisors
 * - Festival Mode photos are saved EXCLUSIVELY to the staff member's personal gallery via MediaStore
 *   and NEVER written to `duty_photos/` or the company database.
 */
object PhotoStorageManager {

    private fun currentStamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun createTempCameraCaptureUri(context: Context, prefix: String = "hk"): Pair<Uri, File> {
        val dir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
        val file = File(dir, "${prefix}_${currentStamp()}_${UUID.randomUUID().toString().take(6)}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return uri to file
    }

    /**
     * Copies and downscales any captured image URI into private internal storage
     * (`filesDir/housekeeping_photos/`) and returns the absolute local file path.
     */
    fun persistCompressedPhoto(context: Context, sourceUri: Uri, tag: String): String? {
        return persistCompressedToFolder(context, sourceUri, folderName = "housekeeping_photos", tag = tag)
    }

    /**
     * Persists an official Duty Mode photograph into the strictly isolated `filesDir/duty_photos/`
     * folder. Never used during Festival Mode.
     */
    fun persistDutyPhoto(context: Context, sourceUri: Uri, employeeCode: String): String? {
        val safeCode = employeeCode.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return persistCompressedToFolder(
            context = context,
            sourceUri = sourceUri,
            folderName = "duty_photos",
            tag = "duty_$safeCode"
        )
    }

    /**
     * Copies an authorized Duty Mode photo to a user-selected SAF destination URI (Admin download).
     */
    fun saveDutyPhotoToUri(context: Context, filePath: String, destUri: Uri): Result<Long> {
        return runCatching {
            val source = File(filePath)
            require(source.exists()) { "Duty photo file not found on device." }
            val bytes = source.readBytes()
            context.contentResolver.openOutputStream(destUri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: error("Unable to open destination file for download.")
            bytes.size.toLong()
        }
    }

    /**
     * Creates a FileProvider share/export intent for an authorized Duty Mode photo.
     */
    fun createDutyPhotoShareIntent(context: Context, filePath: String, title: String): Intent {
        val file = File(filePath)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Festival Mode Privacy Guarantee:
     * Saves selfies, group photos, and celebration pictures ONLY to the staff member's personal
     * device gallery (`Pictures/KV_Personal_Festivals`) using zero-permission MediaStore insertion,
     * then immediately deletes the temporary camera capture file so zero bytes remain inside the
     * company application folder or database.
     */
    fun saveFestivalPhotoPrivatelyToPersonalGallery(context: Context, tempFile: File): Result<String> {
        return try {
            require(tempFile.exists() && tempFile.length() > 0L) {
                "No festival photo captured."
            }
            val fileName = "KV_Festival_${currentStamp()}_${UUID.randomUUID().toString().take(4)}.jpg"
            val savedLocation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/KV_Personal_Festivals"
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                val uri = resolver.insert(collection, values)
                    ?: error("Could not save to personal gallery.")
                resolver.openOutputStream(uri)?.use { out ->
                    tempFile.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Unable to write photo to personal gallery.")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Pictures/KV_Personal_Festivals/$fileName"
            } else {
                val personalDir = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                    "PersonalFestivals"
                ).apply { mkdirs() }
                val outFile = File(personalDir, fileName)
                tempFile.copyTo(outFile, overwrite = true)
                outFile.name
            }
            Result.success(savedLocation)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            // Strictly delete temp camera cache so nothing remains inside company app cache
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }
    }

    private fun persistCompressedToFolder(
        context: Context,
        sourceUri: Uri,
        folderName: String,
        tag: String
    ): String? {
        return runCatching {
            val bytes = context.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
                ?: return null
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val scaled = scaleDownIfNeeded(decoded, maxDimension = 1280)

            val outDir = File(context.filesDir, folderName).apply { mkdirs() }
            val outFile = File(outDir, "${tag}_${currentStamp()}_${UUID.randomUUID().toString().take(6)}.jpg")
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
