package com.patronhubdevs.qrstudio.domain.shield

import com.patronhubdevs.qrstudio.domain.crypto.ContentProtector

/**
 * Credentials (Web Risk key, proxy token, PhishTank key) are only ever stored as encrypted tokens bound to their field name.
 * A stored value that is not a valid token for that field (plaintext, tampered, wrong field, lost key) reads as "" and is never returned as a credential.
 */
object CredentialCodec {
    fun encode(plain: String, field: String, protector: ContentProtector): String = if (plain.isEmpty()) "" else protector.protect(plain, "shield:$field")
    fun decode(stored: String?, field: String, protector: ContentProtector): String = if (stored.isNullOrEmpty()) "" else protector.unprotect(stored, "shield:$field") ?: ""
}

/** Everything the UI needs from the on-device threat list, independent of how it is downloaded or stored. */
interface ThreatFeedController {
    /** True only in the online build (a downloader exists). Importing a downloaded file works in every build. */
    val canDownload: Boolean
    suspend fun meta(): FeedMeta?
    suspend fun update(force: Boolean): FeedUpdateOutcome
    suspend fun import(uri: String): ImportOutcome
    suspend fun clear()
}
