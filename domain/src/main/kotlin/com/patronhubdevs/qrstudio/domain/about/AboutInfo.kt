package com.patronhubdevs.qrstudio.domain.about

data class EngineVersion(val name: String, val version: String)

/** Raw values read from the running app (BuildConfig, package metadata, Build.VERSION). Nothing here is hard-coded by the About code. */
data class AboutInputs(
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val packageName: String,
    val buildType: String,
    val androidRelease: String,
    val sdkInt: Int,
    val engines: List<EngineVersion>,
    val year: Int,
)

data class AboutInfo(
    val appName: String,
    val versionName: String,
    val buildNumber: Long,
    val publisher: String,
    val packageName: String,
    val buildType: String,
    val androidVersion: String,
    /** Empty means "omit the Technology section". */
    val technology: List<EngineVersion>,
    /** Entry for the installed version only; null when none exists. */
    val changelog: ChangelogEntry?,
    /** Null means "omit": not assigned or not a safe HTTPS address on the product's own host. */
    val productWebsite: String?,
    val publisherWebsite: String,
    val copyright: String,
)

object AboutInfoFactory {
    fun build(i: AboutInputs): AboutInfo = AboutInfo(
        appName = i.appName,
        versionName = i.versionName,
        buildNumber = i.versionCode,
        publisher = PublisherIdentity.NAME,
        packageName = i.packageName,
        buildType = i.buildType.lowercase().replaceFirstChar { it.uppercase() },
        androidVersion = "Android ${i.androidRelease} (API ${i.sdkInt})",
        technology = i.engines.filter { it.name.isNotBlank() && it.version.isNotBlank() },
        changelog = Changelog.forVersion(i.versionName)?.takeUnless { it.isEmpty },
        productWebsite = ProductIdentity.WEBSITE.takeIf { SafeLinks.isSafeHttps(it, ProductIdentity.HOST) },
        publisherWebsite = PublisherIdentity.WEBSITE,
        copyright = copyright(i.year),
    )

    fun copyright(year: Int): String = "© $year ${PublisherIdentity.NAME}. All rights reserved."
}
