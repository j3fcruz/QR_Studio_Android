plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Android modules compile at Java 17; JVM modules must emit the same level or Gradle rejects the dependency.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    // Only the `library` and `settings` packages use coroutines (Flow in repository interfaces).
    // The `payload`, `security` and `scan` packages are dependency-free pure Kotlin.
    api(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
}
