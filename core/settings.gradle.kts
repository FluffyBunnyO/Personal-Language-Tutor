// The core module is a standalone pure-Kotlin build (no Android SDK needed),
// so its logic and the Claude client can be compiled and unit-tested anywhere.
// The Android app pulls it in as a composite build (see ../settings.gradle.kts).
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}
rootProject.name = "core"
