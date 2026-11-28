package com.patronhubdevs.qrstudio.feature.common

import com.patronhubdevs.qrstudio.domain.shield.ThreatAssessment

/**
 * What the scan and library sheets may ask of QR Shield: a quick, offline, local verdict for an address (heuristics plus the stored threat list,
 * never the network), a request to open the full report, and the user's override setting for blocked links.
 */
class ShieldBridge(val quickAssess: (String) -> ThreatAssessment, val inspect: (String) -> Unit, val allowOverrideDangerous: Boolean)
