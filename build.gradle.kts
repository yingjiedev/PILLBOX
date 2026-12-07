plugins {
    // 所有插件在根项目统一声明版本，应用时再由各模块引用，
    // 避免同一插件构件被不同模块以不同版本请求。
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}
