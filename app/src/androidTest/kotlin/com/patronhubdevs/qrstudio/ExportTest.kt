package com.patronhubdevs.qrstudio

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.patronhubdevs.qrstudio.export.AndroidLogoLoader
import com.patronhubdevs.qrstudio.export.AndroidQrExporter
import com.patronhubdevs.qrstudio.qr.DotStyle
import com.patronhubdevs.qrstudio.qr.QrDesign
import com.patronhubdevs.qrstudio.qr.QrStyle
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class ExportTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val cleanup = ArrayList<Uri>()

    @After fun tearDown() { cleanup.forEach { ctx.contentResolver.delete(it, null, null) } }

    private fun find(collection: Uri, displayName: String): Uri? {
        ctx.contentResolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.DISPLAY_NAME}=?", arrayOf(displayName), null)?.use { c ->
            if (c.moveToFirst()) return ContentUris.withAppendedId(collection, c.getLong(0))
        }
        return null
    }

    @Test fun savedPng_isReallyInMediaStore_andScansBackToTheSameText() = runBlocking {
        val text = "https://example.com/export-roundtrip"
        val design = QrDesign.create(text, QrStyle(dots = DotStyle.ROUNDED, foreground = 0xFF0B3D91.toInt()))
        val label = AndroidQrExporter(ctx).savePng(design.render(600), "unit test/../name")
        assertTrue(label, label.startsWith("Pictures/PatronHubDevs QR Studio/")); assertFalse(label.contains(".."))
        val uri = find(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, label.substringAfterLast('/'))
        assertNotNull("file not found in MediaStore", uri); cleanup += uri!!
        val bmp = ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
        val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
        val decoded = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bmp.width, bmp.height, px)))).text
        assertEquals(text, decoded)
    }

    @Test fun savedSvg_isInDownloads_isXml_andDoesNotContainThePayload() = runBlocking {
        val svg = QrDesign.create("https://example.com/secret-token-123", QrStyle()).toSvg().svg
        val label = AndroidQrExporter(ctx).saveSvg(svg, "svg-test")
        assertTrue(label.startsWith("Download/PatronHubDevs QR Studio/")); assertTrue(label.endsWith(".svg"))
        val uri = find(MediaStore.Downloads.EXTERNAL_CONTENT_URI, label.substringAfterLast('/'))
        assertNotNull(uri); cleanup += uri!!
        val content = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
        assertTrue(content.startsWith("<?xml")); assertFalse(content.contains("secret-token-123"))
    }

    @Test fun shareCacheIsWipedOnRequest() {
        val dir = File(ctx.cacheDir, AndroidQrExporter.SHARE_DIR).apply { mkdirs() }
        File(dir, "old.png").writeBytes(byteArrayOf(1))
        AndroidQrExporter.clearShareCache(ctx)
        assertFalse(dir.exists())
    }

    @Test fun logoLoader_boundsSize_keepsPng_andRejectsGarbage() = runBlocking {
        val big = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888).also { it.eraseColor(0xFFCC2200.toInt()) }
        val png = File(ctx.cacheDir, "logo-test.png").also { f -> FileOutputStream(f).use { big.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val spec = AndroidLogoLoader(ctx).load(Uri.fromFile(png).toString(), 0.18)
        assertNotNull(spec); assertTrue(spec!!.width <= 256 && spec.height <= 256); assertEquals(0.18, spec.sizeFraction, 1e-9)
        assertTrue(spec.pngBytes!!.isNotEmpty()); assertEquals(0xFFCC2200.toInt(), spec.argb[spec.argb.size / 2])
        val junk = File(ctx.cacheDir, "junk.png").also { it.writeText("not an image") }
        assertNull(AndroidLogoLoader(ctx).load(Uri.fromFile(junk).toString(), 0.18))
        assertNull(AndroidLogoLoader(ctx).load("content://does/not/exist", 0.18))
        png.delete(); junk.delete()
    }
}
