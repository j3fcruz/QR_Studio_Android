package com.patronhubdevs.qrstudio.export

import com.patronhubdevs.qrstudio.qr.LogoSpec
import com.patronhubdevs.qrstudio.qr.RenderedQr

/** Saves/shares generated codes. Android implementation: [AndroidQrExporter]. Return values are user-visible location labels. */
interface QrExporter {
    /** @throws java.io.IOException when the file cannot be written. */
    suspend fun savePng(image: RenderedQr, baseName: String): String
    suspend fun saveSvg(svg: String, baseName: String): String
    suspend fun sharePng(image: RenderedQr, baseName: String)
}

/** Loads a user-picked image as a centre logo (bounded in size). Returns null if it cannot be decoded. */
interface LogoLoader {
    suspend fun load(uri: String, sizeFraction: Double): LogoSpec?
}
