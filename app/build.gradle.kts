plugins {
    id("com.android.application")
}

android {
    namespace = "com.divyesh.musicsky"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.divyesh.musicsky"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Pure Android SDK — zero external dependency conflicts.
}
