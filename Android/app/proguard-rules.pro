# Saifu ProGuard Rules
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class com.saifu.domain.model.** { *; }
-keep class com.saifu.domain.codec.** { *; }

# Keep Kotlinx Serialization generated serializers
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keep,includedescriptorclasses class com.saifu.**$$serializer { *; }
-keepclassmembers class com.saifu.** {
    *** Companion;
}
