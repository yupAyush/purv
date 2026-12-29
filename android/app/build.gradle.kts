plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
    id("dev.flutter.flutter-gradle-plugin")
}
android {
    sourceSets {
        getByName("main").java.srcDir("../../app/src/main/java")
        getByName("main").res.srcDir("../../app/src/main/res")
        getByName("test").java.srcDir("../../app/src/test/java")
        getByName("androidTest").java.srcDir("../../app/src/androidTest/java")
    }
    // Compress JNI libraries for smaller per-device test downloads.
    packaging.jniLibs.useLegacyPackaging = true
    ndkVersion = "28.2.13676358"
    externalNativeBuild.cmake { path = file("../../app/src/main/cpp/CMakeLists.txt"); version = "3.22.1" }
    namespace = "dev.purv"
    compileSdk = 36
    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild.cmake { arguments += "-DPURV_AI=" + providers.gradleProperty("whisper").getOrElse("ON") }
        applicationId = "dev.purv"
        minSdk = 29
        targetSdk = 36
        versionCode = flutter.versionCode
        versionName = flutter.versionName
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
dependencies {
    implementation("com.google.dagger:hilt-android:2.57.1")
    ksp("com.google.dagger:hilt-compiler:2.57.1")
    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.media3:media3-exoplayer:1.7.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
}
ksp { arg("room.schemaLocation", "$projectDir/../../app/schemas") }

flutter { source = "../.." }
