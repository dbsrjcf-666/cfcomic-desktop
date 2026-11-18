pluginManagement {
    resolutionStrategy {
        eachPlugin {
            val regex = "com.android.(library|application)".toRegex()
            if (regex matches requested.id.id) {
                useModule("com.android.tools.build:gradle:${requested.version}")
            }
        }
    }
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
        maven(url = "https://www.jitpack.io")
    }
}

dependencyResolutionManagement {
    versionCatalogs {
        create("kotlinx") {
            from(files("gradle/kotlinx.versions.toml"))
        }
        create("androidx") {
            from(files("gradle/androidx.versions.toml"))
        }
        create("androidxCompose") {
            from(files("gradle/compose.versions.toml"))
        }
        create("sylibs") {
            from(files("gradle/sy.versions.toml"))
        }
    }
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        google()
        maven(url = "https://www.jitpack.io")
    }
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

rootProject.name = "CFComic"

// 共享逻辑模块（core:common / i18n 由桌面端引用）
include(":core:common")
include(":i18n")
include(":i18n-sy")

// 桌面端：Windows 应用 + 命令行验证工具
include(":desktop:core")
include(":desktop:app")
include(":desktop:cli")
include(":desktop:plugin-api")
include(":desktop:android-stub")
include(":desktop:source-api-jvm")
include(":desktop:apk-loader")
include(":desktop:fake-extension")
include(":desktop:sample-plugin")
