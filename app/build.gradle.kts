plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.subtitulos.live"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.subtitulos.live"
        minSdk = 29 // AudioPlaybackCapture necesita Android 10 o superior
        targetSdk = 35
        versionCode = 6
        versionName = "0.4.1"

        // Solo móviles de 64 bits (todos los actuales). Reduce mucho el tamaño del APK.
        ndk {
            abiFilters += "arm64-v8a"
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
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    // Para descomprimir el modelo de tailandés (.tar.bz2) al descargarlo
    implementation("org.apache.commons:commons-compress:1.26.2")

    // Traducción en el propio móvil (los modelos se descargan una vez y luego funciona sin conexión)
    implementation("com.google.mlkit:translate:17.0.3")

    // Reconocimiento de voz (Whisper) en el propio móvil.
    // Descarga sherpa-onnx-2.0.4.aar de https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4
    // y guárdalo en app/libs/ (mira el README).
    implementation(files("libs/sherpa-onnx-2.0.4.aar"))
}
