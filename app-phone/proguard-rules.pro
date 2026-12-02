# PlayerLite 自研代码没有反射入口；保留行号表让侧载后的崩溃堆栈可读。
-keepattributes SourceFile,LineNumberTable

# libVLC 由 native 层按名字查找 Java 类和回调方法（JNI）。
# R8 一旦改写这些名字，软解兜底会整体失效，必须完整保留。
-keep class org.videolan.libvlc.** { *; }

# native 方法及其宿主类保持原名。
-keepclasseswithmembernames class * {
    native <methods>;
}

-dontwarn android.support.**
-dontwarn org.videolan.**
