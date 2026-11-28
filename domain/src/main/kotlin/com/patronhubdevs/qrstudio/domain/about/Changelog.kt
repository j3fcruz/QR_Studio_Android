package com.patronhubdevs.qrstudio.domain.about

data class ChangelogEntry(
    val version: String,
    val newFeatures: List<String> = emptyList(),
    val improvements: List<String> = emptyList(),
    val bugFixes: List<String> = emptyList(),
    val performance: List<String> = emptyList(),
    val security: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = (newFeatures + improvements + bugFixes + performance + security).isEmpty()
}

/**
 * Release notes, one entry per released versionName. The About screen shows ONLY the entry for the installed version:
 * there is deliberately no "latest" or nearest-version fallback, so notes from a newer or unrelated release can never appear.
 * Every new versionName in app/build.gradle.kts needs an entry here (enforced by scripts/check-sources.py).
 */
object Changelog {
    val entries: List<ChangelogEntry> = listOf(
        ChangelogEntry(
            version = "0.4.1",
            improvements = listOf(
                "New app icon: a QR code in a scanner frame on a deep navy background, with a matching themed icon for Android 13 and later.",
            ),
        ),
        ChangelogEntry(
            version = "0.4.0",
            newFeatures = listOf(
                "QR Shield tab: inspect any web address on your device and get a clear verdict (Dangerous, Suspicious, No known threat or Unknown), a risk score and a report that shows every check.",
                "Local checks for look-alike and IP-based addresses, link shorteners, hidden redirects and brand impersonation.",
                "Offline phishing list: import a downloaded PhishTank file; the online build can also download updates when you turn that on.",
                "Optional Google Web Risk check (online build only, off by default, and only after you agree to what is sent).",
            ),
            improvements = listOf(
                "Saved links show a local verdict in the Library and in the scan sheet.",
                "Links that a threat list confirms as dangerous are blocked by default.",
            ),
            security = listOf(
                "Nothing is sent for online checks until you turn them on and accept the disclosure.",
                "API keys and tokens are stored encrypted on the device and are never shown again.",
                "The earlier plaintext API-key setting was removed.",
            ),
        ),
        ChangelogEntry(
            version = "0.3.0",
            improvements = listOf(
                "The warning before opening a link lists the specific warning signs found, and the safer choice is the default button.",
                "Where online checks are available, the warning recommends checking the link first (only after you agree to send it).",
            ),
            security = listOf(
                "Opening a link from a scanned code now always asks for your permission first, even when no warning signs were found, and then shows a warning before the link opens.",
            ),
        ),
        ChangelogEntry(
            version = "0.2.0",
            newFeatures = listOf(
                "About screen under Settings with application, device and library information, release notes and official websites.",
                "Password-protected backups: export an encrypted file and restore it with the same password.",
            ),
            improvements = listOf(
                "Sensitive values are hidden on screen until you choose to show them.",
                "Clearer messages when a backup cannot be read or its password is wrong.",
            ),
            security = listOf(
                "Wi-Fi passwords, one-time-password codes, payment requests and links containing secrets are no longer saved automatically; saving them is an explicit choice.",
                "Saved sensitive items are stored encrypted with a key held in the Android Keystore.",
                "Unencrypted backups now leave sensitive items out and are labelled as not protected.",
            ),
        ),
        ChangelogEntry(
            version = "0.1.0",
            newFeatures = listOf(
                "Scan QR codes and barcodes with the camera or from a photo.",
                "Create QR codes for text, links, Wi-Fi, contacts, email, SMS, phone, events, locations, products and businesses, with PNG and SVG export.",
                "Library with history, favorites, folders and search; backup and restore.",
            ),
            security = listOf(
                "Links are inspected before opening and are never opened automatically.",
            ),
        ),
    )

    /** Exact match on the installed version; the `-online` edition suffix is ignored. Unknown versions return null. */
    fun forVersion(versionName: String): ChangelogEntry? {
        val candidates = listOf(versionName, versionName.removeSuffix("-online")).distinct()
        return candidates.firstNotNullOfOrNull { c -> entries.firstOrNull { it.version == c } }
    }
}
