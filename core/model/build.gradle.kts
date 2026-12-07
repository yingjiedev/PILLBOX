plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    // 纯 Kotlin 模块，不引入 Android 依赖，业务规则可用普通 JVM 测试覆盖。
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
