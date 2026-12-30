-keep class org.drinkless.tdlib.** { *; }
-dontwarn org.drinkless.tdlib.**

-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.tgaiclient.**$$serializer { *; }
-keepclassmembers class com.tgaiclient.** {
    *** Companion;
}
-keepclasseswithmembers class com.tgaiclient.** {
    kotlinx.serialization.KSerializer serializer(...);
}
