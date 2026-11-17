package com.patronhubdevs.qrstudio.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import com.patronhubdevs.qrstudio.qr.LogoSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Decodes a picked image at a bounded size (so a 50-megapixel photo cannot exhaust memory) and keeps PNG bytes for SVG embedding. */
class AndroidLogoLoader(private val context: Context) : LogoLoader {
    override suspend fun load(uri: String, sizeFraction: Double): LogoSpec? = withContext(Dispatchers.IO) {
        try {
            val source = ImageDecoder.createSource(context.contentResolver, Uri.parse(uri))
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = maxOf(info.size.width, info.size.height)
                if (longest > MAX_SIDE) {
                    val f = MAX_SIDE.toFloat() / longest
                    decoder.setTargetSize((info.size.width * f).toInt().coerceAtLeast(1), (info.size.height * f).toInt().coerceAtLeast(1))
                }
            }
            val argb = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(argb, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            val spec = LogoSpec(bitmap.width, bitmap.height, argb, sizeFraction, png)
            bitmap.recycle()
            spec
        } catch (e: Exception) { // unreadable, unsupported or hostile image
            null
        }
    }

    private companion object { const val MAX_SIDE = 256 }
}
