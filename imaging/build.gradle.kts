plugins {
    kotlin("jvm") version "2.2.21"
}

// The Android app supplies the native OpenCV and ONNX Runtime builds; both expose the
// same Java API as the desktop builds used here, so this module is tested on the JVM.
dependencies {
    compileOnly("org.openpnp:opencv:4.9.0-0")
    compileOnly("com.microsoft.onnxruntime:onnxruntime:1.23.2")
    testImplementation("org.openpnp:opencv:4.9.0-0")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.23.2")
    testImplementation("junit:junit:4.13.2")
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

tasks.test {
    maxHeapSize = "3g"
    systemProperty("models", rootProject.file("app/src/main/assets").path)
    systemProperty("samples", rootProject.file("samples").path)
    systemProperty("out", layout.buildDirectory.dir("previews").get().asFile.path)
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; showStandardStreams = true }
}
