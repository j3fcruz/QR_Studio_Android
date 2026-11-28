package com.patronhubdevs.qrstudio.feature.about

import android.content.Context
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.patronhubdevs.qrstudio.BuildConfig
import com.patronhubdevs.qrstudio.domain.about.AboutInfo
import com.patronhubdevs.qrstudio.domain.about.AboutInfoFactory
import com.patronhubdevs.qrstudio.domain.about.AboutInputs
import com.patronhubdevs.qrstudio.domain.about.ChangelogEntry
import com.patronhubdevs.qrstudio.domain.about.EngineVersion
import com.patronhubdevs.qrstudio.domain.about.ProductIdentity
import com.patronhubdevs.qrstudio.domain.about.PublisherIdentity
import com.patronhubdevs.qrstudio.feature.common.IntentFactory
import com.patronhubdevs.qrstudio.ui.components.SectionCard
import java.time.Year

/**
 * Every value is read from the running app: version and build type from BuildConfig, package name and label from the package metadata,
 * Android version from Build.VERSION, library versions from BuildConfig fields generated from the version catalog.
 * Nothing needs the network.
 */
fun aboutInputs(context: Context): AboutInputs = AboutInputs(
    appName = context.applicationInfo.loadLabel(context.packageManager).toString(),
    versionName = BuildConfig.VERSION_NAME,
    versionCode = BuildConfig.VERSION_CODE.toLong(),
    packageName = context.packageName,
    buildType = BuildConfig.BUILD_TYPE,
    androidRelease = Build.VERSION.RELEASE,
    sdkInt = Build.VERSION.SDK_INT,
    engines = listOf(
        EngineVersion("ZXing", BuildConfig.ZXING_VERSION),
        EngineVersion("ML Kit Barcode Scanning", BuildConfig.MLKIT_BARCODE_VERSION),
        EngineVersion("CameraX", BuildConfig.CAMERAX_VERSION),
    ),
    year = Year.now().value,
)

@Composable
fun AboutRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    val info = remember { AboutInfoFactory.build(aboutInputs(context)) }
    AboutContent(info, onBack, onOpenLink = { url -> IntentFactory.viewHttps(url)?.let { IntentFactory.launch(context, it) } })
}

@Composable
fun AboutContent(info: AboutInfo, onBack: () -> Unit, onOpenLink: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("about_screen"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("about_back")) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Text("About", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        }

        SectionCard(Modifier.testTag("about_app")) {
            Heading("Application information")
            InfoRow("Application", info.appName)
            InfoRow("Version", info.versionName)
            InfoRow("Build number", info.buildNumber.toString())
            InfoRow("Publisher", info.publisher)
            InfoRow("Package name", info.packageName)
            InfoRow("Build type", info.buildType)
        }

        SectionCard(Modifier.testTag("about_device")) {
            Heading("Device information")
            InfoRow("Android version", info.androidVersion)
        }

        if (info.technology.isNotEmpty()) {
            SectionCard(Modifier.testTag("about_tech")) {
                Heading("Technology information")
                info.technology.forEach { InfoRow(it.name, it.version) }
            }
        }

        SectionCard(Modifier.testTag("about_whatsnew")) {
            Heading("What's New in ${info.versionName}")
            val log = info.changelog
            if (log == null) Text("No release notes are available for this version.", style = MaterialTheme.typography.bodyMedium)
            else ChangelogView(log)
        }

        info.productWebsite?.let { url ->
            SectionCard(Modifier.testTag("about_product_site")) {
                Heading(ProductIdentity.WEBSITE_LABEL)
                LinkRow(url, "link_product", onOpenLink)
            }
        }

        SectionCard(Modifier.testTag("about_publisher_site")) {
            Heading(PublisherIdentity.NAME)
            Text(PublisherIdentity.WEBSITE_LABEL, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinkRow(info.publisherWebsite, "link_publisher", onOpenLink)
        }

        Text(info.copyright, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().testTag("about_copyright"))
    }
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })

@Composable
private fun InfoRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SelectionContainer { Text(value, style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
private fun LinkRow(url: String, tag: String, onOpen: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = "Open $url in your browser", role = Role.Button) { onOpen(url) }.testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(url, color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(Icons.Rounded.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ChangelogView(log: ChangelogEntry) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(
            "New features" to log.newFeatures, "Improvements" to log.improvements, "Bug fixes" to log.bugFixes,
            "Performance" to log.performance, "Security" to log.security,
        ).filter { it.second.isNotEmpty() }.forEach { (title, lines) ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
                lines.forEach { Text("•  $it", style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}
