package com.patronhubdevs.qrstudio.feature.scan

enum class CameraPermissionState { NEEDS_REQUEST, GRANTED, DENIED_CAN_ASK_AGAIN, DENIED_PERMANENTLY }

/**
 * Maps Android's three permission signals to one UI state.
 * Android reports "should show rationale = false" both before the first request and after "don't ask again",
 * so whether we have asked before is needed to tell them apart.
 */
fun resolveCameraPermission(granted: Boolean, requestedBefore: Boolean, shouldShowRationale: Boolean): CameraPermissionState = when {
    granted -> CameraPermissionState.GRANTED
    !requestedBefore -> CameraPermissionState.NEEDS_REQUEST
    shouldShowRationale -> CameraPermissionState.DENIED_CAN_ASK_AGAIN
    else -> CameraPermissionState.DENIED_PERMANENTLY
}
