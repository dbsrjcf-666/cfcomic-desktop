import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("mihon.library")
    kotlin("multiplatform")
    kotlin("plugin.serialization")
    alias(libs.plugins.sqldelight)
}

/**
 * 共享逻辑层：线路配置 / 接口签名与解密 / 图片管道 / 本地存储 / 下载队列。
 *
 * 同时产出 jvm 与 android 两个目标：
 * - jvm     -> 桌面端 `:desktop:app`
 * - android -> Android 端 `:app`（后续接入，代码同一份）
 *
 * `jvmCommonMain` 是自建中间源集（jvm + android 共用），只用两边都有的 API：
 * OkHttp、javax.crypto、java.util.Base64（API 26+）、java.nio.file（API 26+）。
 * 平台差异目前只有 Base64 一个 expect/actual。
 */
kotlin {
    androidTarget()

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.add("-opt-in=kotlinx.serialization.ExperimentalSerializationApi")
        }
    }

    applyDefaultHierarchyTemplate()

    sourceSets {
        val commonMain by getting {
            dependencies {
                api(kotlinx.serialization.json)
                api(kotlinx.coroutines.core)
            }
        }

        // JVM 与 Android 共用（OkHttp / 加解密 / 文件 IO 两边都可用）
        val jvmCommonMain by creating {
            dependsOn(commonMain)
            dependencies {
                api(libs.okhttp.core)
                api(libs.jsoup)
                api("org.mozilla:rhino:1.7.15")
                api(libs.okhttp.logging)
                api(libs.sqldelight.runtime)
            }
        }

        val jvmMain by getting {
            dependencies {
                api(projects.desktop.pluginApi)
            }
            dependsOn(jvmCommonMain)
            dependencies {
                // SQLite 的 JDBC 驱动只在桌面端需要（Android 走自己的 SQLDelight 数据库）
                implementation(libs.sqldelight.sqlite.driver)
                // JM 图床返回 webp，ImageIO 默认解不了；这个插件补上解码器
                implementation("com.twelvemonkeys.imageio:imageio-webp:3.12.0")
            }
        }
        val androidMain by getting { dependsOn(jvmCommonMain) }
    }

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }
}

android {
    namespace = "com.zycomic.app.desktop.core"
}

sqldelight {
    databases {
        create("DesktopDb") {
            packageName.set("com.zycomic.app.storage.db")
            dialect(libs.sqldelight.dialects.sql)
        }
    }
}