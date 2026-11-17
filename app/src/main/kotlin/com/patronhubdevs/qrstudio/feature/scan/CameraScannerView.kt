package com.patronhubdevs.qrstudio.feature.scan

import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.patronhubdevs.qrstudio.domain.scan.DetectedCode
import com.patronhubdevs.qrstudio.util.SafeLog
import java.util.concurrent.Executors

/**
 * Live camera preview + barcode analysis, bound to the current lifecycle owner.
 *
 * Resource rules: the camera is bound on enter and unbound on dispose (leaving composition, or the owner being destroyed);
 * the analysis executor is shut down; the ML Kit scanner is closed. Autofocus is CameraX's default continuous AF;
 * tap-to-focus, zoom and torch are layered on top. Frames are analysed with KEEP_ONLY_LATEST backpressure (see [BarcodeAnalyzer]).
 */
@Composable
fun CameraScannerView(
    scanningEnabled: Boolean,
    torchOn: Boolean,
    zoomLinear: Float,
    onCodes: (List<DetectedCode>) -> Unit,
    onCameraReady: (hasFlash: Boolean) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    var camera by remember { mutableStateOf<Camera?>(null) }

    val latestOnCodes by rememberUpdatedState(onCodes)
    val latestOnReady by rememberUpdatedState(onCameraReady)
    val latestOnError by rememberUpdatedState(onError)
    val analyzer = remember {
        BarcodeAnalyzer(
            scanner = newBarcodeScanner(),
            onResult = { latestOnCodes(it) },
            onError = { SafeLog.error("analyze", it); latestOnError("Scanning hit a problem. Try again.") },
        )
    }
    SideEffect { analyzer.enabled = scanningEnabled }

    DisposableEffect(lifecycleOwner) {
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        providerFuture.addListener({
            try {
                val p = providerFuture.get()
                provider = p
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                            .build(),
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { it.setAnalyzer(analysisExecutor, analyzer) }
                p.unbindAll()
                val bound = p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                camera = bound
                latestOnReady(bound.cameraInfo.hasFlashUnit())
            } catch (e: Exception) {
                SafeLog.error("bind_camera", e)
                latestOnError("The camera could not be started.")
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            analyzer.enabled = false
            provider?.unbindAll()
            camera = null
            analysisExecutor.shutdown()
        }
    }
    DisposableEffect(Unit) { onDispose { analyzer.close() } }

    LaunchedEffect(camera, torchOn) {
        camera?.let { if (it.cameraInfo.hasFlashUnit()) it.cameraControl.enableTorch(torchOn) }
    }
    LaunchedEffect(camera, zoomLinear) { camera?.cameraControl?.setLinearZoom(zoomLinear.coerceIn(0f, 1f)) }

    Box(modifier.semantics { contentDescription = "Camera viewfinder. Point the camera at a QR code or barcode." }) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        // Tap to focus: an overlay so Compose receives the gesture, converted to PreviewView coordinates.
        Box(
            Modifier.fillMaxSize().pointerInput(camera) {
                detectTapGestures { offset ->
                    camera?.let { cam ->
                        val point = previewView.meteringPointFactory.createPoint(offset.x, offset.y)
                        cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
                    }
                }
            },
        )
    }
}
