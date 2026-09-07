# Consumer R8 / ProGuard rules for UniSDK (Aggressive Optimization & Obfuscation Mode)

# Preserve annotations for serialization
-keepattributes *Annotation*,Signature
-dontnote kotlinx.serialization.SerializationKt



# Keep serializer factory methods and companions with shrinking enabled
-keepclassmembers,allowshrinking class * {
    *** Companion;
}
-keepclasseswithmembers,allowshrinking class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers,allowshrinking,allowobfuscation class * implements kotlinx.serialization.KSerializer {
    java.lang.Object deserialize(...);
    void serialize(...);
}

# UniSDK models and payload serialization - allow shrinking and obfuscation of unused models and fields
-keepclassmembers,allowshrinking,allowobfuscation class com.anto426.unisdk.backend.model.** {
    <fields>;
}

# Ktor HTTP client engine and content negotiation
-dontwarn io.ktor.**
-keep,allowshrinking,allowobfuscation class io.ktor.client.engine.okhttp.** { *; }


