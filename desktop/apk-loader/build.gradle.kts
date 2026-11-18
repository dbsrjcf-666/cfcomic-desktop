import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/**
 * APK 扩展装载器：把 Android 扩展 APK 里的 classes.dex 转成 JVM 字节码并加载。
 *
 * 依赖 dex-translator（dex2jar 的 Maven 发布版）做 DEX→class 转换，
 * 依赖 `:desktop:source-api-jvm` 提供扩展链接的 ABI。
 */
plugins {
    kotlin("jvm")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(projects.desktop.sourceApiJvm)
    api(projects.desktop.pluginApi)
    implementation(projects.core.common)
    implementation(projects.desktop.androidStub)
    implementation(libs.rxjava)
    implementation(libs.jsoup)
    implementation(kotlinx.coroutines.core)
    implementation(libs.injekt)
    implementation(kotlinx.serialization.json)
    implementation(libs.bundles.okhttp)
    implementation("org.ow2.asm:asm-tree:9.7.1")
    implementation("de.femtopedia.dex2jar:dex-translator:2.4.28")
    implementation("org.ow2.asm:asm:9.7")
    implementation("org.ow2.asm:asm-commons:9.7")
}
// 自检用：把运行时 classpath 打印到文件，供 javac/d8 拼装测试用 APK。
tasks.register("printRuntimeCp") {
    doLast {
        val out = rootProject.layout.projectDirectory.file("build-apk-loader-cp.txt").asFile
        out.writeText(sourceSets["main"].runtimeClasspath.asPath)
    }
}
// 自检：加载一个扩展 APK 并调用其浏览接口。
tasks.register<JavaExec>("apkCheck") {
    group = "verification"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.zycomic.app.apk.ApkLoaderCheckKt")
    args(project.findProperty("apkDir")?.toString() ?: "")
    systemProperty("file.encoding", "UTF-8")
}
