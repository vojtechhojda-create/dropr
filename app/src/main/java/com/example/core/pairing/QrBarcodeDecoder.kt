package com.example.core.pairing

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer

/**
 * Thread-safe ZXing core QR code decoder helper.
 * Designed for low-latency live CameraX ImageAnalysis Y-plane frames and unit-testable LuminanceSources.
 */
class QrBarcodeDecoder {

    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
            )
        )
    }

    /**
     * Decodes a QR code directly from a CameraX YUV_420_888 Y-plane buffer.
     * Safely handles rowStride padding without risking IndexOutOfBoundsException.
     */
    fun decodeYuvPlane(
        yBytes: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int,
    ): String? {
        if (width <= 0 || height <= 0 || yBytes.isEmpty()) return null
        val tightBuffer = if (rowStride == width && yBytes.size >= width * height) {
            yBytes
        } else {
            val out = ByteArray(width * height)
            for (row in 0 until height) {
                val srcOffset = row * rowStride
                if (srcOffset >= yBytes.size) break
                val copyLen = minOf(width, yBytes.size - srcOffset)
                System.arraycopy(yBytes, srcOffset, out, row * width, copyLen)
            }
            out
        }
        val source = PlanarYUVLuminanceSource(
            tightBuffer,
            width,
            height,
            0,
            0,
            width,
            height,
            false,
        )
        return decodeLuminance(source)
    }

    /** Decodes any ZXing LuminanceSource for QR codes (supports standard, low-contrast, and inverted/dark-mode codes). */
    fun decodeLuminance(source: LuminanceSource): String? {
        tryDecode(BinaryBitmap(HybridBinarizer(source)))?.let { return it }
        tryDecode(BinaryBitmap(GlobalHistogramBinarizer(source)))?.let { return it }
        if (source.isCropSupported) {
            runCatching { source.invert() }.getOrNull()?.let { inverted ->
                tryDecode(BinaryBitmap(HybridBinarizer(inverted)))?.let { return it }
            }
        }
        return null
    }

    private fun tryDecode(bitmap: BinaryBitmap): String? = try {
        reader.decodeWithState(bitmap)?.text?.takeIf { it.isNotBlank() }
    } catch (_: NotFoundException) {
        null
    } catch (_: Exception) {
        null
    } finally {
        reader.reset()
    }
}
