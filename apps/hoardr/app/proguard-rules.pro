# Hilt and Room need their annotation and generic-signature metadata at runtime.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# App data classes are kept whole: over-keeping costs size, under-keeping is a silent crash.
-keep class com.twobits.hoardr.data.** { *; }
-keep class com.twobits.core.** { *; }

# OkHttp / Okio optional integrations not bundled with the app.
-dontwarn okhttp3.**
-dontwarn okio.**
