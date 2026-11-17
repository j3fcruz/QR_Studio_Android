package com.patronhubdevs.qrstudio

import android.Manifest
import androidx.camera.core.CameraSelector
import androidx.camera.core.ForwardingImageProxy
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.testing.TestLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.patronhubdevs.qrstudio.feature.scan.BarcodeAnalyzer
import com.patronhubdevs.qrstudio.feature.scan.newBarcodeScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Needs a device or emulator with a (virtual) back camera; skipped otherwise. */
@RunWith(AndroidJUnit4::class)
class CameraLifecycleTest {
    @get:Rule val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    private class CountingProxy(delegate: ImageProxy, private val onClosed: () -> Unit) : ForwardingImageProxy(delegate) {
        override fun close() { super.close(); onClosed() }
    }

    private fun waitFor(timeoutMs: Long, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(50) }
        return cond()
    }

    @Test fun bindsWithTheLifecycle_unbindsOnDestroy_andClosesEveryFrameExactlyOnce() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val provider = ProcessCameraProvider.getInstance(ctx).get(10, TimeUnit.SECONDS)
        assumeTrue("no back camera on this device", provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        lateinit var owner: TestLifecycleOwner
        instrumentation.runOnMainSync { owner = TestLifecycleOwner(Lifecycle.State.STARTED) }
        val analyzed = AtomicInteger(); val closed = AtomicInteger()
        val analyzer = BarcodeAnalyzer(newBarcodeScanner(), {}, {})
        val executor = Executors.newSingleThreadExecutor()
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        analysis.setAnalyzer(executor) { proxy -> analyzed.incrementAndGet(); analyzer.analyze(CountingProxy(proxy) { closed.incrementAndGet() }) }

        instrumentation.runOnMainSync { provider.unbindAll(); provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, analysis) }
        assertTrue("analysis use case should be bound while the owner is started", provider.isBound(analysis))
        assertTrue("no frames arrived", waitFor(15_000) { analyzed.get() >= 5 })

        instrumentation.runOnMainSync { owner.currentState = Lifecycle.State.DESTROYED }
        assertTrue(waitFor(5_000) { !provider.isBound(analysis) })
        assertFalse("the camera must be released when the lifecycle ends", provider.isBound(analysis))
        assertTrue("in-flight frames should drain", waitFor(5_000) { closed.get() == analyzed.get() })
        assertEquals("every ImageProxy handed to the analyzer must be closed exactly once", analyzed.get(), closed.get())
        analyzer.close(); executor.shutdown()
    }

    @Test fun aDisabledAnalyzerStillClosesFrames() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val provider = ProcessCameraProvider.getInstance(ctx).get(10, TimeUnit.SECONDS)
        assumeTrue(provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        lateinit var owner: TestLifecycleOwner
        instrumentation.runOnMainSync { owner = TestLifecycleOwner(Lifecycle.State.STARTED) }
        val analyzed = AtomicInteger(); val closed = AtomicInteger()
        val analyzer = BarcodeAnalyzer(newBarcodeScanner(), {}, {}).also { it.enabled = false }
        val executor = Executors.newSingleThreadExecutor()
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        analysis.setAnalyzer(executor) { proxy -> analyzed.incrementAndGet(); analyzer.analyze(CountingProxy(proxy) { closed.incrementAndGet() }) }
        instrumentation.runOnMainSync { provider.unbindAll(); provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, analysis) }
        assertTrue(waitFor(15_000) { analyzed.get() >= 5 })
        instrumentation.runOnMainSync { owner.currentState = Lifecycle.State.DESTROYED }
        assertTrue(waitFor(5_000) { closed.get() == analyzed.get() })
        analyzer.close(); executor.shutdown()
    }
}
