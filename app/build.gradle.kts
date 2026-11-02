plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.campusnav"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.example.campusnav"
        minSdk = 24
        targetSdk = 36
        versionCode = 20
        versionName = "3.7-visual-position-experiment"
        // Default phone build stays arm64; opt in to a native Waydroid test APK.
        ndk { abiFilters += if (providers.gradleProperty("waydroidX86").orNull == "true") "x86_64" else "arm64-v8a" }
        val testCameraId = providers.gradleProperty("testCameraId").orNull.orEmpty()
        require(testCameraId.isEmpty() || (providers.gradleProperty("waydroidX86").orNull == "true" && testCameraId.all(Char::isDigit))) {
            "testCameraId must be numeric and requires waydroidX86=true"
        }
        buildConfigField("String", "TEST_CAMERA_ID", "\"$testCameraId\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // TfliteLocationRecognizer maps the model through AssetManager.openFd().
    // Keep the trained classifier uncompressed in the APK for mmap loading.
    androidResources {
        noCompress += "tflite"
        // Keep legacy code/tests for comparison, but never ship the old location
        // classifier/sample bundle/ASR weights in this object-depth APK.
        ignoreAssetsPattern = "!.svn:!.git:!.DS_Store:!*.scc:.*:!CVS:!thumbs.db:!picasa.ini:!*~:!vision:!vision_samples:!id-asr"
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("com.google.ai.edge.litert:litert:2.2.0")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("org.opencv:opencv:4.10.0")
    testImplementation(libs.junit)
    testImplementation("org.json:json:20250517")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation("androidx.test:rules:1.7.0")
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
