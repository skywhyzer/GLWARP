# Add project specific ProGuard rules here.

# AmneziaWG Android (GoBackend JNI callbacks, Tunnel, Config, crypto)
-keep class org.amnezia.awg.** { *; }
-keep interface org.amnezia.awg.** { *; }
-dontwarn org.amnezia.awg.**

# sing-box-forkop JNI bridge (libglbox.so)
-keep class org.glwarp.box.** { *; }
-keep interface org.glwarp.box.** { *; }

# JSch (com.github.mwiede:jsch) SSH client for VPS deployment
-keep class com.jcraft.jsch.** { *; }
-keep interface com.jcraft.jsch.** { *; }
-dontwarn org.ietf.jgss.**
-dontwarn com.jcraft.jsch.jgss.**
-dontwarn java.lang.invoke.**
-dontwarn com.sun.jna.**
-dontwarn com.kohlschutter.junixsocket.**
-dontwarn org.newsclub.net.unix.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.slf4j.**
