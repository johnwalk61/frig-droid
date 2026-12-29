# FrigDroid release rules. OkHttp/Coil/Media3 ship their own consumer rules.
# WebRTC: JNI_OnLoad looks classes up by name (WebRtcClassLoader etc.);
# without these keeps R8 strips them and the native library aborts on load.
-keep class org.webrtc.** { *; }
-keep interface org.webrtc.** { *; }
-dontwarn org.webrtc.**
