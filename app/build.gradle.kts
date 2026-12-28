plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.hnlauncher.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.hnlauncher.tv"
        minSdk = 25
        targetSdk = 28
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        getByName("debug") {
            // Standard Android debug keystore
        }
        create("release") {
            // Uses debug keystore for ready-to-install local APK builds unless custom keystore env vars are provided
            val ksPath = System.getenv("HN_KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("HN_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("HN_KEY_ALIAS")
                keyPassword = System.getenv("HN_KEY_PASSWORD")
            } else {
                initWith(getByName("debug"))
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ""
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = false
        viewBinding = false
    }

    lint {
        // Explicit target is Android 9 (API 28) for sideloaded Amlogic S905W TV boxes
        disable += "ExpiredTargetSdkVersion"
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/*.kotlin_module",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "DebugProbesKt.bin"
            )
        }
    }
}

dependencies {
    // Pure Android SDK + Kotlin stdlib only — ultra-low RAM, CPU, and APK size
}
