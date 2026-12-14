plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.faixa.luna0048"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.faixa.luna0048"
        minSdk = 26
        targetSdk = 35
        versionCode = 21
        versionName = "3.4.2"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    val signingStorePath = System.getenv("ANDROID_SIGNING_STORE_PATH")
    if (!signingStorePath.isNullOrBlank()) {
        val signingPassword = System.getenv("ANDROID_SIGNING_PASSWORD")
            ?.takeIf { it.isNotBlank() }
            ?: error("ANDROID_SIGNING_PASSWORD must be set when using a custom signing keystore.")
        signingConfigs.getByName("debug") {
            storeFile = file(signingStorePath)
            storePassword = signingPassword
            keyAlias = "alababa-stable"
            keyPassword = signingPassword
            storeType = "PKCS12"
        }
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

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("dev.ffmpegkit-maintained:llama-android:0.1.1")
}
