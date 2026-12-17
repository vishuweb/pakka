-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn java.awt.**
# LGPL-2.1 IR codec: keep its classes and names so a user can swap in a modified build.
-keep class app.airremote.ircodec.** { *; }
