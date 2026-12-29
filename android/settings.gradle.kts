pluginManagement {
    val sdk = java.util.Properties().run {
        file("local.properties").inputStream().use { load(it) }
        requireNotNull(getProperty("flutter.sdk"))
    }
    includeBuild("$sdk/packages/flutter_tools/gradle")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("dev.flutter.flutter-plugin-loader") version "1.0.0"
    id("com.android.application") version "8.10.1" apply false
    id("org.jetbrains.kotlin.android") version "2.2.0" apply false
    id("com.google.devtools.ksp") version "2.2.0-2.0.2" apply false
    id("com.google.dagger.hilt.android") version "2.57.1" apply false
}
rootProject.name = "purv"
include(":app")
