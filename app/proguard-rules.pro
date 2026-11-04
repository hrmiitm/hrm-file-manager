# ProGuard rules for HRM File Manager
-keep class fi.iki.elonen.** { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

