package com.patronhubdevs.qrstudio.domain.payload

/** Conservative limit on how much of the symbol a centre logo may cover, per error-correction level. */
object ErrorCorrectionCapacity {
    /**
     * Maximum fraction of the code's AREA a logo (including its clear padding) may cover.
     * Deliberately well below the nominal recovery percentage because the loss is concentrated, not random,
     * and because real-world scanners have less margin than a lab decoder.
     */
    fun maxLogoAreaFraction(level: ErrorCorrectionLevel): Double = when (level) {
        ErrorCorrectionLevel.L -> 0.0
        ErrorCorrectionLevel.M -> 0.03
        ErrorCorrectionLevel.Q -> 0.06
        ErrorCorrectionLevel.H -> 0.10
    }
}
