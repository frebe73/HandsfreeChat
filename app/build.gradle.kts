plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "se.handsfree.hallo"
    compileSdk = 36

    defaultConfig {
        applicationId = "se.handsfree.hallo"
        minSdk = 31
        targetSdk = 36
        versionCode = 20
        versionName = "3.11"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildTypes {
        release {
            // Samma nyckel som testversionen, så att appen kan uppdateras utan att tappa behörigheter och modell.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // sherpa-onnx (v2.0.1, från GitHub releases): kör Whisper helt lokalt (offline)
    implementation(files("libs/sherpa-onnx-2.0.1.aar"))
}
