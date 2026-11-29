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

# ===== DanmakuFlameMaster 0.9.25 =====
# 库无 consumer 规则，内部用反射/SortedSet/Comparator 构造弹幕对象，release 开启 R8 后不保留会直接崩或弹幕空白。
-keep class master.flame.danmaku.** { *; }
-dontwarn master.flame.danmaku.**
