// Root build: plugins are declared here (apply false) and versions live in gradle/libs.versions.toml.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

// Dependency locking for every project and configuration. Lock files are created with `--write-locks`
// (see scripts/gradle-integrity.sh / .ps1). Until they exist, resolution is unchanged (default lock mode).
allprojects {
    dependencyLocking {
        lockAllConfigurations()
    }
}
