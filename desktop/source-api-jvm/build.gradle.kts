import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/**
 * 把 `source-api` 的**真实源码**编到 JVM 上，用于承载 Mihon 扩展的 ABI。
 *
 * 用 KMP 插件（只有 jvm 目标）是因为源码里有 `expect` 声明，普通 kotlin-jvm 模块不支持。
 * 不复制代码：直接引用 `source-api/src/commonMain`，靠 `exclude` 去掉依赖 app 模块的部分。
 */
plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.add("-opt-in=kotlinx.serialization.ExperimentalSerializationApi")
        }
    }

    sourceSets {
        val commonMain by getting {
            kotlin {
                srcDir(rootProject.layout.projectDirectory.dir("source-api/src/commonMain/kotlin"))
                // 依赖 app 模块（exh.* / eu.kanade.tachiyomi.network.*）的部分先排除
                exclude("**/exh/metadata/**")
                exclude("**/exh/md/**")
                exclude("**/exh/source/EnhancedHttpSource.kt")
                exclude("**/online/MetadataSource.kt")
                exclude("**/source/PagePreviewSource.kt")
                exclude("**/source/ResolvableSource.kt")
                exclude("**/source/LoginSource.kt")
                exclude("**/source/FollowsSource.kt")
                exclude("**/source/RandomMangaSource.kt")
                exclude("**/source/NamespaceSource.kt")
            }
            dependencies {
                implementation(projects.desktop.androidStub)
                implementation(projects.core.common)
                implementation(libs.rxjava)
                implementation(libs.jsoup)
                implementation(libs.logcat)
                implementation(libs.injekt)
                implementation(kotlinx.reflect)
                implementation(kotlinx.serialization.json)
                implementation(projects.i18n)
                implementation(projects.i18nSy)
            }
        }
        val jvmMain by getting {
            dependencies {
                implementation(kotlinx.coroutines.core)
            }
        }
    }
}