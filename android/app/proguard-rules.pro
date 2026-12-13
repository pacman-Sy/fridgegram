# Native bridge entry points are resolved by JNI, not by Java reflection.
-keep class com.ollie.fridgegram.core.NativeCore { *; }

# kotlinx.serialization keeps generated serializers via companion objects.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
