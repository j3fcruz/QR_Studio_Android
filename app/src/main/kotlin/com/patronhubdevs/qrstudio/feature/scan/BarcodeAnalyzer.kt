package com.patronhubdevs.qrstudio.feature.scan

import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import com.patronhubdevs.qrstudio.domain.scan.CloseOnce
import com.patronhubdevs.qrstudio.domain.scan.DetectedCode
import java.util.concurrent.atomic.AtomicBoolean

internal fun Barcode.toDetectedCode(): DetectedCode? {
    val value = rawValue ?: return null // binary-only payloads without a text form are not supported
    return DetectedCode(value, format.toDomainFormat())
}

internal fun Int.toDomainFormat(): BarcodeFormat = when (this) {
    Barcode.FORMAT_QR_CODE -> BarcodeFormat.QR_CODE
    Barcode.FORMAT_AZTEC -> BarcodeFormat.AZTEC
    Barcode.FORMAT_DATA_MATRIX -> BarcodeFormat.DATA_MATRIX
    Barcode.FORMAT_PDF417 -> BarcodeFormat.PDF_417
    Barcode.FORMAT_CODE_128 -> BarcodeFormat.CODE_128
    Barcode.FORMAT_CODE_39 -> BarcodeFormat.CODE_39
    Barcode.FORMAT_CODE_93 -> BarcodeFormat.CODE_93
    Barcode.FORMAT_CODABAR -> BarcodeFormat.CODABAR
    Barcode.FORMAT_EAN_13 -> BarcodeFormat.EAN_13
    Barcode.FORMAT_EAN_8 -> BarcodeFormat.EAN_8
    Barcode.FORMAT_UPC_A -> BarcodeFormat.UPC_A
    Barcode.FORMAT_UPC_E -> BarcodeFormat.UPC_E
    Barcode.FORMAT_ITF -> BarcodeFormat.ITF
    else -> BarcodeFormat.UNKNOWN
}

internal fun newBarcodeScanner(): BarcodeScanner =
    BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS).build())

/**
 * CameraX analyzer.
 *
 * Lifecycle rules this class enforces:
 *  - EVERY frame's [ImageProxy] is closed exactly once ([CloseOnce]) on every path: success, failure, exception, disabled, no image.
 *    An unclosed proxy stalls the camera pipeline.
 *  - Backpressure: the ImageAnalysis use case is built with STRATEGY_KEEP_ONLY_LATEST, so frames arriving while ML Kit is busy
 *    are dropped by CameraX instead of queueing. [inFlight] is a second guard so we never run two detections concurrently.
 *  - Results are delivered on the main thread (ML Kit's default task executor).
 */
class BarcodeAnalyzer(
    private val scanner: BarcodeScanner,
    private val onResult: (List<DetectedCode>) -> Unit,
    private val onError: (Throwable) -> Unit,
) : ImageAnalysis.Analyzer {
    @Volatile var enabled: Boolean = true
    private val inFlight = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val lease = CloseOnce { imageProxy.close() }
        val media = imageProxy.image
        if (closed.get() || !enabled || media == null || !inFlight.compareAndSet(false, true)) {
            lease.close(); return
        }
        try {
            val input = InputImage.fromMediaImage(media, imageProxy.imageInfo.rotationDegrees)
            scanner.process(input)
                .addOnSuccessListener { barcodes ->
                    val codes = barcodes.mapNotNull { it.toDetectedCode() }
                    if (codes.isNotEmpty() && !closed.get()) onResult(codes)
                }
                .addOnFailureListener { onError(it) }
                .addOnCompleteListener { inFlight.set(false); lease.close() }
        } catch (t: Throwable) {
            inFlight.set(false); lease.close(); onError(t)
        }
    }

    fun close() {
        if (closed.compareAndSet(false, true)) scanner.close()
    }
}
