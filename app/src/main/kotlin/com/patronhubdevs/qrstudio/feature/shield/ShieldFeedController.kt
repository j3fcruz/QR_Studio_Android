package com.patronhubdevs.qrstudio.feature.shield

import android.content.ContentResolver
import android.net.Uri
import com.patronhubdevs.qrstudio.domain.shield.FeedMeta
import com.patronhubdevs.qrstudio.domain.shield.FeedUpdateOutcome
import com.patronhubdevs.qrstudio.domain.shield.ImportOutcome
import com.patronhubdevs.qrstudio.domain.shield.PhishTankFeedUpdater
import com.patronhubdevs.qrstudio.domain.shield.ThreatFeedController
import com.patronhubdevs.qrstudio.domain.shield.ThreatFeedImporter
import com.patronhubdevs.qrstudio.domain.shield.ThreatFeedStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** Connects the on-device threat list to the UI. [updater] is null in the offline build (no downloader exists there); importing a downloaded file works everywhere. */
class ShieldFeedController(
    private val resolver: ContentResolver,
    private val store: ThreatFeedStore,
    private val updater: PhishTankFeedUpdater?,
    private val clock: () -> Long = System::currentTimeMillis,
) : ThreatFeedController {
    override val canDownload: Boolean get() = updater != null
    override suspend fun meta(): FeedMeta? = withContext(Dispatchers.IO) { store.meta() }
    override suspend fun update(force: Boolean): FeedUpdateOutcome =
        updater?.let { withContext(Dispatchers.IO) { it.update(force) } } ?: FeedUpdateOutcome.Failed("Downloading is not available in this build.")

    override suspend fun import(uri: String): ImportOutcome = withContext(Dispatchers.IO) {
        try {
            resolver.openInputStream(Uri.parse(uri))?.use { ThreatFeedImporter.import(it, store, "PhishTank list imported from a file", clock()) } ?: ImportOutcome.Rejected("The file could not be opened.")
        } catch (e: IOException) { ImportOutcome.Rejected("The file could not be read.") } catch (e: SecurityException) { ImportOutcome.Rejected("No permission to read that file.") }
    }

    override suspend fun clear() = withContext(Dispatchers.IO) { store.clear() }
}
