plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.trunks.cameraai"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "com.trunks.cameraai"
        minSdk = 29
        targetSdk = 37
        versionCode = 18
        versionName = "0.17.0"
        // Almost every phone sold since 2017. Leaving the other processors out halves the download.
        ndk { abiFilters += "arm64-v8a" }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // A test build is signed with the debug key; set up a real key before publishing on Google Play.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    // Compressed native libraries make the file to download and share much smaller.
    packaging {
        jniLibs.useLegacyPackaging = true
        resources.excludes += listOf("META-INF/native-image/**", "META-INF/maven/**", "META-INF/versions/9/module-info.class")
    }
    androidResources { noCompress += "onnx" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "3g"
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            it.systemProperty("roborazzi.test.record", "true")
            it.systemProperty("samples", rootProject.file("samples").path)
            providers.systemProperty("robolectric.dependency.repo.url").orNull?.let { url -> it.systemProperty("robolectric.dependency.repo.url", url) }
        }
    }
}

dependencies {
    implementation(project(":imaging"))
    implementation("org.opencv:opencv:4.14.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")

    implementation("org.bytedeco:tesseract:5.5.3-1.5.14")
    for (lib in listOf("tesseract:5.5.3-1.5.14", "leptonica:1.87.0-1.5.14", "javacpp:1.5.14")) implementation("org.bytedeco:$lib:android-arm64")
    implementation("androidx.exifinterface:exifinterface:1.4.2")

    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.1")
    val camerax = "1.7.0"
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.openpnp:opencv:4.9.0-0")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.82.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.82.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
