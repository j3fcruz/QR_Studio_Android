package com.patronhubdevs.qrstudio.fakes

import com.patronhubdevs.qrstudio.domain.shield.EngineKind
import com.patronhubdevs.qrstudio.domain.shield.EngineResult
import com.patronhubdevs.qrstudio.domain.shield.FeedMeta
import com.patronhubdevs.qrstudio.domain.shield.FeedUpdateOutcome
import com.patronhubdevs.qrstudio.domain.shield.ImportOutcome
import com.patronhubdevs.qrstudio.domain.shield.NormalizedUrl
import com.patronhubdevs.qrstudio.domain.shield.Outcome
import com.patronhubdevs.qrstudio.domain.shield.ShieldSettings
import com.patronhubdevs.qrstudio.domain.shield.ShieldSettingsRepository
import com.patronhubdevs.qrstudio.domain.shield.ThreatEngine
import com.patronhubdevs.qrstudio.domain.shield.ThreatFeedController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeShieldSettings(initial: ShieldSettings = ShieldSettings()) : ShieldSettingsRepository {
    private val f = MutableStateFlow(initial)
    override val settings: Flow<ShieldSettings> = f
    var failWith: Exception? = null
    val current get() = f.value
    override suspend fun update(transform: (ShieldSettings) -> ShieldSettings) { failWith?.let { throw it }; f.value = transform(f.value) }
}

class FakeFeedController(override var canDownload: Boolean = true) : ThreatFeedController {
    var meta: FeedMeta? = null
    var updateResult: FeedUpdateOutcome = FeedUpdateOutcome.Updated(42)
    var importResult: ImportOutcome = ImportOutcome.Imported(7)
    val updates = ArrayList<Boolean>(); val imports = ArrayList<String>()
    override suspend fun meta() = meta
    override suspend fun update(force: Boolean): FeedUpdateOutcome { updates += force; (updateResult as? FeedUpdateOutcome.Updated)?.let { meta = FeedMeta(it.entries, 1_000_000L, "PhishTank", null) }; return updateResult }
    override suspend fun import(uri: String): ImportOutcome { imports += uri; (importResult as? ImportOutcome.Imported)?.let { meta = FeedMeta(it.entries, 1_000_000L, "imported", null) }; return importResult }
    override suspend fun clear() { meta = null }
}

class CountingEngine(override val id: String, override val kind: EngineKind, override val requiresNetwork: Boolean, private val outcome: Outcome = Outcome.NOTHING_FOUND, private val boom: Boolean = false) : ThreatEngine {
    override val name = "Counting $id"
    var calls = 0
    override suspend fun analyze(url: NormalizedUrl): EngineResult {
        calls++; if (boom) throw IllegalStateException("secret-token-xyz")
        return EngineResult(id, name, kind, outcome, detail = "d", score = if (kind == EngineKind.ADVISORY_CLASSIFIER) 10 else null, threatTypes = if (outcome == Outcome.THREAT_CONFIRMED) listOf("MALWARE") else emptyList())
    }
}
