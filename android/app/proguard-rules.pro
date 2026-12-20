# Keep kotlinx.serialization models if R8 is ever enabled
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.nwafu.schedule.**$$serializer { *; }
-keepclassmembers class com.nwafu.schedule.** {
    *** Companion;
}
