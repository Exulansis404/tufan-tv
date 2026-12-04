# libVLC is called from native code
-keep class org.videolan.** { *; }
-dontwarn org.videolan.**

# OkHttp / Jsoup optional dependencies
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn com.google.re2j.**
-dontwarn javax.annotation.**
-dontwarn org.jspecify.**

# Keep line numbers for readable crash reports
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
