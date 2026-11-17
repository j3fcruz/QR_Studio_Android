package com.patronhubdevs.qrstudio.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel as ZxEc
import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel

object QrMatrixEncoder {
    /** @throws QrTooLargeException if [text] does not fit in any QR version at the requested error correction. */
    fun encode(text: String, ec: ErrorCorrectionLevel): QrMatrix {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to when (ec) {
                ErrorCorrectionLevel.L -> ZxEc.L; ErrorCorrectionLevel.M -> ZxEc.M
                ErrorCorrectionLevel.Q -> ZxEc.Q; ErrorCorrectionLevel.H -> ZxEc.H
            },
            EncodeHintType.MARGIN to 0,
        )
        val bm = try {
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        } catch (e: WriterException) {
            throw QrTooLargeException("This content is too long for a QR code at error-correction level ${ec.name}. Shorten it or lower the level.", e)
        } catch (e: IllegalArgumentException) {
            throw QrTooLargeException("This content cannot be encoded as a QR code.", e)
        }
        val n = bm.width
        val bits = BooleanArray(n * n)
        for (y in 0 until n) for (x in 0 until n) bits[y * n + x] = bm.get(x, y)
        return QrMatrix(n, bits)
    }
}
