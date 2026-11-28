package com.patronhubdevs.qrstudio.feature.shield

import android.content.ContentResolver
import android.net.Uri
import com.patronhubdevs.qrstudio.domain.shield.DomainBlocklistController
import com.patronhubdevs.qrstudio.domain.shield.DomainBlocklistImportOutcome
import com.patronhubdevs.qrstudio.domain.shield.DomainBlocklistImporter
import com.patronhubdevs.qrstudio.domain.shield.DomainBlocklistMeta
import com.patronhubdevs.qrstudio.domain.shield.DomainBlocklistStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** Connects the on-device domain blocklist to the UI. Import only; there is no downloader, so nothing here touches the network. */
class ShieldDomainBlocklistController(
    private val resolver: ContentResolver,
    private val store: DomainBlocklistStore,
) : DomainBlocklistController {
    override suspend fun meta(): DomainBlocklistMeta? = withContext(Dispatchers.IO) { store.meta() }

    override suspend fun import(uri: String): DomainBlocklistImportOutcome = withContext(Dispatchers.IO) {
        try {
            resolver.openInputStream(Uri.parse(uri))?.use { DomainBlocklistImporter.import(it, store) }
                ?: DomainBlocklistImportOutcome.Rejected("The file could not be opened.")
        } catch (e: IOException) { DomainBlocklistImportOutcome.Rejected("The file could not be read.") }
        catch (e: SecurityException) { DomainBlocklistImportOutcome.Rejected("No permission to read that file.") }
    }

    override suspend fun clear() = withContext(Dispatchers.IO) { store.clear() }
}
