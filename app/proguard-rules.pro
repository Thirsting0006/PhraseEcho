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

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# ========== P2-3 修复：移除 Release 版本中的调试日志 ==========
# 这些规则会在 Release 构建时完全移除 Log.d() 和 Log.v() 调用
# 优点：
# - 提升性能（避免字符串拼接和方法调用）
# - 保护隐私（调试信息不会出现在生产日志中）
# - 减小 APK 体积
#
# 保留的日志级别（用于生产环境监控）：
# - Log.e() - 错误
# - Log.w() - 警告
# - Log.i() - 重要信息
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}