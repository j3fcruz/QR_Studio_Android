package com.patronhubdevs.qrstudio.feature.scan

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.patronhubdevs.qrstudio.domain.scan.DetectedCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MlKitGalleryDecoder(private val context: Context) : GalleryDecoder {
    override suspend fun decode(uri: String): List<DetectedCode> {
        val bitmap = withContext(Dispatchers.IO) {
            val source = ImageDecoder.createSource(context.contentResolver, Uri.parse(uri))
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                // Bound memory for huge photos while keeping enough resolution for small codes.
                val longest = maxOf(info.size.width, info.size.height)
                if (longest > MAX_SIDE) {
                    val f = MAX_SIDE.toFloat() / longest
                    decoder.setTargetSize((info.size.width * f).toInt().coerceAtLeast(1), (info.size.height * f).toInt().coerceAtLeast(1))
                }
            }
        }
        val scanner = newBarcodeScanner()
        return try {
            suspendCancellableCoroutine { cont ->
                scanner.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { cont.resume(it.mapNotNull { b -> b.toDetectedCode() }) }
                    .addOnFailureListener { cont.resumeWithException(it) }
            }
        } finally {
            scanner.close(); bitmap.recycle()
        }
    }

    private companion object { const val MAX_SIDE = 2048 }
}
