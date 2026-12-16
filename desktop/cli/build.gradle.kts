import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
    application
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
    implementation(projects.desktop.core)
    implementation(kotlinx.coroutines.core)
    implementation(kotlinx.serialization.json)
}

application {
    mainClass.set("com.zycomic.app.cli.MainKt")
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8")
}

// CI 用的离线自检：不联网，覆盖加密/DTO/书架/下载存储四块。
tasks.register<JavaExec>("offlineCheck") {
    group = "verification"
    description = "运行离线自检（不联网）"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.zycomic.app.cli.MainKt")
    args("selftest")
}

// 端到端冒烟（联网）：线路 -> 排行 -> 详情 -> 章节 -> 图片 -> 离线落盘。
// 依赖真实站点，CI 里只在手动触发时跑。
tasks.register<JavaExec>("e2e") {
    group = "verification"
    description = "端到端冒烟（需要联网）"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.zycomic.app.cli.MainKt")
    args("e2e", "--pages", "2")
    workingDir = rootProject.projectDir
}
// 线路故障转移验证（联网）：故意用不可达线路，要求自动换线并成功。
tasks.register<JavaExec>("failover") {
    group = "verification"
    description = "验证线路故障转移（需要联网）"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.zycomic.app.cli.MainKt")
    args("failover")
    workingDir = rootProject.projectDir
}
// JM 源冒烟（联网）：搜索 -> 详情 -> 章节图片 -> 首图。
tasks.register<JavaExec>("jm") {
    group = "verification"
    description = "JM 源冒烟（需要联网）"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.zycomic.app.cli.MainKt")
    args("jm")
    workingDir = rootProject.projectDir
}
// 宇总排行（联网）：抓 B 站 / 腾讯 / 快看官方榜单。
tasks.register<JavaExec>("rank") {
    group = "verification"
    description = "抓取宇总排行（需要联网）"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.zycomic.app.cli.MainKt")
    args("rank", "BILIBILI", "--sub", "1")
    workingDir = rootProject.projectDir
}
// PicACG 冒烟（联网）：验签名；配了账号则跑全链路。
tasks.register<JavaExec>("picacg") {
    group = "verification"
    description = "PicACG 冒烟（需要联网；可选 PICA_EMAIL / PICA_PASSWORD）"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.zycomic.app.cli.MainKt")
    args("picacg")
    workingDir = rootProject.projectDir
}
