-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn java.awt.**
# LGPL-2.1 IR codec: keep its classes and names so a user can swap in a modified build.
-keep class app.airremote.ircodec.** { *; }
# ClipRegistry finds voice clips by reading the fields of R.raw.
-keepclassmembers class app.pakka.R$raw { public static <fields>; }
-keep class app.pakka.R$raw
