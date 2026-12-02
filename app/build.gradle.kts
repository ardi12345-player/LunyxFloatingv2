plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.lunyx.floating"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.lunyx.floating"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.3.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}


dependencies {
    // Bundled Latin text-recognition model: works offline after installation.
    implementation("com.google.mlkit:text-recognition:16.0.1")
}
