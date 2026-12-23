# Their native code looks these classes up by name.
-keep class ai.onnxruntime.** { *; }
-keep class org.opencv.** { *; }
-keep class org.bytedeco.** { *; }
-dontwarn org.bytedeco.**
-dontwarn org.osgi.**
-dontwarn org.apache.maven.**
-dontwarn org.slf4j.**
-dontobfuscate
