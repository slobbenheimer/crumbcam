plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.crumbcam"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.crumbcam"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"
    }
    // Set these four variables to sign a real release. Without them the debug key is used, which is fine for sideloading.
    val store = System.getenv("CRUMB_KEYSTORE")
    if (store != null) signingConfigs.create("release") {
        storeFile = file(store)
        storePassword = System.getenv("CRUMB_STORE_PASSWORD")
        keyAlias = System.getenv("CRUMB_KEY_ALIAS")
        keyPassword = System.getenv("CRUMB_KEY_PASSWORD")
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (store != null) "release" else "debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    val camerax = "1.7.0"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    testImplementation("junit:junit:4.13.2")
}
