import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/**
 * 只用于自检的假扩展：编译成 class 后用 d8 打成 dex，再压成 apk，
 * 验证 `ApkExtensionLoader` 的 DEX→JVM 转换与源发现。不被任何模块依赖。
 */
plugins {
    kotlin("jvm")
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(projects.desktop.sourceApiJvm)
    implementation(libs.rxjava)
    implementation(libs.jsoup)
    implementation(libs.okhttp.core)
    implementation(projects.desktop.androidStub)
    implementation(libs.injekt)
}