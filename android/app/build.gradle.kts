plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.debelingo.musictv"
    compileSdk = 35

    // Una sola fuente de versión; CI inyecta -PappVersionName / -PappVersionCode
    // (tag vX.Y.Z → versionName=X.Y.Z, versionCode=major*10000+minor*100+patch).
    val appVersionName = providers.gradleProperty("appVersionName").orElse("0.4.0").get()
    val appVersionCode = providers.gradleProperty("appVersionCode").orElse("400").get().toInt()

    defaultConfig {
        applicationId = "com.debelingo.musictv"
        minSdk = 21
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
    }

    // Firma ESTABLE para auto-actualización: Android solo actualiza si la nueva
    // APK tiene MAYOR versionCode y la MISMA firma. Keystore de debug/test
    // trackeado (no es secreto de producción; no publicar en Play).
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
            excludes += "/META-INF/LICENSE*"
            excludes += "/META-INF/NOTICE*"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // YouTube Music + extracción del stream de audio (GPLv3)
    // NewPipeExtractor v0.27.1 con las llamadas Java 10
    // `URLEncoder.encode(..., Charset)` / `URLDecoder.decode(..., Charset)`
    // reescritas a `UrlCompat` (Android 8 / API 26 no las tiene).
    implementation(files("libs/NewPipeExtractor-v0.27.1-patched.jar"))
    implementation("org.jsoup:jsoup:1.24.1")
    implementation("com.github.TeamNewPipe:nanojson:e9d656ddb49a412a5a0a5d5ef20ca7ef09549996")
    implementation("org.mozilla:rhino:1.8.1")
    implementation("org.mozilla:rhino-engine:1.8.1")
    implementation("com.google.protobuf:protobuf-javalite:4.36.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.findbugs:jsr305:3.0.2")

    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-common:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.3")

    testImplementation("junit:junit:4.13.2")
}
