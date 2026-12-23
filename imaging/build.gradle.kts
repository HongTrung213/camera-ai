plugins {
    kotlin("jvm")
}

// The Android app supplies the native OpenCV and ONNX Runtime builds; both expose the
// same Java API as the desktop builds used here, so this module is tested on the JVM.
dependencies {
    compileOnly("org.openpnp:opencv:4.9.0-0")
    compileOnly("org.bytedeco:tesseract:5.5.3-1.5.14")
    compileOnly("com.microsoft.onnxruntime:onnxruntime:1.32.0")
    testImplementation("org.openpnp:opencv:4.9.0-0")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.32.0")
    testImplementation("org.bytedeco:tesseract:5.5.3-1.5.14")
    for (lib in listOf("tesseract:5.5.3-1.5.14", "leptonica:1.87.0-1.5.14", "javacpp:1.5.14")) testRuntimeOnly("org.bytedeco:$lib:linux-x86_64")
    testImplementation("junit:junit:4.13.2")
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

tasks.test {
    maxHeapSize = "3g"
    inputs.dir(rootProject.file("app/src/main/assets"))
    inputs.dir(rootProject.file("samples"))
    systemProperty("models", rootProject.file("app/src/main/assets").path)
    systemProperty("samples", rootProject.file("samples").path)
    systemProperty("out", layout.buildDirectory.dir("previews").get().asFile.path)
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; showStandardStreams = true }
}
