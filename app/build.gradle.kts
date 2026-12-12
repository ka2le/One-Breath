plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "dev.kalle.onebreath"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.kalle.onebreath"
        minSdk = 28
        targetSdk = 36
        versionCode = 6
        versionName = "0.3.3"
        testInstrumentationRunner = "dev.kalle.onebreath.BreathChecks"
    }
    buildTypes.getByName("release") { signingConfig = signingConfigs.getByName("debug"); isDebuggable = false }
    buildFeatures { compose = true }
    // MediaPlayer opens raw audio via file descriptors; FLAC must be stored uncompressed.
    androidResources { noCompress += listOf("flac", "mp3") }
    // AGP creates this project-specific debug key on first Studio Run, too.
    signingConfigs.getByName("debug") { storeFile = rootProject.file(".signing/debug.keystore") }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
}
