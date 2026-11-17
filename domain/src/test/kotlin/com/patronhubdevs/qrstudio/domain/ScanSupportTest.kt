package com.patronhubdevs.qrstudio.domain

import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import com.patronhubdevs.qrstudio.domain.scan.CloseOnce
import com.patronhubdevs.qrstudio.domain.scan.DetectedCode
import com.patronhubdevs.qrstudio.domain.scan.LogSafe
import com.patronhubdevs.qrstudio.domain.scan.ScanDebouncer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanSupportTest {
    private val a = DetectedCode("https://a.example", BarcodeFormat.QR_CODE)
    private val b = DetectedCode("0123456789012", BarcodeFormat.EAN_13)

    @Test fun debouncer_suppressesRepeatsInsideWindowOnly() {
        var now = 1_000L
        val d = ScanDebouncer(windowMs = 2_000) { now }
        assertTrue(d.shouldAccept(a))
        now += 500; assertFalse(d.shouldAccept(a))
        assertTrue("different code is independent", d.shouldAccept(b))
        now += 2_001; assertTrue("window elapsed", d.shouldAccept(a))
    }

    @Test fun debouncer_holdingCameraOnCodeKeepsSuppressing() {
        var now = 0L
        val d = ScanDebouncer(windowMs = 1_000) { now }
        assertTrue(d.shouldAccept(a))
        repeat(20) { now += 400; assertFalse("still in view at t=$now", d.shouldAccept(a)) }
    }

    @Test fun debouncer_reset() {
        val d = ScanDebouncer(windowMs = 60_000) { 5L }
        assertTrue(d.shouldAccept(a)); assertFalse(d.shouldAccept(a)); d.reset(); assertTrue(d.shouldAccept(a))
    }

    @Test fun closeOnce_closesExactlyOnce() {
        var closes = 0
        val c = CloseOnce { closes++ }
        assertFalse(c.isClosed)
        assertTrue(c.close()); assertFalse(c.close()); assertFalse(c.close())
        assertEquals(1, closes); assertTrue(c.isClosed)
    }

    @Test fun closeOnce_isThreadSafe() {
        var closes = 0
        val c = CloseOnce { synchronized(this) { closes++ } }
        val threads = List(16) { Thread { repeat(100) { c.close() } } }
        threads.forEach { it.start() }; threads.forEach { it.join() }
        assertEquals(1, closes)
    }

    @Test fun logDescription_neverContainsPayload() {
        val s = LogSafe.describe("SECRET-PASSWORD-123", BarcodeFormat.QR_CODE)
        assertFalse(s.contains("SECRET")); assertEquals("format=QR_CODE length=19", s)
    }
}
