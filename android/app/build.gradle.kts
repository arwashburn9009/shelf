plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "shelf.player"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "io.github.arwashburn9009.shelf"
        minSdk = 26
        // Not 35+: Android 15 then refuses audio focus when a watch or headset restarts a closed app.
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
    // The key is kept out of this public repo. Without it, release builds come out unsigned.
    val key = System.getenv("SHELF_KEYSTORE")
    if (key != null) signingConfigs.create("release") {
        storeFile = file(key)
        storePassword = System.getenv("SHELF_KEYSTORE_PASSWORD")
        keyAlias = "shelf"
        keyPassword = storePassword
    }
    buildTypes.getByName("release") {
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        signingConfig = signingConfigs.findByName("release")
    }
    buildFeatures.compose = true
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
    implementation("androidx.media3:media3-inspector:1.11.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.10.2")
    testImplementation("junit:junit:4.13.2")
}
