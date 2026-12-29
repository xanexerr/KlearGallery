# Keep UniFFI / JNA bindings & reflective Rust bridge
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class uniffi.gallery_core.** { *; }
-keepclassmembers class uniffi.gallery_core.** { *; }

# Keep Kotlin fallback / engine factory reflection targets
-keep class com.kleargallery.core.rustbridge.** { *; }

# Keep Room entities & DAOs
-keep class com.kleargallery.core.data.local.** { *; }

# Keep AndroidX DataStore Preferences protobuf fields under R8 full mode
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# Keep WorkManager AutoScanWorker constructor
-keep class com.kleargallery.core.data.analysis.AutoScanWorker { *; }

# Suppress optional JNA desktop warnings
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn com.sun.jna.**
