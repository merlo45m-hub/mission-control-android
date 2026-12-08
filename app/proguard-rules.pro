# Ktor & Serialization
-keep class io.ktor.** { *; }
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable *;
}

# DataStore & Tink
-keep class androidx.datastore.** { *; }
-keep class com.google.crypto.tink.** { *; }

# WorkManager
-keep class androidx.work.** { *; }

# Compose
-keep class androidx.compose.** { *; }

# Kotlin Coroutines
-keep class kotlinx.coroutines.** { *; }

# PackageInstaller
-keep class android.content.pm.PackageInstaller { *; }
-keep class android.content.pm.PackageInstaller$Session { *; }

# Reflection for serialization
-keepclassmembers class * {
    @kotlinx.serialization.SerialName *;
}