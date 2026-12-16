@file:OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)

import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
    id("org.jetbrains.compose") version "1.12.2"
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
    implementation(project(":desktop:apk-loader"))
    implementation(projects.desktop.core)

    implementation(compose.desktop.currentOs)
    // 真·亚克力需要调 Win32（无边框窗口 + DWM 模糊）
    implementation("net.java.dev.jna:jna:5.14.0")
    implementation("net.java.dev.jna:jna-platform:5.14.0")
    // CMP 的 material3 独立于 CMP 主版本号发布（1.12.2 -> material3 1.9.0）
    implementation("org.jetbrains.compose.material3:material3:1.9.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation(kotlinx.serialization.json)

    // Compose UI 测试：只测纯数据驱动的界面，不碰网络
    testImplementation(compose.uiTest)
    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test"))
}

tasks.withType<Test>().configureEach {
    // Skiko 在无显示环境下的兜底（CI/无头机器）
    systemProperty("java.awt.headless", "true")
    testLogging {
        events("passed", "skipped", "failed")
    }
}

compose.desktop {
    application {
        mainClass = "com.zycomic.app.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi)

            // jpackage 用 jdeps 静态分析决定打包哪些 JDK 模块，而 sqlite-jdbc 是通过
            // DriverManager 动态加载驱动的，静态分析看不到 java.sql —— 不显式声明的话
            // 裁剪出的运行时里没有该模块，打包版启动即 NoClassDefFoundError。
            modules("java.sql")
            packageName = "CFComic"
            packageVersion = "1.34.0"
            description = "CFComic（漫画 + 小说）桌面版"
            vendor = "CF"

            // exe / 快捷方式 / 任务栏固定项的图标（默认是 JetBrains 的图标）
            windows {
                iconFile.set(project.file("../../installer/wix/cfcomic.ico"))
                menuGroup = "CFComic"
                shortcut = true
                dirChooser = true
                perUserInstall = true
            }
        }
    }
}

// config/doh.json 是相对工作目录读取的；`gradle run` 默认在模块目录下，这里对齐到仓库根。
tasks.withType<JavaExec>().configureEach {
    workingDir = rootProject.projectDir
}

// 受限环境下 `gradle run` 通过管道启动子进程会失败，这里把运行时 classpath 打出来，
// 便于直接用 `java -cp` 启动（stdio 继承给父进程，不走管道）。
tasks.register("printRuntimeClasspath") {
    val classpath = sourceSets.main.get().runtimeClasspath
    doLast {
        println(classpath.asPath)
    }
}