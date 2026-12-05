package com.example.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

object CloudMediaCategory {
    const val DUTY_PHOTO = "DUTY_PHOTO"
    const val COMPLAINT_BEFORE = "COMPLAINT_BEFORE"
    const val COMPLAINT_AFTER = "COMPLAINT_AFTER"
    const val INSPECTION_PHOTO = "INSPECTION_PHOTO"

    fun normalize(raw: String): String = when (raw.trim().uppercase(Locale.US)) {
        DUTY_PHOTO, COMPLAINT_BEFORE, COMPLAINT_AFTER, INSPECTION_PHOTO -> raw.trim().uppercase(Locale.US)
        else -> DUTY_PHOTO
    }
}

/**
 * Pure Kotlin codec & validation utilities for real company-isolated cloud photo media.
 * Tested directly in JVM unit tests without requiring Android framework mocks.
 */
object CloudPhotoCodec {
    const val MAX_IMAGE_BYTES = 650_000
    const val MAX_BASE64_LENGTH = 900_000

    fun computeDeterministicMediaId(companyId: String, imageBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(CloudSyncMapper.sanitizeFirestoreId(companyId).toByteArray(Charsets.UTF_8))
        digest.update(":".toByteArray(Charsets.UTF_8))
        digest.update(imageBytes)
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        return "img-${hex.take(36)}"
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun encodeImageBytes(bytes: ByteArray): Result<String> {
        if (bytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Image byte array is empty."))
        }
        if (bytes.size > MAX_IMAGE_BYTES) {
            return Result.failure(
                IllegalArgumentException("Compressed image (${bytes.size} bytes) exceeds cloud storage limit ($MAX_IMAGE_BYTES bytes).")
            )
        }
        val encoded = Base64.encode(bytes)
        if (encoded.length < 16 || encoded.length > MAX_BASE64_LENGTH) {
            return Result.failure(IllegalArgumentException("Encoded image payload outside allowed size bounds."))
        }
        return Result.success(encoded)
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun decodeImageBytes(base64Payload: String): Result<ByteArray> {
        val cleaned = base64Payload.trim()
        if (cleaned.length < 16 || cleaned.length > 920_000) {
            return Result.failure(IllegalArgumentException("Invalid encoded media payload length."))
        }
        return runCatching {
            val decoded = Base64.decode(cleaned)
            require(decoded.isNotEmpty()) { "Decoded media bytes are empty." }
            decoded
        }
    }

    fun buildMediaDocumentPayload(
        mediaId: String,
        companyId: String,
        category: String,
        mimeType: String,
        imageBase64: String,
        sizeBytes: Int,
        employeeCode: String,
        employeeName: String,
        floorName: String,
        uploadedByUid: String,
    ): Map<String, Any> = mapOf(
        "mediaId" to CloudSyncMapper.sanitizeFirestoreId(mediaId, "img-photo"),
        "companyId" to CloudSyncMapper.sanitizeFirestoreId(companyId),
        "category" to CloudMediaCategory.normalize(category),
        "mimeType" to when (mimeType.lowercase(Locale.US)) {
            "image/png", "image/webp" -> mimeType.lowercase(Locale.US)
            else -> "image/jpeg"
        },
        "imageBase64" to imageBase64,
        "sizeBytes" to sizeBytes.coerceIn(1, 700_000),
        "employeeCode" to employeeCode.trim().ifBlank { "STAFF" }.take(60),
        "employeeName" to employeeName.trim().ifBlank { "Staff Member" }.take(120),
        "floorName" to floorName.trim().take(80),
        "uploadedByUid" to uploadedByUid.trim().take(128),
    )
}

/**
 * Real cloud image storage & cross-device local cache service backed by the company-isolated
 * `/companies/{companyId}/media/{mediaId}` collection in the named Firestore database.
 *
 * - Compresses local camera/gallery images adaptively into compact JPEG payloads (<= 600 KB)
 * - Uploads actual image bytes to Firestore so photos survive logout, app restart, and device switches
 * - Downloads and caches images into `filesDir/cloud_media/` on Supervisor & Admin devices so all
 *   existing Coil / AsyncImage viewers render the real uploaded photo automatically.
 */
class CloudPhotoMediaService(
    private val context: Context,
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        context = context.applicationContext,
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
    )

    private val cacheDir: File
        get() = File(context.filesDir, "cloud_media").apply { if (!exists()) mkdirs() }

    fun localCacheFile(companyId: String, mediaId: String): File {
        val safeComp = CloudSyncMapper.sanitizeFirestoreId(companyId)
        val safeMedia = CloudSyncMapper.sanitizeFirestoreId(mediaId, "img-unknown")
        return File(cacheDir, "${safeComp}_${safeMedia}.jpg")
    }

    /**
     * Compresses [localFilePath] and uploads the actual image bytes to
     * `/companies/{companyId}/media/{mediaId}`. Returns the cloud `mediaId`.
     */
    suspend fun uploadLocalPhoto(
        companyId: String,
        localFilePath: String,
        category: String,
        employeeCode: String,
        employeeName: String,
        floorName: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(companyId)
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("Cloud sign-in required to upload photo."))
        }
        val sourceFile = File(localFilePath)
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            return@withContext Result.failure(IllegalArgumentException("Local photo file does not exist."))
        }

        val compressedBytes = compressPhotoToJpeg(sourceFile)
            ?: return@withContext Result.failure(IllegalStateException("Unable to compress photo for cloud upload."))

        val base64 = CloudPhotoCodec.encodeImageBytes(compressedBytes)
            .getOrElse { return@withContext Result.failure(it) }

        val mediaId = CloudPhotoCodec.computeDeterministicMediaId(cleanCompanyId, compressedBytes)
        val mediaRef = db.collection("companies")
            .document(cleanCompanyId)
            .collection("media")
            .document(mediaId)

        try {
            // Avoid re-uploading immutable identical media if already stored in cloud
            val existing = runCatching { mediaRef.get().await() }.getOrNull()
            if (existing == null || !existing.exists()) {
                val payload = CloudPhotoCodec.buildMediaDocumentPayload(
                    mediaId = mediaId,
                    companyId = cleanCompanyId,
                    category = category,
                    mimeType = "image/jpeg",
                    imageBase64 = base64,
                    sizeBytes = compressedBytes.size,
                    employeeCode = employeeCode,
                    employeeName = employeeName,
                    floorName = floorName,
                    uploadedByUid = uid,
                ) + mapOf(
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                mediaRef.set(payload).await()
            }

            // Mirror to local cloud_media cache as well so restarts never lose it
            val cached = localCacheFile(cleanCompanyId, mediaId)
            if (!cached.exists() || cached.length() <= 0L) {
                runCatching { cached.writeBytes(compressedBytes) }
            }

            Result.success(mediaId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, mediaRef.path)
            Log.w(TAG, "Cloud photo upload failed for $mediaId", e)
            Result.failure(e)
        }
    }

    /**
     * Ensures [mediaId] is available on the local device filesystem.
     * Returns an existing valid [existingLocalPath] immediately, otherwise checks `cloud_media/`
     * cache, and if missing fetches the actual image bytes from `/companies/{companyId}/media/{mediaId}`.
     */
    suspend fun ensureLocalCachedPhoto(
        companyId: String,
        mediaId: String,
        existingLocalPath: String? = null,
    ): String? = withContext(Dispatchers.IO) {
        if (!existingLocalPath.isNullOrBlank()) {
            val existingFile = File(existingLocalPath)
            if (existingFile.exists() && existingFile.length() > 0L) {
                return@withContext existingFile.absolutePath
            }
        }
        val cleanMediaId = CloudSyncMapper.sanitizeFirestoreId(mediaId, fallback = "")
        if (cleanMediaId.isBlank()) return@withContext existingLocalPath

        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(companyId)
        val targetFile = localCacheFile(cleanCompanyId, cleanMediaId)
        if (targetFile.exists() && targetFile.length() > 0L) {
            return@withContext targetFile.absolutePath
        }

        if (auth.currentUser?.uid.isNullOrBlank()) {
            return@withContext existingLocalPath
        }

        val mediaRef = db.collection("companies")
            .document(cleanCompanyId)
            .collection("media")
            .document(cleanMediaId)

        try {
            val snap = mediaRef.get().await()
            if (!snap.exists()) return@withContext existingLocalPath
            val base64 = snap.getString("imageBase64").orEmpty()
            val bytes = CloudPhotoCodec.decodeImageBytes(base64).getOrNull() ?: return@withContext existingLocalPath
            targetFile.writeBytes(bytes)
            targetFile.absolutePath
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, mediaRef.path)
            Log.w(TAG, "Cloud photo download failed for $cleanMediaId: ${e.message}")
            existingLocalPath
        }
    }

    private fun compressPhotoToJpeg(file: File): ByteArray? {
        val rawBytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (rawBytes.isEmpty()) return null

        // Attempt Android Bitmap downscale + adaptive JPEG compression
        val bitmapBytes = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) return@runCatching null

            var sampleSize = 1
            val maxDim = 1024
            while ((width / sampleSize) > maxDim || (height / sampleSize) > maxDim) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: return@runCatching null

            try {
                val qualities = intArrayOf(75, 62, 50, 38)
                for (q in qualities) {
                    val out = ByteArrayOutputStream()
                    decoded.compress(Bitmap.CompressFormat.JPEG, q, out)
                    val candidate = out.toByteArray()
                    if (candidate.size <= 600_000) {
                        return@runCatching candidate
                    }
                }
                // Extra scale-down pass if still above 600 KB
                val scaledW = (decoded.width / 2).coerceAtLeast(320)
                val scaledH = (decoded.height / 2).coerceAtLeast(240)
                val scaled = Bitmap.createScaledBitmap(decoded, scaledW, scaledH, true)
                try {
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 55, out)
                    out.toByteArray().takeIf { it.size <= CloudPhotoCodec.MAX_IMAGE_BYTES }
                } finally {
                    if (scaled !== decoded) scaled.recycle()
                }
            } finally {
                decoded.recycle()
            }
        }.getOrNull()

        if (bitmapBytes != null && bitmapBytes.isNotEmpty() && bitmapBytes.size <= CloudPhotoCodec.MAX_IMAGE_BYTES) {
            return bitmapBytes
        }

        // Fallback if file is already compact raw JPEG/PNG bytes (e.g., synthetic test image)
        return rawBytes.takeIf { it.size <= CloudPhotoCodec.MAX_IMAGE_BYTES }
    }

    companion object {
        private const val TAG = "CloudPhotoMediaService"
    }
}
