package com.patronhubdevs.qrstudio.qr

/** A fully laid-out QR code: render it, export it as SVG, and verify that it still reads back. */
class QrDesign private constructor(val text: String, val matrix: QrMatrix, val style: QrStyle, val layout: QrLayout) {
    fun render(targetPx: Int): RenderedQr = QrRenderer.render(layout, style, targetPx)
    fun toSvg(sizePx: Int = 1024): SvgResult = SvgExporter.export(layout, style, sizePx)
    fun verify(): ReadabilityReport = ReadabilityVerifier.verify(layout, style, text)

    companion object {
        /** @throws QrTooLargeException when [text] cannot fit at the style's error-correction level. */
        fun create(text: String, style: QrStyle): QrDesign {
            val matrix = QrMatrixEncoder.encode(text, style.errorCorrection)
            return QrDesign(text, matrix, style, QrLayoutBuilder.build(matrix, style))
        }
    }
}
