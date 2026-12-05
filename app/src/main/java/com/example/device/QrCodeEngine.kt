package com.example.device

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.local.HousekeepingZoneEntity
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.security.MessageDigest

data class ParsedQrScan(
    val qrCode: String,
    val zoneId: String? = null,
    val signature: String? = null,
    val isSignedPayload: Boolean = false
)

/**
 * Generates scannable QR code Bitmaps using ZXing and signs wall-mounted location QR payloads
 * with a per-zone verification token to guard against forged or tampered codes.
 */
object QrCodeEngine {

    private const val PAYLOAD_PREFIX = "KVHK"

    fun computeSignature(qrCode: String, zoneId: String, secret: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$PAYLOAD_PREFIX::$qrCode::$zoneId::$secret".toByteArray(Charsets.UTF_8))
        return digest.take(6).joinToString("") { "%02X".format(it) }
    }

    fun buildSignedPayload(zone: HousekeepingZoneEntity): String {
        val sig = computeSignature(zone.qrCode, zone.id, zone.verificationSecret)
        return "$PAYLOAD_PREFIX|${zone.qrCode}|${zone.id}|$sig"
    }

    fun parseRawPayload(raw: String): ParsedQrScan? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("$PAYLOAD_PREFIX|")) {
            val parts = trimmed.split("|")
            if (parts.size >= 4) {
                return ParsedQrScan(
                    qrCode = parts[1].trim().uppercase(),
                    zoneId = parts[2].trim(),
                    signature = parts[3].trim().uppercase(),
                    isSignedPayload = true
                )
            }
        }
        return ParsedQrScan(
            qrCode = trimmed.uppercase(),
            isSignedPayload = false
        )
    }

    fun verifySignatureIfPresent(parsed: ParsedQrScan, zone: HousekeepingZoneEntity): Boolean {
        if (!parsed.isSignedPayload) return true
        val expected = computeSignature(zone.qrCode, zone.id, zone.verificationSecret)
        return parsed.signature.equals(expected, ignoreCase = true)
    }

    fun generateQrBitmap(
        payload: String,
        sizePx: Int = 512,
        highErrorCorrection: Boolean = true,
        margin: Int = 2
    ): Bitmap? {
        return runCatching {
            val hints = mapOf(
                EncodeHintType.MARGIN to margin.coerceIn(1, 4),
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to if (highErrorCorrection) {
                    ErrorCorrectionLevel.H
                } else {
                    ErrorCorrectionLevel.M
                }
            )
            val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val width = matrix.width
            val height = matrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val offset = y * width
                for (x in 0 until width) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, width, 0, 0, width, height)
            }
        }.getOrNull()
    }
}
