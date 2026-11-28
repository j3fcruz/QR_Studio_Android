package com.patronhubdevs.qrstudio.feature.shield

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patronhubdevs.qrstudio.domain.payload.PayloadParser
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.privacy.SensitivityClassifier
import com.patronhubdevs.qrstudio.domain.security.ReputationProvider
import com.patronhubdevs.qrstudio.domain.security.UrlInspector
import com.patronhubdevs.qrstudio.domain.shield.EngineResult
import com.patronhubdevs.qrstudio.domain.shield.Indicator
import com.patronhubdevs.qrstudio.domain.shield.OpenPolicy
import com.patronhubdevs.qrstudio.domain.shield.Outcome
import com.patronhubdevs.qrstudio.domain.shield.SecurityScanResult
import com.patronhubdevs.qrstudio.domain.shield.ShieldDisclosure
import com.patronhubdevs.qrstudio.domain.shield.Strength
import com.patronhubdevs.qrstudio.domain.shield.Verdict
import com.patronhubdevs.qrstudio.domain.shield.WebRiskMode
import com.patronhubdevs.qrstudio.feature.common.ActionKind
import com.patronhubdevs.qrstudio.feature.common.IntentFactory
import com.patronhubdevs.qrstudio.feature.common.LinkGate
import com.patronhubdevs.qrstudio.feature.common.LinkOpenPolicy
import com.patronhubdevs.qrstudio.feature.common.OpenLinkFlow
import com.patronhubdevs.qrstudio.feature.common.ReputationController
import com.patronhubdevs.qrstudio.feature.common.VerdictBadge
import com.patronhubdevs.qrstudio.feature.common.icon
import com.patronhubdevs.qrstudio.feature.common.rememberReputationController
import com.patronhubdevs.qrstudio.feature.common.verdictColors
import com.patronhubdevs.qrstudio.ui.components.SectionCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Every action the Shield screens can take. All default to no-ops so tests can supply only what they check. */
class ShieldActions(
    val setInput: (String) -> Unit = {}, val inspect: () -> Unit = {}, val inspectRecent: (ShieldRecent) -> Unit = {}, val openSettings: () -> Unit = {}, val back: () -> Unit = {},
    val runOnline: () -> Unit = {}, val setOnlineEnabled: (Boolean) -> Unit = {}, val acknowledgeOnline: () -> Unit = {}, val dismissOnline: () -> Unit = {}, val setAutoCheck: (Boolean) -> Unit = {},
    val setMode: (WebRiskMode) -> Unit = {}, val setProxyUrl: (String) -> Unit = {}, val setProxyToken: (String) -> Unit = {}, val setApiKey: (String) -> Unit = {},
    val setFeedEnabled: (Boolean) -> Unit = {}, val acknowledgeFeed: () -> Unit = {}, val dismissFeed: () -> Unit = {}, val setPhishKey: (String) -> Unit = {},
    val updateFeed: () -> Unit = {}, val importFeed: () -> Unit = {}, val clearFeed: () -> Unit = {}, val setClassifier: (Boolean) -> Unit = {}, val setOverride: (Boolean) -> Unit = {}, val clearCache: () -> Unit = {},
    val importDomainList: () -> Unit = {}, val clearDomainList: () -> Unit = {}, val setBlockPornography: (Boolean) -> Unit = {}, val setBlockGambling: (Boolean) -> Unit = {},
    val setBlockAdvertising: (Boolean) -> Unit = {}, val setBlockTracking: (Boolean) -> Unit = {},
)

@Composable
fun ShieldRoute(vm: QRShieldViewModel, reputationProvider: ReputationProvider) {
    val state by vm.state.collectAsStateWithLifecycle()
    val reputation = rememberReputationController(reputationProvider)
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.onShown() }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() } }
    BackHandler(enabled = state.screen != ShieldScreen.OVERVIEW) { vm.back() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importFeed(uri.toString()) }
    val domainPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importDomainList(uri.toString()) }
    val actions = remember(vm, picker, domainPicker) {
        ShieldActions(
            vm::setInput, vm::inspect, { vm.inspectUrl(it.content) }, vm::openSettings, { vm.back() }, vm::runOnlineChecks, vm::setOnlineEnabled, vm::acknowledgeOnlineDisclosure, vm::dismissOnlineDisclosure, vm::setAutoCheck,
            vm::setWebRiskMode, vm::setProxyUrl, vm::setProxyToken, vm::setWebRiskApiKey, vm::setFeedEnabled, vm::acknowledgeFeedDisclosure, vm::dismissFeedDisclosure, vm::setPhishTankKey,
            { vm.updateFeed(true) }, { picker.launch(arrayOf("text/csv", "text/comma-separated-values", "application/gzip", "application/x-gzip", "application/octet-stream", "text/plain")) },
            vm::clearFeed, vm::setClassifierEnabled, vm::setAllowOverride, vm::clearCache,
            { domainPicker.launch(arrayOf("application/octet-stream", "*/*")) }, vm::clearDomainList, vm::setBlockPornography, vm::setBlockGambling, vm::setBlockAdvertising, vm::setBlockTracking,
        )
    }
    Box(Modifier.fillMaxSize()) {
        ShieldContent(state, actions, reputation)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
fun ShieldContent(state: ShieldUiState, actions: ShieldActions, reputation: ReputationController, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(14.dp)) {
        when (state.screen) {
            ShieldScreen.OVERVIEW -> Overview(state, actions)
            ShieldScreen.RESULT -> state.result?.let { Result(it, state, actions, reputation) } ?: Overview(state, actions)
            ShieldScreen.SETTINGS -> ShieldSettingsPanel(state, actions)
        }
    }
    if (state.needsOnlineDisclosure) DisclosureDialog("Send addresses for checking?", ShieldDisclosure.ONLINE_TEXT, "Turn on online checks", "dialog_online", actions.acknowledgeOnline, actions.dismissOnline)
    if (state.needsFeedDisclosure) DisclosureDialog("Download the PhishTank list?", ShieldDisclosure.FEED_TEXT, "Turn on updates", "dialog_feed", actions.acknowledgeFeed, actions.dismissFeed)
}

@Composable private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })

@Composable
private fun DisclosureDialog(title: String, body: String, confirm: String, tag: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, modifier = Modifier.testTag(tag), title = { Text(title) }, text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm, modifier = Modifier.testTag("${tag}_confirm")) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("${tag}_cancel")) { Text("Cancel") } })
}

private fun fmt(ms: Long): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

// ------------------------------------------------------------------------------------------------------------------------------------------------
// Overview + URL inspection
// ------------------------------------------------------------------------------------------------------------------------------------------------
@Composable
private fun Overview(state: ShieldUiState, actions: ShieldActions) {
    Column(Modifier.testTag("shield_overview"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(8.dp))
            Text("QR Shield", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        }
        SectionCard {
            Heading("Security overview")
            val mode = when {
                !state.onlineAvailable -> "Offline build: this app has no network access at all."
                state.onlineReady -> "Online checks are on (Google Web Risk). They run only when you ask, or after a scan if you enabled that."
                state.settings.onlineAllowed -> "Online checks are on, but no way to reach Web Risk is chosen yet."
                else -> "Online checks are off. Nothing is sent anywhere."
            }
            Text(mode, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("shield_mode_text"))
            Text(state.feedMeta?.let { "PhishTank list on this device: ${it.entries} entries, updated ${fmt(it.updatedAtMs)}." } ?: "No threat list on this device yet. Add one in Security settings.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("shield_feed_text"))
            Text("Local checks look at the address text. They can find warning signs, but only a threat list or online service can confirm a threat.", style = MaterialTheme.typography.bodySmall)
        }
        SectionCard {
            Heading("Inspect an address")
            OutlinedTextField(
                value = state.input, onValueChange = actions.setInput, label = { Text("Web address") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { actions.inspect() }),
                modifier = Modifier.fillMaxWidth().testTag("shield_input"),
            )
            Button(onClick = actions.inspect, enabled = !state.scanning, modifier = Modifier.fillMaxWidth().testTag("shield_inspect")) { Text(if (state.scanning) "Inspecting…" else "Inspect") }
            Text("The address is analysed on this device and is never opened or contacted.", style = MaterialTheme.typography.bodySmall)
        }
        if (state.recent.isNotEmpty()) SectionCard {
            Heading("Saved links")
            state.recent.forEach { r ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Inspect ${r.label}") { actions.inspectRecent(r) }.testTag("recent_${r.itemId}"), verticalAlignment = Alignment.CenterVertically) {
                    Text(r.label, maxLines = 1, modifier = Modifier.weight(1f)); Spacer(Modifier.width(8.dp)); VerdictBadge(r.verdict)
                }
            }
            Text("Verdicts here come from local checks and the stored threat list only.", style = MaterialTheme.typography.labelSmall)
        }
        OutlinedButton(onClick = actions.openSettings, modifier = Modifier.fillMaxWidth().testTag("shield_open_settings")) { Icon(Icons.Rounded.Settings, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Security settings") }
        Text("Links are never opened automatically. Opening one always needs your permission and shows a warning first.", style = MaterialTheme.typography.bodySmall)
    }
}

// ------------------------------------------------------------------------------------------------------------------------------------------------
// Threat result
// ------------------------------------------------------------------------------------------------------------------------------------------------
@Composable
private fun Result(r: SecurityScanResult, state: ShieldUiState, actions: ShieldActions, reputation: ReputationController) {
    val a = r.assessment
    val (container, content) = verdictColors(a.verdict)
    var reveal by rememberSaveable(r.url.original) { mutableStateOf(false) }
    var openFlow by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val sensitive = remember(r.url.original) { SensitivityClassifier.classify(r.url.original).isSensitive }
    val openUrl = remember(r.url.canonical) { r.url.canonical.takeIf { r.url.isWeb && r.url.valid } }
    val openPayload = remember(openUrl) { openUrl?.let { PayloadParser.parse(it) as? QrPayload.Url } }
    val gate = LinkOpenPolicy.gate(a, state.settings.allowOverrideDangerous)

    Column(Modifier.testTag("shield_result"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = actions.back, modifier = Modifier.testTag("shield_back")) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Text("Threat result", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        }
        Card(colors = CardDefaults.cardColors(containerColor = container, contentColor = content), modifier = Modifier.fillMaxWidth().testTag("shield_verdict")) {
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Icon(a.verdict.icon(), contentDescription = null); Spacer(Modifier.width(10.dp)); Text(a.verdict.label, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) }
                Text(a.headline, style = MaterialTheme.typography.titleSmall)
                LinearProgressIndicator(progress = { a.riskScore / 100f }, modifier = Modifier.fillMaxWidth().testTag("shield_score"), color = content, trackColor = content.copy(alpha = 0.25f))
                Text("Risk score ${a.riskScore}/100" + if (a.verdict == Verdict.UNKNOWN) " (local checks only; not a safety rating)" else "", style = MaterialTheme.typography.labelMedium)
            }
        }
        SectionCard {
            Heading("Host")
            SelectionContainer { Text(r.url.displayHost.ifEmpty { r.url.scheme.ifEmpty { "(not a web address)" } }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("shield_host")) }
            if (r.url.isWeb && r.url.host != r.url.displayHost) Text("Technical form: ${r.url.host}", style = MaterialTheme.typography.bodySmall)
            val shown = if (sensitive && !reveal) SensitivityClassifier.redact(r.url.original) else r.url.original
            SelectionContainer { Text(shown, style = MaterialTheme.typography.bodySmall) }
            if (sensitive) TextButton(onClick = { reveal = !reveal }) { Text(if (reveal) "Hide secrets" else "Show secrets") }
            if (r.url.assumedScheme) Text("No scheme was given; https:// was assumed for analysis.", style = MaterialTheme.typography.labelSmall)
        }
        SectionCard {
            Heading("Why this result")
            a.explanations.forEach { Text("•  $it", style = MaterialTheme.typography.bodyMedium) }
            Text(a.caveat, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
        }
        if (a.indicators.isNotEmpty()) SectionCard {
            Heading("Risk indicators")
            a.indicators.forEach { IndicatorRow(it) }
        }
        SectionCard(Modifier.testTag("shield_engines")) {
            Heading("Engine by engine")
            r.engineResults.forEach { EngineRow(it) }
            if (!state.onlineAvailable) Text("Google Web Risk: not available in this offline build.", style = MaterialTheme.typography.bodySmall)
        }
        if (state.onlineAvailable && !r.onlineAttempted) {
            FilledTonalButton(onClick = actions.runOnline, enabled = !state.scanning, modifier = Modifier.fillMaxWidth().testTag("shield_check_online")) { Text(if (state.scanning) "Checking…" else "Check online (sends the link to Google Web Risk)") }
            Text("Nothing is sent until you tap this and have accepted the disclosure.", style = MaterialTheme.typography.labelSmall)
        }
        when {
            a.openPolicy == OpenPolicy.NEVER || openPayload == null -> Text("This cannot be opened from a scan.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("shield_never"))
            gate == LinkGate.BLOCKED -> Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer), modifier = Modifier.fillMaxWidth().testTag("shield_blocked")) {
                Text(if (a.verdict == Verdict.CATEGORY_BLOCKED) "Blocked by your category settings: this address is in a blocked content category (not a reported threat). Turn that category off in Security settings to open it." else "Blocked: a threat list confirms this address is dangerous. You can allow opening such links in Security settings, which is not recommended.", Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
            gate == LinkGate.OVERRIDABLE_BLOCK -> OutlinedButton(onClick = { openFlow = true }, modifier = Modifier.fillMaxWidth().testTag("shield_open_link")) { Text("Open anyway (not recommended)") }
            else -> FilledTonalButton(onClick = { openFlow = true }, modifier = Modifier.fillMaxWidth().testTag("shield_open_link")) { Text("Open link…") }
        }
    }

    if (openFlow && openUrl != null && openPayload != null) {
        OpenLinkFlow(
            url = openUrl, inspection = UrlInspector.inspect(openUrl), reputation = reputation, assessment = a,
            onOpen = { openFlow = false; reputation.reset(); IntentFactory.create(ActionKind.OPEN_LINK, openPayload)?.let { IntentFactory.launch(context, it) } },
            onDismiss = { openFlow = false; reputation.reset() },
        )
    }
}

@Composable
private fun IndicatorRow(i: Indicator) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text("${when (i.strength) { Strength.STRONG -> "Strong"; Strength.MODERATE -> "Moderate"; Strength.WEAK -> "Weak" }} · ${i.title}", style = MaterialTheme.typography.titleSmall)
        Text(i.explanation, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun EngineRow(e: EngineResult) {
    val label = when (e.outcome) { Outcome.THREAT_CONFIRMED -> "Threat confirmed"; Outcome.INDICATORS_FOUND -> "Warning signs"; Outcome.NOTHING_FOUND -> "Nothing found"; Outcome.CATEGORY_BLOCKED -> "Blocked category"; Outcome.INFORMATIONAL_MATCH -> "Listed (informational)"; Outcome.UNAVAILABLE -> "Not consulted" }
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("shield_engine_${e.engineId}")) {
        Text("${e.engineName}: $label${if (e.fromCache) " (cached)" else ""}", style = MaterialTheme.typography.titleSmall)
        Text(e.detail, style = MaterialTheme.typography.bodySmall)
        e.source?.let { Text("Source: $it", style = MaterialTheme.typography.labelSmall) }
        e.checkedAtMs?.let { Text("Checked ${fmt(it)}", style = MaterialTheme.typography.labelSmall) }
        HorizontalDivider(Modifier.padding(top = 6.dp))
    }
}

// ------------------------------------------------------------------------------------------------------------------------------------------------
// Security settings
// ------------------------------------------------------------------------------------------------------------------------------------------------
@Composable
private fun ShieldSettingsPanel(state: ShieldUiState, a: ShieldActions) {
    val s = state.settings
    var confirmOverride by remember { mutableStateOf(false) }
    Column(Modifier.testTag("shield_settings"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = a.back, modifier = Modifier.testTag("shield_settings_back")) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Text("Security settings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        }
        if (state.onlineAvailable) SectionCard {
            Heading("Online checks (Google Web Risk)")
            ToggleRow("Allow online checks", "Sends the address you ask to check to Google Web Risk. Off by default.", s.onlineChecksEnabled && s.disclosureAcknowledged, a.setOnlineEnabled, "setting_online")
            ToggleRow("Check automatically after each scan", "Off by default. When on, every scanned link is sent without asking again.", s.autoCheckAfterScan, a.setAutoCheck, "setting_auto", enabled = s.onlineAllowed)
            Text("How to reach Web Risk", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(WebRiskMode.OFF to "Off", WebRiskMode.PROXY to "My proxy (recommended)", WebRiskMode.DIRECT to "My own key").forEach { (m, label) ->
                    FilterChip(selected = s.webRiskMode == m, onClick = { a.setMode(m) }, label = { Text(label) }, modifier = Modifier.testTag("mode_${m.name.lowercase()}"))
                }
            }
            if (s.webRiskMode == WebRiskMode.PROXY) {
                var url by remember(s.proxyUrl) { mutableStateOf(s.proxyUrl) }
                OutlinedTextField(url, { url = it; a.setProxyUrl(it) }, label = { Text("Proxy address (https://…)") }, singleLine = true, isError = state.proxyError != null,
                    supportingText = { Text(state.proxyError ?: "Your own server holds the Google key; see backend/webrisk-proxy.") }, modifier = Modifier.fillMaxWidth().testTag("field_proxy_url"))
                SecretField("Proxy token (optional)", s.proxyToken.isNotEmpty(), a.setProxyToken, "field_proxy_token")
            }
            if (s.webRiskMode == WebRiskMode.DIRECT) {
                SecretField("Google Web Risk API key", s.webRiskApiKey.isNotEmpty(), a.setApiKey, "field_api_key")
                Text("A key inside a phone app can be extracted. Restrict it in Google Cloud to this app and to the Web Risk API, or use a proxy.", style = MaterialTheme.typography.bodySmall)
            }
            Text("Keys and tokens are stored encrypted with the Android Keystore, are never shown again and never written to logs.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = a.clearCache, modifier = Modifier.testTag("cache_clear")) { Text("Clear cached answers") }
        }
        SectionCard {
            Heading("Threat list (PhishTank)")
            Text(state.feedMeta?.let { "${it.entries} entries, updated ${fmt(it.updatedAtMs)}. Source: ${it.source}." } ?: "No list stored.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("feed_status"))
            if (state.canDownloadFeed) {
                ToggleRow("Download list updates", "Downloads a public list. No scanned address is sent.", s.phishTankFeedEnabled, a.setFeedEnabled, "setting_feed")
                SecretField("PhishTank application key (optional)", s.phishTankAppKey.isNotEmpty(), a.setPhishKey, "field_phish_key")
                OutlinedButton(onClick = a.updateFeed, enabled = !state.feedBusy, modifier = Modifier.testTag("feed_update")) { Text(if (state.feedBusy) "Working…" else "Update now") }
            }
            OutlinedButton(onClick = a.importFeed, enabled = !state.feedBusy, modifier = Modifier.testTag("feed_import")) { Text("Import a downloaded PhishTank file") }
            if (state.feedMeta != null) TextButton(onClick = a.clearFeed, modifier = Modifier.testTag("feed_clear")) { Text("Delete the stored list") }
            Text("Only addresses people reported and the community verified are listed; an address missing from the list is not proven safe, and a list older than a week is not used to say 'no known threat'.", style = MaterialTheme.typography.bodySmall)
            Text(ShieldDisclosure.ATTRIBUTION, style = MaterialTheme.typography.labelSmall)
        }
        SectionCard {
            Heading("Domain blocklist")
            Text(state.domainMeta?.let { m -> "${m.entries} domains, dataset ${m.dataset} ${m.version}, built ${fmt(m.builtAtMs)}, imported ${fmt(m.importedAtMs)}, ${m.sizeBytes / 1024} KB. Sources: ${m.sources.joinToString()}. Checksum ${m.contentSha256.take(12)}." } ?: "No domain blocklist stored.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("domain_status"))
            OutlinedButton(onClick = a.importDomainList, enabled = !state.domainBusy, modifier = Modifier.testTag("domain_import")) { Text(if (state.domainBusy) "Working…" else "Import a domain blocklist file (.dbl)") }
            if (state.domainMeta != null) TextButton(onClick = a.clearDomainList, modifier = Modifier.testTag("domain_clear")) { Text("Delete the stored blocklist") }
            ToggleRow("Block pornography", "Matches are shown as a blocked category, not as a threat.", s.blockPornography, a.setBlockPornography, "setting_block_porn")
            ToggleRow("Block gambling", "Matches are shown as a blocked category, not as a threat.", s.blockGambling, a.setBlockGambling, "setting_block_gambling")
            ToggleRow("Block advertising", "Off by default. When off, a match is only noted.", s.blockAdvertising, a.setBlockAdvertising, "setting_block_ads")
            ToggleRow("Block tracking", "Off by default. When off, a match is only noted.", s.blockTracking, a.setBlockTracking, "setting_block_tracking")
            Text(ShieldDisclosure.DOMAIN_LIST_TEXT, style = MaterialTheme.typography.bodySmall)
        }
        SectionCard {
            Heading("Local analysis")
            ToggleRow("Advisory feature scorer", "A fixed, hand-weighted scoring of address features. It is not a trained or evaluated machine-learning model, is not threat intelligence, and can only support other evidence.", s.classifierEnabled, a.setClassifier, "setting_classifier")
        }
        SectionCard {
            Heading("Safety")
            ToggleRow("Allow opening links confirmed dangerous", "Off by default: such links stay blocked. Even when on, you get the strongest warning first.", s.allowOverrideDangerous, { on -> if (on) confirmOverride = true else a.setOverride(false) }, "setting_override")
        }
        Text("QR Shield makes no network request unless you turn a feature on above. QR images are never uploaded and there are no accounts or analytics.", style = MaterialTheme.typography.bodySmall)
    }
    if (confirmOverride) DisclosureDialog("Allow opening dangerous links?", "A threat list reported these addresses as phishing or malware. Opening them can steal passwords or install harmful software. Keep this off unless you know exactly why you need it.", "Allow anyway", "dialog_override", { confirmOverride = false; a.setOverride(true) }, { confirmOverride = false })
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit, tag: String, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(title, style = MaterialTheme.typography.bodyLarge); Text(subtitle, style = MaterialTheme.typography.bodySmall) }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled, modifier = Modifier.testTag(tag))
    }
}

/** A credential field: the saved value is never displayed. Typing a new value and tapping Save replaces it; Remove clears it. */
@Composable
private fun SecretField(label: String, hasValue: Boolean, onSave: (String) -> Unit, tag: String) {
    var text by remember { mutableStateOf("") }
    OutlinedTextField(text, { text = it }, label = { Text(label) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().testTag(tag),
        supportingText = { Text(if (hasValue) "A value is saved (hidden). Type a new one to replace it." else "Nothing saved.") })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { onSave(text); text = "" }, enabled = text.isNotBlank(), modifier = Modifier.testTag("${tag}_save")) { Text("Save") }
        if (hasValue) TextButton(onClick = { onSave("") }, modifier = Modifier.testTag("${tag}_remove")) { Text("Remove") }
    }
}
