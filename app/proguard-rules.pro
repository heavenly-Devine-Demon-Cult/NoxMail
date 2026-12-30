# Retrofit, OkHttp, Room, and kotlinx.serialization ship their own consumer rules.
# These rules cover the reflective edges of our own serializable API models.

-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*

# Keep generated serializers for the NoxFake API models.
-keep,allowobfuscation,allowshrinking class com.noxmail.data.api.**$$serializer
-keepclassmembers class com.noxmail.data.api.** {
    *** Companion;
}
-keepclasseswithmembers class com.noxmail.data.api.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Retrofit interfaces are referenced through dynamic proxies.
-keep,allowobfuscation,allowshrinking interface com.noxmail.data.api.NoxApiService
