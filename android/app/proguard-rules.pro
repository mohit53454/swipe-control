# MediaPipe calls into these classes from native code.
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.mediapipe.**
-dontwarn com.google.protobuf.**
-dontwarn javax.annotation.processing.**
-dontwarn javax.lang.model.**
# MediaPipe's logger finds its caller by class name in the stack trace.
-keep class com.google.common.flogger.** { *; }
