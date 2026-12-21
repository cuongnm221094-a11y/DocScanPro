# Keep PDFBox-Android classes
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn org.bouncycastle.**

# Keep Tesseract4Android JNI classes
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }

# Keep Kotlinx Serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keep,includedescriptorclasses class com.docscan.pro.**$$serializer { *; }
-keepclassmembers class com.docscan.pro.** {
    *** Companion;
}

# Keep ONNX Runtime JNI classes (DocAligner AI corner detector)
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**
