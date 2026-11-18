# CFComic 桌面端（Windows）

漫画 + 小说阅读器的 Windows 桌面版，Compose Multiplatform。

## 目录

| 路径 | 说明 |
|---|---|
| `desktop/core` | 共享逻辑层（线路配置、接口签名、图片管道、SQLite 存储、下载队列） |
| `desktop/app` | Compose Desktop 主程序（`CFComic.exe`） |
| `desktop/cli` | 命令行验证工具（探线路、抓章节、导入书源） |
| `desktop/source-api-jvm` | Mihon 扩展 ABI 的 JVM 实现 |
| `desktop/apk-loader` | APK 扩展加载器（dex → jar） |
| `core/common`、`i18n`、`i18n-sy` | 从 Android 工程共享的基础模块（桌面端编译所需） |
| `source-api/src` | 扩展 ABI 源码（`source-api-jvm` 直接引用） |
| `installed/` | 本地安装好的可运行版本（`CFComic.exe` 双击即用） |
| `release/` | 安装包产物（`CFComic-1.0.0.msi`） |

## 构建

```powershell
$env:ANDROID_HOME = 'D:\android-sdk'   # 共享模块含 Android 目标，需要 SDK
$env:PATH = 'D:\ZYcomic-harness\tools\wix;' + $env:PATH   # 打 MSI 需要 WiX

# 运行测试
gradlew :desktop:app:test

# 免安装绿色版（installed/ 用的就是这个）
gradlew :desktop:app:createDistributable
pwsh -File desktop\install.ps1 -InstallDir "$PWD\installed"

# Windows 安装包（MSI）
gradlew :desktop:app:packageDistributionForCurrentOS
# 产物：desktop\app\build\compose\binaries\main\msi\CFComic-1.0.0.msi
```

## 常用脚本

```powershell
# 一键：测试 -> 绿色版 -> MSI -> release\（-Install 顺带装到 installed\）
pwsh scripts\build-installer.ps1 -Install

# 共享模块双向同步（默认从手机端同步到桌面端）
pwsh scripts\sync-shared.ps1
pwsh scripts\sync-shared.ps1 -From desktop
```

## 稳定性设计

| 机制 | 位置 |
|---|---|
| 单实例锁（防止两个进程写同一个库）| `SingleInstance`（Main.kt）|
| 数据库每日自动备份，保留 5 份 | `LibraryStore.backupBeforeOpen` |
| 坏库自动改名隔离并重建 | `LibraryStore` 构造 |
| WAL + busy_timeout（并发写不报 locked）| `LibraryStore` 构造 |
| 小说缓存原子写入（.tmp + ATOMIC_MOVE）| `NovelCache.writeAtomically` |
| 线路故障转移（最多 3 条线路）| `ResilientManwa.call` |
| 请求失败静默重测线路后重试 | `AppState.manwaCall` / `jmCall` |
| Compose 场景销毁竞态过滤 | `CrashHandler.isComposeShutdownRace` |

## 数据目录

- 书库/设置：`%APPDATA%\ZYComic`
- 小说缓存：`%APPDATA%\CFComic\novel_cache`
- 诊断日志：设置 → 开发 → 导出诊断日志
