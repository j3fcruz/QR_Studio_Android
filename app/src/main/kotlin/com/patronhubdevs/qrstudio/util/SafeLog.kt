package com.patronhubdevs.qrstudio.util

import android.util.Log
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import com.patronhubdevs.qrstudio.domain.scan.LogSafe

/**
 * The only logging entry point. Scanned or generated content (which may hold passwords, tokens or personal data)
 * must never reach logcat, so callers describe events with [event] key=value pairs and use [LogSafe] for payloads.
 */
object SafeLog {
    private const val TAG = "QrStudio"

    fun event(name: String, vararg fields: Pair<String, Any?>) {
        Log.i(TAG, buildString { append("event=").append(name); fields.forEach { (k, v) -> append(' ').append(k).append('=').append(v) } })
    }

    fun payload(name: String, raw: String, format: BarcodeFormat) = Log.i(TAG, "event=$name ${LogSafe.describe(raw, format)}")

    /** Logs the exception class only: messages can echo content. */
    fun error(name: String, t: Throwable) = Log.w(TAG, "event=$name error=${t.javaClass.simpleName}")
}
