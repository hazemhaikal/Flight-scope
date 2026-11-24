# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Preserve source file and line numbers for actionable crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# osmdroid tile provider, SQLite cache, and reflection-instantiated map overlays
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# OkHttp3 / Okio networking and TLS platform inspection
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# FlightScope domain models, ACMI/GPX records, and OpenGL ES 2.0 renderer state
-keep class com.example.domain.model.** { *; }
-keep class com.example.domain.analysis.** { *; }
-keep class com.example.engine.acmi.** { *; }
-keep class com.example.engine.gpx.** { *; }

