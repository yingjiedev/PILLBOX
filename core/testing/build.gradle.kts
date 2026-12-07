plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.java.library)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    // 暴露给消费方：测试替身实现了 core:model 的接口。
    api(project(":core:model"))
    testImplementation(libs.junit)
}
