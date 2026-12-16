plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.vieze.gestos"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.vieze.gestos"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "1.3.1"
        // Solo celulares modernos (64 bits): casi todos los Android de los últimos años.
        ndk { abiFilters += "arm64-v8a" }
    }
    // Guarda las librerías comprimidas dentro del APK para que la descarga pese menos.
    packaging { jniLibs { useLegacyPackaging = true } }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    androidResources { noCompress += "task" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-service:2.9.1")
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("com.google.mediapipe:tasks-vision:0.10.26.1")
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
