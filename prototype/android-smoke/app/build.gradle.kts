plugins {
    id("com.android.application")
}

android {
    namespace = "com.example.tunnelclientsmoke"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.tunnelclientsmoke"
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    // Match the production app's current packaging mode: extract native assets
    // into ApplicationInfo.nativeLibraryDir so ProcessBuilder can execute them.
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}
