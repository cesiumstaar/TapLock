# kotlinx.serialization: keep generated serializers for app models
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class app.taplock.data.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class app.taplock.data.**$$serializer { *; }
