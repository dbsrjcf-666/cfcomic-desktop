import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("mihon.library")
    kotlin("multiplatform")
    kotlin("plugin.serialization")
    id("com.github.ben-manes.versions")
}

/**
 * 共享基础库：网络（OkHttp/拦截器）、偏好设置、存储、协程/字符串工具。
 *
 * 原先是 Android 专用库；现在同时产出 jvm 与 android 目标，让桌面端也能复用。
 * 切分原则：
 * - commonMain：纯 Kotlin + OkHttp/序列化（两边都可用）；
 * - jvmCommonMain：JVM 与 Android 共用但依赖 JVM 库的代码（RxJava）；
 * - androidMain：Context / WebView / UniFile / QuickJS / Android 日志等 Android 专有实现。
 */
kotlin {
    androidTarget()

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    applyDefaultHierarchyTemplate()

    sourceSets {
        val commonMain by getting {
            dependencies {
                api(kotlinx.coroutines.core)
                api(kotlinx.serialization.json)
                api(kotlinx.serialization.json.okio)

                api(libs.okhttp.core)
                api(libs.okhttp.logging)
                api(libs.okhttp.brotli)
                api(libs.okhttp.dnsoverhttps)
                api(libs.okio)

                implementation(libs.jsoup)
                implementation(libs.natural.comparator)
            }
        }

        val jvmCommonMain by creating {
            dependsOn(commonMain)
            dependencies {
                api(libs.rxjava)
            }
        }

        val jvmMain by getting {
            dependsOn(jvmCommonMain)
        }

        val androidMain by getting {
            dependsOn(jvmCommonMain)
            dependencies {
                api(libs.logcat)
                api(libs.preferencektx)
                api(libs.unifile)

                implementation(libs.libarchive)
                implementation(libs.image.decoder)
                implementation(libs.bundles.js.engine)

                implementation(projects.i18n)
                implementation(projects.i18nSy)

                implementation(sylibs.xlog)
                implementation(sylibs.exifinterface)
            }
        }
    }

    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=kotlinx.serialization.ExperimentalSerializationApi",
            "-Xexpect-actual-classes",
        )
    }
}

android {
    namespace = "eu.kanade.tachiyomi.core.common"
}