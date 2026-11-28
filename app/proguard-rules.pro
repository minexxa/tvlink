# ===== 崩溃堆栈可读 =====
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions

# ===== Kotlinx Serialization =====
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-if class * {
    @kotlinx.serialization.Serializable *;
}
-keep class <1> {
    kotlinx.serialization.KSerializer serializer(...);
}

# ===== Media3 / OkHttp 由库自带 consumer-rules 处理 =====
-dontwarn androidx.media3.**
-dontwarn okhttp3.internal.**
