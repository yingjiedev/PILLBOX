# 保留 Compose 运行时必需的类
-keep class androidx.compose.** { *; }
-dontwarn androidx.compose.**

# 保留数据类（用于反射式序列化场景）
-keepclassmembers class com.pillbox.core.model.** { *; }
