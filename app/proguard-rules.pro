# kotlinx.serialization ships its own rules; keep the app's serializable
# classes' generated serializers reachable by name as well.
-keepclassmembers @kotlinx.serialization.Serializable class com.aurral.tv.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.aurral.tv.**$$serializer { *; }
