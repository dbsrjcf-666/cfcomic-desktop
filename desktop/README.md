# CFComic Desktop（Windows 端）

ZYComic（komikku / Mihon 系 Android App）的桌面移植。与 Android 端在**同一个 Gradle 构建**里，
共享层 `:desktop:core` 同时产出 jvm 与 android 两个目标。

## 状态

| 阶段 | 内容 | 状态 |
|---|---|---|
| P0 | 逻辑层抽取 + 网络/解密链路验证（命令行） | ✅ 实测通过 |
| P2 | Compose Desktop：浏览/搜索/书架 → 详情 → Webtoon 阅读器 | ✅ 可运行 |
| P1 | 数据层 | ✅ SQLite（SQLDelight + JDBC），旧 JSON 自动迁移 |
| P3 | 阅读器进阶 | 🟡 预取、翻话、分页模式已完成；双页跨页/分块解码未做 |
| P4 | 下载队列 + 离线阅读 | ✅ 实测 39 页整章 |
| P6 | 设置页（线路固定/存储统计/清理） | ✅ |
| P7 | 启动页快测缓存 / 平台开关 / 测速明细 | ✅ 24h 快测 + 平台开关 + 每平台成功/失败/百分比 |
| P8 | 浏览页混合标签 / 宇总排行 | ✅ 标签栏+管理+每 Tab 筛选；B 站/腾讯/快看排行与排名角标 |
| P9 | 浏览页禁漫号 / 随机本 / 刷新 | ✅ 正整数跳转、JM 连载更新随机本、宇总强制重抓 |
| P10 | 浏览页布局 / 宇总封面与点击 | ✅ 标签栏自动换行、旧源切换条移除、外部封面下载、唯一结果直进详情 |
| P11 | 设置页线路/开发合并 + 原地测速 | ✅ 重复按钮合并；测速不再跳启动页；刷新配置后立即重连；切源复用连接 |
| P12 | 哔咔链路 / 配置可见性 | ✅ 详情按页拉章节、图源回落内置域名、配置概览与变化说明、切分类显示加载中 |
| P13 | 哔咔分类与图片链路 | ✅ 分类改用主题标题、图源域名按实测修正、GET 探活、图片三级重试与失败重试按钮 |
| P14 | 图源测速明细 | ✅ 设置页逐个列出图源耗时/超时，并汇总可用数与最快域名 |
| P15 | 测速结果展示 + 浏览页多选 | ✅ 线路/图源列表带耗时；多选 + 批量加入书架/批量下载 |
| P16 | 加载提示去重 + 漫画/小说存储隔离 + 备份脱敏 | ✅ 列表页只保留内联 loading；`shelf_item.kind`；备份排除凭据 |
| P17 | 内容源接口收敛（阶段 A+B） | ✅ `SourceApi` + 5 个适配器；loadRank/search/detailOf/chaptersOf/openChapter/downloadChapter 不再按源分支 |
| P18 | 小说 / 漫画代码拆分（阶段 A） | ✅ 小说状态与持久化移到 `NovelSession`；`AppState` 只留导航动作 |
| P19 | 连接 / 线路 / 测速拆分（阶段 C） | ✅ `SourceSession` 持有客户端、线路计划、平台开关、线路池、测速结果与耗时历史 |
| P20 | 小说动作迁移（阶段 A 收尾） | ✅ 45 个小说动作搬进 `NovelSession`；壳层依赖走 `NovelHost` 回调 |
| P21 | 每源 `connect()`（阶段 D） | ✅ `SourceApi.connect` + `supportsDownload` / `refreshOffline`；`bootstrap` 不再按源分支 |
| P22 | 桌面端 UI 第一轮 | ✅ 筛选折叠、自绘图标 + tooltip、Ctrl+1/2/R 与 `/`、右键菜单、设置页限宽 |
| P23 | 桌面端 UI 第二轮 | ✅ 统一空态/加载态、详情页操作分层与紧凑章节行、阅读器图标工具栏、颜色收口 |
| P24 | 搜索历史合并 + 设置分页 | ✅ 历史只在下拉里、最多 5 行可滚动、清空置顶；`线路与测速` / `图源` 分页 |
| P25 | 跨源跳转修复 + token 加密 | ✅ `currentSourceApi` 跟随 `overrideSource`；`openGlobalHit` 先连目标源；哔咔 token AES-GCM 落库 |
| P26 | 漫蛙账号登录 | ✅ CookieJar + login/userInfo/logout + 设置页账号卡片 + CLI `manwaaccount` |
| P27 | 应用图标 + 收藏同步 | ✅ 自绘 CFComic 图标（窗口/任务栏/exe/MSI/快捷方式）；`favorites/history/setFavorite` + 设置页双向同步 |
| P28 | 签到 + 历史同步 + 书架联动 | ✅ `welfare` 签到（登录/启动自动补签）、导入站点历史、加/移书架自动同步站点收藏 |
| P29 | 书名完整显示覆盖所有网格 | ✅ 浏览/搜索/全局搜索/宇总排行/书架/历史都跟随「显示」页的书名设置 |
| P30 | 线路池只认配置文件 | ✅ 删除内置备用线路与图源域名混入；线路取 lines/lines2，图源取 sources/sources2；设置页数量随配置更新 |
| P31 | 测速历史裁剪 + 配置字段提示 | ✅ `probe_history` 只保留当前池内线路；配置出现未知字段（如 lines4）时设置页提示 |
| P32 | 阅读时预加载整章 | ✅ `ReaderPrefetcher` 3 并发把整章字节写进磁盘缓存（不解码）+ 设置开关；顺手修了分页模式只预取当前屏的 bug |
| P33 | 下一话预热 + 底部状态栏 | ✅ 读到末尾预热下一话前 10 页（`NextChapterPrefetcher`）；`AppStatusBar` 常显源/线路/任务/预加载进度 |
| P34 | 图片加载健壮性与提速 | ✅ 失败自动重试（取消不误判 + 20s TTL + 换图源）；图片客户端连接复用；JM 条带还原改用 Skia 原生 |
| P35 | 阅读器缩放 | ✅ 顶栏 −/百分比/+ + `+ - 0` 键 + Ctrl+滚轮；50%~300% 持久化；缩小走「图片变窄居中」，分页模式放大可拖拽 |
| P36 | 裸 IP 图源改写 + 翻话兜底 | ✅ 封面/正文图地址是裸 IP 时按路径改写回图源池域名（优先测速选中的图源）；JM 没有 `prev/next` 时按目录顺序补上上一话/下一话 |
| P37 | 书架隐藏（隐身） | ✅ 隐藏的书仍在原位但封面不下载、书名/进度占位；口令 AES-GCM 落库、重启重锁；卡片/多选/顶栏入口 + 设置页口令管理；历史页同步遮住 |
| P38 | 卡片统一 + 隐藏入口补齐 | ✅ 书架/历史改用浏览同一套 `MangaCard`/`MangaRow` 并支持右键菜单；浏览右键/多选也能隐藏（加入书架并遮罩）；浏览多选改成带文字的 chip；书架顶栏收成两行、隐藏入口一直显示 |
| P39 | 漫画模式界面统一 | ✅ 新增 `UiKit`（PagePadding / PageTitle / SelectionBar / platformLabel）；浏览多选条搬到页面底部与书架一致、搜索页补上；全局搜索改用同一套卡片 + 来源角标；历史补网格模式；各页留白统一 20/16 |
| P40 | 历史多选 + 同功能按钮统一 | ✅ 历史页多选（底部 SelectionBar：隐藏/取消隐藏/从历史删除）；新增 `ToolbarButton`（多选/筛选/检查更新/隐藏/清空…全站同一外观）；`requestUnhideShelfItems` 补锁校验 |
| P41 | 体验优化六项 | ✅ 右键「继续阅读」（跨源先切源确认再直开阅读器）；列表滚动位置恢复（浏览/搜索/全局/书架/历史）；阅读器跳页输入框 + 底部进度条；章末「下一话」大按钮（条漫页脚 + 分页浮层）；下载页按书折叠 + 一键离线阅读；Ctrl+K 命令面板（搜书续读 + 常用动作，过滤隐藏书） |
| P42 | 网络层提速 | ✅ `raceCandidates` 图源并发竞速（hedged request，800ms 追加下一候选，快失败立刻换）；`ImageHostHealth` 域名健康度（连续失败 2 次冷却 60s 排末尾、竞速胜者下次排第一）；设置页「预取并发数 1~6 路」「下一话预热页数 3~30 页」可调且持久化 |
| P43 | 阅读器收尾 | ✅ 保存当前页图片（`图片\CFComic\<书名>\<章节>_<页码>`，顶栏按钮 + 底部提示）；阅读滤镜原图/黑白/反色（设置页 + 顶栏循环切换，不改原图）；翻页动画开关；双页跨页匹配（横版页独占一屏，`ImageAspectCache` + `buildDoubleScreens`） |
| P44 | 数据安全 | ✅ 备份脱敏补漏（`shelf_hide_pwd` / `shelf_hidden_ids` 不进备份）；漫蛙 cookie 用 SecretStore 加密落库并自动迁移旧明文；扩展下载 `PK` 魔数校验（拦镜像返回的网页）、安装前信任提示、按版本号比较显示「更新 / 重装」 |
| P45 | 文档自查清理 | ✅ 根 README 功能矩阵 / P0~P2 缺口 / 建议补齐顺序 / 自查清单按 1.20~1.29 现状重写；`AppState` 拆分留待后续纯重构版本 |
| P46 | 书架智能筛选 | ✅ 筛选面板新增「未读/已读」「已下载/未下载」「仅显示已下载」三组（默认全部、偏好不落库）；判定抽为纯函数 `ui/ShelfFilter.kt`（已读口径 `lastPage + 1 >= lastPageTotal`）；已下载集合 IO 协程扫描 + 非持久化 `downloadsRevision`/`invalidateDownloads()` 刷新；不做「已完结」（书架侧无该字段）。测试 402 → 416（`ShelfFilterTest` 8 + `ShelfFilterScreenTest` 6） |
| P47 | 阅读器点击区自定义 | ✅ 分页阅读器左/中/右三块点击区动作可选（上一页/下一页/菜单/无），默认保持 左=上一页、中=无、右=下一页；「菜单」= 切换 `readerImmersive`（顶栏 + 底部进度条）；纯函数 `ui/TapZone.kt`（RTL 映射 + `width<=0` 兜底）；`AppState` 新增 `reader_tap_left/center/right` 三个持久化 KEY（非法值回退默认）；设置页「阅读」分区三行 × 4 chip（`settings-tap-{left|center|right}-{prev|next|menu|none}`）；条漫模式未接入。测试 416 → 430（`ui/TapZoneTest` 7 + `ReaderTapZoneStateTest` 4 + `ui/ReaderTapZoneUiTest` 2 + `ui/SettingsTapZoneTest` 1） |
| P48 | 条漫自动滚动 | ✅ 条漫（WEBTOON）模式自动匀速滚动：顶栏文本开关（仅条漫模式显示，默认关、不持久化，文案「开启自动滚动」/「关闭自动滚动」，`stateDescription` 区分滚动中/已暂停）；空格在开启时暂停/恢复、未开启保持下翻一屏；单击在开启时暂停/恢复、未开启无动作（双击 1↔2 缩放保持不变，顺手修 `pointerInput` 捕获旧 `zoomed` 导致 2→1 失效）；手动拖动/缩放/进度条/跳页/条漫方向键/PageUp/PageDown/Home/End 自动暂停，滚动到底停住不自动翻章，切章/切模式重置；速度 1~5 档（默认 3，设置页「阅读」分区滑杆 `settings-auto-scroll-speed`，`KEY_READER_AUTO_SCROLL_SPEED` 持久化）；纯逻辑状态机/步进在 `ui/AutoScroll.kt`。测试 430 → 453（`ui/AutoScrollTest` 8 + `ReaderAutoScrollStateTest` 6 + `ui/ReaderAutoScrollUiTest` 8 + `ui/SettingsAutoScrollTest` 1） |
| P49 | 搜索界面对标浏览界面统一 | ✅ 搜索页（复用 `BrowseScreen`）补齐与浏览页一致的页壳：搜索筛选条（状态：全部/连载/完结；排序：默认/书名/作者，纯函数 `SearchResultFilter.kt`，`hasSearchStateData` 判定无连载状态数据源时不显示状态行，客户端筛选已加载结果、空态/加载更多按未过滤 `results` 判定，空态提示区分有无下一页/是否加载中）；多选入口 `search-multi-toggle` + 筛选/排序/新搜索时裁剪 `browseSelection`、`selectAllBrowse` 搜索页改 toggle（只选当前可见集）；空态 `EmptyState(title+hint)`、标题行 `PageTitle`、加载态 `LoadingState` 统一；来源角标 `badge = platformLabel(当前源)` + 共用 `PlatformBadge`（中性深色遮罩 + 平台色圆点 + 白字，搜索/浏览/全局搜索统一），`UiKit.kt` 新增 `sourceColor` / `browsePlatformColor`；视觉收口：空态/加载态占位 180dp、「加载更多」改 `ToolbarButton`、`FilterBar` 折叠摘要 `weight(1f)` + chip 行距 8dp；筛选/排序为内存态不持久化、新搜索重置（`loadMore` 不清）。测试 453 → 474（`SearchResultFilterTest` 9 + `ui/SearchBrowseUnifyTest` 12） |
| P5 | 打包 | ✅ 135.6MB exe（内置运行时，含 java.sql） |
| P5 | CI | 🟡 工作流已写好，待推送验证 |
| KMP | `:desktop:core` 的 jvm + android 双目标 | ✅ 均编译通过 |

## 目录结构

```
desktop/
├── core/    :desktop:core   共享逻辑（KMP）
│   ├── src/commonMain/      DTO、序列化器、配置解析、URL 拼接、SQLDelight schema
│   ├── src/jvmCommonMain/   JVM+Android 共用：Crypto、OkHttp、图片管道、下载队列
│   ├── src/jvmMain/         SQLite 存储（JDBC）、Base64 actual
│   └── src/androidMain/     Base64 actual
├── app/     :desktop:app    Compose Desktop 应用
└── cli/     :desktop:cli    命令行验证工具
config/doh.json              线路配置本地快照
```

## 怎么跑

在**仓库根目录**执行（与 Android 端同一套 Gradle 任务）：

一键复现 CI（自检 + 双目标编译 + 可选打包）：

```powershell
pwsh -File desktop/ci.ps1            # 自检 + 双目标编译
pwsh -File desktop/ci.ps1 -Package   # 额外打 Windows 分发包
```

分步执行：

```bash
./gradlew :desktop:cli:offlineCheck          # 离线自检（46 项，不联网）
./gradlew :desktop:app:test                  # 界面/状态测试（474 项，不联网）
./gradlew :desktop:cli:e2e                   # 端到端冒烟（联网，16 项）
./gradlew :desktop:cli:failover              # 线路故障转移（联网，3 项）
./gradlew :desktop:cli:jm                    # JM 源冒烟（联网，18 项）
./gradlew :desktop:cli:picacg                # PicACG 冒烟（联网；有账号则跑全链路）
./gradlew :desktop:cli:rank                  # 宇总排行（联网；B 站默认，可 --args="rank TENCENT --sub pay"）
./gradlew :desktop:app:run                   # 启动桌面应用
./gradlew :desktop:app:createDistributable   # 打包
```

单独验证共享层两个目标：

```bash
./gradlew :desktop:core:compileKotlinJvm
./gradlew :desktop:core:compileDebugKotlinAndroid
```

## 功能与实现要点

### 连接 / 线路 / 测速（`SourceSession` + `SourceApi.connect`）

- `SourceSession`（`desktop/app/.../SourceSession.kt`）持有与站点打交道的运行态：已建立的客户端、当前线路、平台开关、线路池/图源池、测速进度与耗时历史。
- 判定也在这里：`isActive(源)`（替代 `source == ContentSource.X`）、`currentLine(源)`、`hasLiveClient(源)`、`fastProbeCacheFresh()`、`orderedByHistory()`。
- 每个源在自己的 `SourceApi.connect(config)` 里决定怎么连；`bootstrap()` 只读配置、刷线路池、置 busy/error，不再按源分支。
- `supportsDownload`（本地源 false）与 `refreshOffline()`（本地重新扫描、插件重载）把剩下两处离线特判也收进了接口。
- 落盘仍由会话负责：`plan_manwa` / `plan_jm` / `plan_picacg`、三个 `*_image`、`*_enabled`、`probe_history` / `last_full_probe_at`，格式与旧版一致。
- `SourceSessionTest`（8 项）+ `SourceConnectTest`（5 项）覆盖开关落盘、计划持久化、测速历史、快测缓存、各源连接与离线刷新。

### 小说 / 漫画代码拆分（`NovelSession`）

- `NovelSession`（`desktop/app/.../NovelSession.kt`，约 1000 行）就是小说模式的全部：书架/历史、书源规则、搜索/浏览、详情/阅读、排版、进度、书签、离线缓存，以及 45 个动作（打开、翻章、搜索、缓存整本、导入导出…）。
- 与壳层只通过 `NovelHost` 接口交互：`libraryStore` / `notify` / `currentError` + `reportError` / `currentScreen` + `replaceScreen` / `navigateTo` / `reloadLibrary` / `searchBoxText` / `recordSearchHistory` / `isOnShelf` / `removeFromShelf` / `setAppMode` / `backgroundScope`。`AppState` 用一个私有匿名对象实现它。
- 持久化仍由会话负责（`novel_*` 键），`AppState.init` 只调用 `novel.loadFrom(store)`。
- UI 与测试统一调用 `state.novel.<动作>()`。
- `NovelSessionSplitTest`（5 项）+ `NovelSessionActionsTest`（6 项）覆盖状态隔离、落盘往返、书签、进度、书架、模式切换。

### 启动测速与平台开关

- 首次启动完整测速；24 小时内再次启动沿用快测缓存（`ProbeCachePolicy.TTL_MS`），过期自动完整测速。
- 启动页显示每个平台「线路 已测/总数（可用/失败）」和百分比、已就绪 N/M，可随时「重新完整测速」。
- 漫蛙/JM/哔咔可在启动页和设置页独立开关；关闭后不参与启动测速，并从浏览源切换、全局搜索中隐藏；至少保留一个。
- 平台开关/重新测速通过 `prepareGeneration` 取消旧一轮，避免两轮结果互相覆盖。
- 测试：`PlatformRouteProbeTest`、`StartupProbeTest`、`StartupScreenTest`。

### 网络与线路

- `ManwaInterceptor` 逐行移植自 Android 端：统一追加 `facility/deviceid/timestamp`，按
  `MD5(ts + salt)` 计算 `X-Token`，响应非 JSON 时用 AES-256-ECB 解密（时间戳必须与请求一致）。
- `RouteSelector` 并发探测线路后选最快。实测 12 条里通常 6 条可用，其余被 RST 或 DNS 污染。
- `ResilientManwa` 包一层故障转移：任何请求失败就**排除当前线路**重新选一条并重试**一次**，
  换线后通过回调更新 `app_state.last_line` 与 UI 上的线路标签。只重试一次是刻意的——
  连续失败说明是全局网络问题，再试只会拖慢报错。
- 上次成功的线路存在 `app_state.last_line`，下次启动先试它（4 秒超时），可用就直接进，
  省掉并发探测的等待。

### 浏览 / 搜索 / 分页

接口的排行榜与搜索都接受 `page` 参数。`AppState` 记住当前页与关键词，网格底部的「加载更多」追加下一页：

- 追加时按 id 去重（服务端跨页可能重复）；
- 加载更多不走全屏 loading（用底部小转圈），避免已有内容被遮住；
- 返回空页即认为到底，按钮自动隐藏。

### 漫蛙分类

浏览页在漫蛙下有「排行榜 / 分类」两档。分类选中后是四行筛选 + 一行标签：

| 行 | 选项 | 接口参数 |
|---|---|---|
| 性向 | 全部 / 一般向 / 禁漫向 / BL向 / TL向 / GL向 | `gender`（-1 表示全部） |
| 地区 | 全部 / 日漫 / 国漫 / 韩国 / 台漫 / 其他 / 未分类 | `area` |
| 状态 | 全部 / 连载 / 完结 | `end` |
| 排序 | 最新 / 新漫 / 收藏 / 最旧 | `st` |
| 标签 | 不限 + 10 个常用标签 | `tag`（逗号分隔可多选，界面暂时单选） |

数值直接取自 Android 端 `BrowseViewModel.GENDERS/AREAS/ENDS/STS`，是接口要的原始值，不是下标。
顶部显示「性向 · 地区 · 状态 · 排序 · 标签 · 已加载 N 条」。

### 图源故障转移

漫蛙的 `piclist` 里常是**已经带域名的绝对地址**，而服务端推荐的图源域名可能先挂
（实测推荐域名超时、其余域名里仍有可用的）。所以：

1. `ImageHostPicker` 并发探 `currentImgDomain + imgDomains`，选第一个能连上的；
2. `ChapterUrls.pages(content, preferredHost)` 会把**绝对地址的 host 也改写**成选中的域名——
   只替换相对路径的拼接是不够的，那样故障转移形同虚设；
3. 选中的域名在会话内缓存；
4. **裸 IP / 旧域名改写**（1.21.0）：站点偶尔把地址写成 `https://52.128.242.34:8088/static/upload3/...`，
   这种地址不在图源池里、换不到备用域名，实测还连不上（书架封面就是这么全挂的）。
   `ImageHostGroups.rewriteHost()` 按路径特征认出来源（漫蛙 `/static/upload*`、JM `/media/albums|photos/`）后
   改写成该源图源池里**测速选中的域名**；插件封面 / 小说封面 / 哔咔 `tobeimg` 路径对不上，不会被误改。
   `imageCandidates()` 给出的尝试顺序是「改写后的域名 → 原地址 → 同组备用域名（最多 2 个）」，
   首选地址失败仍退避 400ms 重试一次。图片客户端连接超时 4s（读 20s / 调用 45s），不可达的图源不会让封面干等。

### JM 源

`core/.../net/JmApi.kt` + `JmInterceptor.kt`，是最小可用集：`/search`、`/album`、`/chapter`。

和 Manwa 的协议完全不同：

| | Manwa | JM |
|---|---|---|
| 鉴权 | query `timestamp/deviceid` + 头 `X-Token` | 头 `token=md5(ts+salt)`、`tokenparam="ts,版本"` |
| 响应 | 整体 AES-256-ECB 密文 | `{code,data}` 信封，`data` 字段单独加密 |
| 图片 | AES/CBC 加密流 | 不加密，但地址带 `_jm_scramble` 参数 |
| 线路 | 配置 `lines` / `sources` | 配置 `lines2` / `sources2` |

几处只有读 Android 端源码才知道的细节：

- 章节图片在 `images[]` 字段（不是 `series[]`）；
- 单话专辑的 `series` 是空数组，要用**专辑 id** 合成"第1话"；
- 图片 URL = `https://<图源域名>/media/photos/<章节 id>/<图片名>?_jm_scramble=<scramble_id>`；
- 封面 = `https://<图源域名>/media/albums/<专辑 id>_3x4.jpg`。

**已接入 UI**：顶栏「漫蛙 / JM」切换内容源，选择持久化在 `app_state.content_source`。
切到 JM 后：**自动加载推荐**（`/promote`）或分类（`/categories/filter`），搜索走 `/search`，
详情走 `/album`，阅读走 `/chapter`，下载复用同一套离线存储。浏览页顶部有分类筛选条
（推荐/同人/单本/短篇/韩漫/美漫/其他/Cosplay/3D/漢化組，slug 来自 Android 端白名单）。

四种浏览模式，界面上是「模式」+ 次级筛选（分类模式下有两行分类 + 一行排序）：

| 分类模式的三行 | 内容 |
|---|---|
| 第 1 行 | 推荐 / 分类 / 连载 / 周更 |
| 第 2、3 行 | 10 个分类，每行 5 个（避免横向滚动） |
| 第 4 行 | 排序：最新 / 总排行 / 月排行 / 周排行 / 日排行 / 最多图片 / 最多喜欢 |

分类页顶部还会显示「分类名 · 排序 · 已加载 N 条」。


| 模式 | 接口 | 参数 |
|---|---|---|
| 推荐 | `/promote` | 页码**零基**（对外 1 基，内部减 1） |
| 分类 | `/categories/filter` | `c=<slug>&o=mr`，slug 来自 Android 端白名单 |
| 连载 | `/serialization` | `type=all&date=<1..7 星期>` |
| 周更 | `/week` → `/week/filter` | 先取 `categories[]` 期号，再 `id=&type=manga` |

响应结构有两种，别混：
- `/promote` 是**区块数组** `[{type, content:[...]}]`，只有 `type=="promote"` 或含 `category_id` 的块才是卡片；
- `/serialization` 与 `/week/filter` 是 `{total, list[]}`（不是 `content[]`）。

### PicACG 源（仅核心客户端）

`core/.../net/PicacgApi.kt`，和另外两个源完全不同的鉴权：

| | Manwa | JM | PicACG |
|---|---|---|---|
| 鉴权 | 头 `X-Token` | 头 `token` | 头 `signature` + `nonce` + `time` + `api-key` |
| 算法 | AES-256-ECB | AES-256-ECB（信封内字段） | **HMAC-SHA256** |
| 是否要登录 | 否 | 否 | **是**（除登录/注册外全部接口） |

签名消息 = `(路径去掉开头斜杠 + 秒级时间 + nonce + 小写方法 + API_KEY)` **整体转小写**后做 HMAC-SHA256。
整串转小写会把 `%2F` 变成 `%2f`，这是协议要求，不是 bug。

**验证方式**：Android 端 `PicacgSignerTest` 里有 4 组官方向量，移植后逐条对比（`offlineCheck` 第 6 节）。
另外用"故意错误的凭据"打真实服务端，返回 `code=400 error=1004 invalid email or password`，
说明签名、请求头、信封解析都对——如果签名错了，拿到的是签名类错误。

**已接入 UI**：顶栏第三个源「哔咔」，设置页有账号登录（邮箱/密码），token 存在 `app_state.picacg_token`。
未登录时切到该源会提示去设置里登录，不会静默空白。

> ⚠️ **未用真实账号验证过内容链路**：浏览/搜索/详情/图片的实际返回结构是按 Android 端代码写的，
> 但没有账号跑不了。设置 `PICA_EMAIL`/`PICA_PASSWORD` 后可用 `cli picacg` 跑完整链路验证。
> 另外 token 以明文存在本地 SQLite 里（Android 端用加密存储），这是桌面 MVP 的取舍。

- `ImagePipeline`：下载 → 判断是否需要解密 → AES/CBC/NOPADDING 解密 → 魔数校验。
- 没有接 Coil 3，而是自建 `RemoteImageCache`：Manwa 的图是加密流，Coil 要写自定义 Fetcher
  才能解密，接入面更大。缓存**按字节封顶 192MB**（条漫单页解码后可能几 MB，按条数算会撑爆）。
- 同一张图可能被"可见项"和"预取"同时请求，`loadRemoteImage` 用按 URL 的 `Mutex` 合并成一次下载。

### 书架与进度（SQLite）

`core/src/jvmMain/.../storage/LibraryStore.kt`，schema 在 `core/src/commonMain/sqldelight/.../Library.sq`，
落盘 `%APPDATA%\ZYComic\library.db`。

- `shelf_item` 一张表同时承载书架与历史（`on_shelf` 区分），避免两套 ID 映射对不上；
- 换掉 JSON 单文件的原因：整文件重写时两个实例会互相覆盖、无事务保证、不好加排序/搜索；
- 首次打开时若同目录有旧版 `library.json`，导入后改名 `.migrated`，重复打开不会重复导入。

### 阅读器：双页 / 从右到左

分页模式顶栏有两个开关（持久化）：

- **双页**：每屏并排两页，页码从 `0/1`、`2/3` … 成对映射；单数尾页独占半屏；
- **从右到左**：`HorizontalPager(reverseLayout = true)`，且双页时偶数页在右、奇数页在左（日漫方向）。

进度仍以**真实页码**为准（`pageIndex`），双页只是把"屏索引"换算成页码：`screen*2`。

### 扩展 APK（Android 兼容层）

桌面上可以直接加载 **Mihon/Android 扩展 APK**（不是模拟器，是字节码转换）：

```
APK(classes*.dex) → dex-translator → JVM class → URLClassLoader → 反射发现 Source 子类 → 适配成 DesktopSource
```

- 扩展目录：`%APPDATA%\ZYComic\extensions`（放 `.apk`），设置页「重新加载」后出现在源列表；
- 依赖由宿主提供：`source-api` 的 JVM 版本（`desktop/source-api-jvm`）、OkHttp、RxJava、jsoup、kotlin-stdlib；
- Android API 由 `desktop/android-stub` 垫片提供：`Uri`、`Context`、`SharedPreferences`（内存）、`Application`、`Log`、`Build`、`@Stable`；
- 转换缓存放在 `%APPDATA%\ZYComic\apk-cache\<apk 名>\`，重复加载会复用；
- **没有沙箱**：扩展与宿主同 JVM。

已知限制：

- 只垫了扩展常用的 Android API；如果扩展在**启动期**用到别的（如 `android.text`、`Bitmap`），会在类加载/实例化时报错；
- 多 dex 逐个转换，但扩展如果依赖自身 APK 内的资源文件（`assets/`、`res/`），目前取不到；
- 真实 Mihon 扩展尚未做端到端验证（见 `desktop/apk-loader` 的自检任务）。

自检方式（用 d8 生成的真实 DEX 假扩展）：

```bash
./gradlew :desktop:fake-extension:compileKotlin
# 用 build-tools 的 d8 把 class 转成 classes.dex，压成 apk 放进一个目录
./gradlew :desktop:apk-loader:apkCheck -PapkDir=<该目录>
```

### 插件源（JVM）

`desktop/plugin-api` 定义了最小契约 `DesktopSource`，`desktop/sample-plugin` 是可运行的样板：

```kotlin
interface DesktopSource {
    val id: String; val name: String
    suspend fun browse(page: Int): List<PluginManga>
    suspend fun search(query: String, page: Int): List<PluginManga>
    suspend fun detail(mangaId: String): PluginManga?
    suspend fun chapters(mangaId: String): List<PluginChapter>
    suspend fun pages(chapterId: String): List<String>
}
```

- 打包成 jar，在 `META-INF/services/com.zycomic.app.plugin.DesktopSource` 登记实现类；
- 放进 `%APPDATA%\ZYComic\plugins`，在设置页「重新加载」；
- 每个 jar 一个独立 ClassLoader，加载失败按插件收集错误，不影响应用；
- **没有沙箱**：插件与宿主同 JVM，能读写文件和网络，只装信任的插件。

示例插件把环境变量 `ZYCOMIC_SAMPLE_DIR` 指向的文件夹当成一个源。

### 换源（源迁移）

详情页「换源」：选目标源（漫蛙/JM/哔咔）→ 用当前标题去搜 → 从候选里挑一个完成迁移。

- 迁移会**新建一条书架记录**（保留"是否在书架"和分类），删除旧条目；
- **阅读进度会重置**——两边章节 id 体系不同，强行映射只会错位，这是刻意取舍；
- 只支持网络源之间互迁：本地/插件源的 id 与网络源不通用。

### 本地漫画（CBZ / 图片文件夹）

设置页「本地漫画」选择目录后，顶栏出现「本地」源：

- 支持 `.cbz` / `.zip` 和**图片文件夹**，只扫描所选目录第一层；
- 压缩包**懒解压**到 `%APPDATA%\ZYComic\localcache\<hash>`，返回 `file://` URL 复用现有图片管道；
- 缓存键 = 路径 + 修改时间，文件变了会重新解压；
- 中文文件名、`__MACOSX`、非图片条目都会被正确忽略；页序按自然排序（`2.jpg` 在 `10.jpg` 前）。

### 全局搜索

搜索框旁「全局」按钮：一次查漫蛙 / JM / 哔咔 / 本地，结果按来源分组，每条带来源标签。
点击结果会用 `overrideSource` 临时切换到对应来源再进详情，回到浏览页时自动清除。

### 更新检查

书架工具栏有「检查更新」：逐本按**自己的来源**重新取详情，比较章节数（`known_chapters`）。

- 加入书架时记录来源与当时的章节数；
- 章节数变多 → 该条显示「有新章节」；
- 本地漫画跳过；串行请求，避免同时打多个源被限流。

书架条目新增两列 `source` / `known_chapters`（老库升级会 `ALTER TABLE` 补上）。

### 书架排序 / 显示模式

书架分类条下面是排序条：`加入时间` / `最近阅读` / `标题`，右侧可切换 `列表视图` / `网格视图`。
两者都持久化在 `app_state`（`shelf_sort` / `shelf_display`）。网格是 5 列封面卡片。

### 备份 / 导入

设置页「备份与外观」：

- **导出备份**：把书架条目、分类、键值状态写成 JSON（`BackupPayload`，含 version 字段）；
- **导入备份**：按 `mangaId` 覆盖合并，不删除备份里没有的条目；分类按**名字**对齐后重建并重新关联；
- 坏文件不会崩，返回明确错误。

不用 protobuf：桌面端只服务自己，JSON 可读、可手改、跨版本容错好。

### 主题

深色（默认）/ 浅色两套配色，设置页一键切换，持久化在 `app_state.theme_mode`。

### 统计

设置页显示：书架数、历史数、已开始章节数、分类数（由已有数据推导，不额外记流水）。

### 详情页

- **章节筛选**：全部 / 未下载 / 已下载，右侧显示章数；
- **相关推荐**：漫蛙详情返回的 `love_list` 以横向卡片展示，点击进入该作品。

### 书架分类

书架顶部有分类筛选条：`全部` / `未分类` / 自建分类 / `+ 新建分类`。

- 每本书右边有「归类」，弹出分类列表（含"未分类"）；
- 删除分类时书回到未分类，**不删书**；
- 落库是两张表：`shelf_category` + `shelf_item.category_id`（0 = 未分类）。

**老库升级**要同时做两件事：`ALTER TABLE shelf_item ADD COLUMN category_id` **和**
`CREATE TABLE IF NOT EXISTS shelf_category`。我第一版只补了列，结果老用户升级后一读分类就
`no such table: shelf_category` 崩溃——所有测试都用新建的临时库，完全没暴露。
现在 `LibrarySelfCheck` 里有一条专门模拟旧版表结构的回归测试。

### 书架隐藏（隐身）

「隐藏」不是移出书架：书还在原位，但别人扫一眼看不出是什么书，自己点开要先验口令。

- 隐藏条目：**封面不下载**（画 🔒 占位块）、书名显示「已隐藏的漫画」、进度/分类/来源/更新提示都不显示；
  关键词筛选也不匹配被隐藏的书（否则搜书名就能把真名筛出来）。历史页里同一本也一起遮住。
- 口令：`SecretStore`（本机密钥 AES-GCM）加密后存 `app_state.shelf_hide_pwd`；`shelf_hidden_ids` 存隐藏集合。
  未设口令时第一次隐藏会先弹「设置隐藏口令」（≥4 位），设完才隐藏。
- 解锁只对本次会话有效，重启自动上锁；顶栏有「🔒 解锁隐藏（N 本）／🔓 上锁」。
  点被遮住的书 → 口令框 → 输对后继续原动作；锁着时「取消隐藏」也要先验口令。
- 入口：卡片/行上的「隐藏・取消隐藏」（1.23.0 起移进右键菜单）、多选工具栏的「隐藏」「取消隐藏」、
  浏览页右键「隐藏（加入书架并遮住）」+ 多选工具条「隐藏」、历史页右键「隐藏 / 取消隐藏」、
  设置 → 存储 → **书架隐藏**（设置/修改/清除口令；清除会一并取消全部隐藏）。
- 「第一次隐藏必须先设口令」统一由 `AppState.requestHideShelfItems()` 挂起 `pendingHideIds`，
  AppRoot 里的 `ShelfHideHost()` 弹设置口令框（设完自动落隐藏），所有入口行为一致。
- 被隐藏的书在**浏览 / 搜索 / 历史 / 书架**里一律遮罩，点它先弹口令框（`state.requestShelfHideUnlock()`）。
- 移出书架会一起清掉隐藏标记；隐藏只在本机生效，不会去站点取消收藏。

### 阅读器

两种模式，**共用同一个"当前页"位置**，切换时互相对齐（`pageIndex` 是唯一真相，
webtoon 由 `firstVisibleItemIndex` 同步、paged 由 `settledPage` 同步）：

- **WEBTOON**（默认）：竖向连续滚动，`LazyColumn` + 按宽铺满；
- **PAGED**：单页左右翻页，`HorizontalPager` + `ContentScale.Fit`，适合横版/整页内容；
- 顶栏一个按钮切模式，选择持久化在 `app_state.reader_mode`，下次打开沿用。

Webtoon 断点：
- 恢复上次页码；滚动到新页**立即**落盘进度（早先用 600ms 防抖，代价是 Esc 秒退会丢最后一页）；
- 预取：`snapshotFlow` 监听可见范围，提交「后 5 页 + 前 2 页」；
- 双击切换 1x / 2.2x 缩放，放大后拖拽平移；
- 键盘：Space/→ 下翻、← 上翻、Home/End 首尾、Esc 退出、F11 全屏；
- **目录**：顶栏「目录」打开章节目录（当前章高亮、显示已读标记），可直接跳到任意章节；
- **章节内翻话**：接口的 `ChapterContent.prev/next` 给出相邻章节 id，顶部据此显示「上一话 / 下一话」。
  JM 的章节接口从不返回这两个字段，所以用 `AppState.neighborChapterIds()` 按目录顺序兜底
  （顺序与详情页一致，走 `normalizedChapters`；详情页打开时把已拉到的目录一并带进阅读器，
  翻话时优先用 5 分钟目录缓存，不多打接口）。漫蛙把 `prev/next` 写成 `0` 时同样视为「没有相邻章节」。
  翻话前先落当前进度，翻话时不入返回栈；`LazyListState` 与缩放按 `chapterId` 重建，切章回到顶部。

### 手动检查工具（联网，不进 CI）

三个无界面入口，用 `java -cp <runtimeClasspath> <MainClass>` 运行：

| 类 | 作用 |
|---|---|
| `ReaderSelfCheckKt <chapterId> [页数]` | 下载 → 解密 → 解码指定章节前几页，打印尺寸 |
| `LibrarySelfCheckKt` | 进度落盘/恢复、阅读模式、固定线路、内容源持久化 |
| `SourceSelfCheckKt [manwa\|jm]` | 跑一次 `bootstrap()`，断言浏览页非空且无错误 |
| `FlowSelfCheckKt [manwa\|jm] [--skip-download]` | **流程级**：引导 → 详情 → 开阅读器 → 记录进度 → 书架续读 → 下载 → 离线打开（`file://`） |

`SourceSelfCheckKt` 与 `FlowSelfCheckKt` 是为两类真实问题加的：

- `SourceSelfCheckKt`：`bootstrap()` 的 JM 分支早期只探测线路、没调用 `loadRank()`，
  导致切到 JM 后首页空白；
- `FlowSelfCheckKt`：CLI 冒烟直接调 API，绕过了 `AppState` 的状态机，所以"协议全绿但界面点下去没反应"
  这类问题测不出来。它走的是用户真实路径。

实测：漫蛙 **16/16**（含下载与离线打开）、JM **11/11**（跳过下载）。

### 界面测试

`desktop/app/src/test` 用 Compose 的 `runComposeUiTest` 跑纯数据驱动的界面，**完全不联网**：

- 浏览网格：空态提示、标题渲染与点击、分页按钮出现/消失、多行筛选条（模式+次级）各自回调；
- 设置页：书架数量与清理按钮、按钮回调；
- 书架页：空态文案、条目渲染与续读回调；
- 阅读器目录：章节总数与条目、当前章节标记、点击回调、空态、关闭按钮。

目录的测试对象是 `ChapterPickerContent` 而不是 `ChapterPickerDialog`——Compose Desktop 的 `Dialog`
是独立窗口，测试拿不到里面的节点，所以内容被拆成了一个普通 composable。

测试里的 `Manga` 不带封面地址，所以 `rememberRemoteImage` 不会发起请求；`AppState` 用临时目录的
SQLite，不碰 `%APPDATA%` 的真实数据。无头环境可用（`java.awt.headless=true`）。

### 设置

顶栏「设置」页三块：

- **线路**：显示当前线路与选择方式；可把某条线路**固定**（写入 `app_state.pinned_line`），
  固定后启动直接用它、不再探测；固定线路不通时**不会偷偷换线**，而是提示去设置里改，
  避免"看起来在用 A 其实走了 B"。也可以一键改回「自动选最快」并立即重新探测。
- **存储**：书架本数、历史条数、已下载章数与占用；可清空历史（保留书架）或清空全部下载。
- **线路配置**：显示配置版本；若用的是内置快照会标注"可能过期"，旁边有「刷新线路配置」。
- **图源**：「重新探测图源」清掉会话内的图源缓存，下次打开章节重新选；旁边显示当前选中的图源。
- **关于**：版本与数据目录位置。

另外两处桌面端细节：

- **窗口几何**：关闭时保存位置/尺寸/最大化状态，下次启动精确恢复（实测 `(150,120) 1100x720` 关闭后重启回到原位）；
- **下载重试**：失败的任务在下载页有「重试」按钮，重新取页入队，不用回详情页重下。

### 下载与离线

- 目录 `<root>/<mangaId>/<chapterId>/000.webp + meta.json`，零填充序号命名（原始 URL 又长又易撞名）；
- **按页续传**：已存在的页直接跳过；
- 下载时解密落盘，离线阅读不再解密；
- 阅读器**离线优先**：`openChapter` 先查本地页，命中就用 `file://`，不联网。

## 合并进主工程时改了什么

**版本目录改名 `compose` → `androidxCompose`**（`settings.gradle.kts`、`buildSrc/settings.gradle.kts`、
`buildSrc/.../ProjectExtensions.kt`、`app`、`domain`、`presentation-core`、`source-api`）。

原因：Compose Multiplatform 的 Gradle 插件也注册名为 `compose` 的扩展，与仓库原有版本目录冲突，
报 `Cannot add extension with name 'compose'`。二者只能有一个叫这个名字。

影响：与上游 komikku 合并时这几个文件会冲突，但只是标识符改名，按 `androidxCompose` 重新套用即可。
`ProjectExtensions.kt` 里保留了 `val Project.compose` 这个**属性名**（委托到 `LibrariesForAndroidxCompose`），
所以 buildSrc 的约定脚本（`configureCompose` 等）不用改。

新增模块：`:desktop:core`（KMP）、`:desktop:app`（Compose Desktop）、`:desktop:cli`。

## KMP 化进度（老模块）

| 模块 | 状态 | 说明 |
|---|---|---|
| `:core:common` | ✅ jvm + android | 57 个文件切成 commonMain 30 / androidMain 27 |
| `:i18n` / `:i18n-kmk` / `:i18n-sy` | ✅ jvm + android | moko-resources 支持 JVM，已生成 `MR`/`KMR`/`SYMR` 的 jvm 类 |
| `:source-api` | ⛔ 试过并回退 | 见下 |
| `:domain` | ⬜ 未开始 | `SourceRepository` 用 `androidx.paging.PagingSource` 是结构性阻塞 |
| `:data` | ⬜ 未开始 | SQLDelight 的 Android 驱动需要换 JDBC 驱动 |

`core:common` 是编译器驱动切的：先按 `import android` 把 20 个文件下沉 `androidMain`，
再把 JVM 编译报错的 7 个继续下沉（i18n 字符串资源、EGL、logcat 扩展、UniFile 扩展等），
直到 `compileKotlinJvm` 通过。

**`source-api` 为什么回退**：加 jvm 目标后逐个下沉文件可以"过"，但那会把 `Source`、`SManga`、
`HttpSource`、`CatalogueSource` 这些 **API 契约本身**推进 androidMain，只留 14/51 个文件在
commonMain——jvm 目标变成空壳。真正的卡点是三处结构性的：`Source`/`CatalogueSource` 的接口签名
暴露 `rx.Observable` 与 `awaitSingle`；`HttpSource` 依赖 `Application`/`AndroidCookieJar`/`NetworkHelper`；
日志走 `logcat`。要 KMP 化必须改 API 契约，而第三方扩展是编译期依赖这套 ABI 的
（AGENTS.md 要求不破坏扩展 ABI），所以这是需要单独决策的破坏性变更。

## 验证结果（2026-11-05）

| 项目 | 结果 |
|---|---|
| `:desktop:core:compileKotlinJvm` | ✅ |
| `:desktop:core:compileDebugKotlinAndroid` | ✅（暴露 `Files.readString` 是 API 33+，已改 `readAllBytes().decodeToString()`） |
| `:desktop:cli:offlineCheck` | ✅ 46/46（加密、DTO、SQLite、下载存储） |
| `:desktop:cli:e2e` | ✅ 19/19（线路 → 排行 → 分页 → 详情 → 章节 → 图片 → 相邻章节 → 离线） |
| `:desktop:cli:failover` | ✅ 3/3：初始线路故意不可达，3.2s 内自动换线并拿到 49 条 |
| `:desktop:cli:jm` | ✅ 15/15：推荐 145 条 → 搜索 48 条 → 分类 80 条 → 连载 40 条 → 周更 20 条 → 详情 → 首图 |
| `:desktop:cli:picacg` | ✅ 2/2（无账号档）：线路可达 + 签名被服务端接受（返回业务错误 1004） |
| `LibrarySelfCheck`（无界面） | ✅ 37/37（进度/模式/线路/内容源/窗口/分类/老库升级/备份/统计） |
| `:desktop:app:test`（Compose UI） | ✅ 23/23：浏览网格、筛选条、分类标题、加载更多、设置页、PicACG 登录、书架、目录 |
| `:desktop:app:classes` | ✅ |
| `:desktop:app:createDistributable` | ✅ 135.6MB |
| 应用启动 | ✅ 窗口创建、日志零异常、`library.db` 自动创建 |
| **干净构建**：clean → 编译 → 自检 → 打包 | ✅ 46/46，产物 135.6MB |
| **打包版启动** | ✅ 窗口标题正常、stderr 为空、运行时含 `java.sql` + `java.transaction.xa` |
| **打包版自检** | ✅ 9/9（加密/图片/**线路配置**/SQLite）；在无 `config/` 的目录、干净的 `%APPDATA%` 下也通过 |
| `desktop/ci.ps1` 一键复现 | ✅ 三步全过，产物路径校验通过 |
| 改名后 Android 模块 | ✅ `:presentation-core` / `:source-api` / `:domain` / `:data` / `:core:archive` 均编译通过 |

## 环境注意

- 本机 `gradlew` 会尝试重新下载分发包并超时，请直接调用已解压的 Gradle：
  `C:\Users\13545\.gradle\wrapper\dists\gradle-9.3.1-bin\4x6qtr7zfonkkmutt1zxgyswz\gradle-9.3.1\bin\gradle.bat`
- `:app` 在配置阶段会跑 `git rev-list`，本机沙箱禁止子进程管道，因此 `:app` 无法配置；
  只构建库/桌面模块时用按需配置（Gradle 默认开启）即可绕开；CI 上没有这个问题。
- `:desktop:core` 的 jar 任务叫 `jvmJar`（KMP），改完代码后如果要跑 `java -cp`，
  记得先 `:desktop:core:jvmJar`，否则会用到过期的 jar。
- 打包后的应用读不到工作目录的 `config/doh.json`，**配置已打进 jar 兜底**
  （`core/src/jvmMain/resources/zycomic-doh.json`）。加载顺序：
  `%APPDATA%\ZYComic\doh.json` → `./config/doh.json` → jar 内置 → 远程。
  内置快照可能过期，设置页有「刷新线路配置」把它更新到 `%APPDATA%`。
- 打包版可以自检：`ZYComicDesktop.exe --selftest` 会用**打包后的精简运行时**跑一遍加密/图片/SQLite，
  结果写入 `%APPDATA%\ZYComic\selftest.txt` 并以退出码表示成败（GUI 进程没有控制台，所以落文件）。
  CI 在打包后跑这一步，用于兜住"模块被裁掉"这类只在打包版复现的问题。
- **打包版必须显式声明 `modules("java.sql")`**：jpackage 用 jdeps 静态分析决定裁剪哪些 JDK 模块，
  而 sqlite-jdbc 通过 `DriverManager` 动态加载驱动，静态分析看不到 `java.sql`。
  少了它，开发态（完整 JDK）一切正常，打包版启动即 `NoClassDefFoundError: java/sql/DriverManager`。
  这类问题只有"打包后真的启动一次"才会暴露。

## 已知缺口

- 无 DNS 规则/SNI 策略 → 部分线路不可用；
- 无图源域名改写、磁盘图片缓存、限流、失败恢复；
- 无登录/Cookie → 账号态接口不可用（本地书架不依赖账号）；
- 内容源：Manwa 完整；JM 完整；PicACG 已接入（登录后可用浏览/搜索/详情/阅读/下载），**未用真实账号验证过内容链路**；
- 阅读器无双页跨页匹配、无按页跳转输入框、无超长图分块解码；


## 下一步

1. 阅读器双页模式与按页跳转；
2. CI 首次实跑；
3. 老模块 KMP 化（`source-api` 需先决定是否打破扩展 ABI）。
### APK 扩展的运行时支撑

加载真实扩展需要的不只是字节码转换，还要把扩展会依赖的全局对象准备好：

| 依赖 | 处理方式 |
|---|---|
| `Injekt.get<NetworkHelper>()`（`HttpSource.network` 会调） | `ApkRuntime` 注册 JVM 版 `NetworkHelper`（OkHttp 客户端） |
| `Injekt.get<Application>()`（`ConfigurableSource` 会调） | 注册 `Application` 垫片实例 |
| `PreferenceStore`（`NetworkPreferences`/`DelegateSourcePreferences`） | 内存实现，扩展的开关不落盘 |
| StackMapTable 缺失 | dex2jar 产物用 ASM 重算帧（`FrameFixer`）；注意 `ClassWriter(reader, flags)` 无效，必须用无 reader 的构造函数 |

自检（真实 DEX + 真实网络栈）：

```
[fake-extension.apk] 源类: [fake.FakeSource]
  PASS 实例化: 假扩展 / zh / http://127.0.0.1:3802
  PASS 浏览: 2 条 [假漫画一, 假漫画二]
```

假扩展会真的发 HTTP 请求到本地服务、用 Jsoup 解析 HTML、读写 SharedPreferences——
也就是真实扩展的完整代码路径。
### 扩展诊断：静态引用扫描

`ApkReferenceScanner` 会扫 APK 的 DEX，把所有 `Landroid/...;` / `Landroidx/...;` 类型描述符抓出来，
再用当前 classpath 判断哪些还缺。加载失败时**先看这个**，比一路 `NoClassDefFoundError` 排查快得多：

```
[fake-extension.apk] Android 引用 11 个，缺失 0 个
    缺: android.app.Activity        ← 如果出现，说明该补垫片了
```

已垫的 Android API：`Uri`、`Context`、`SharedPreferences`（内存）、`Application`、`Log`、`Build`、
`android.util.Base64`、`android.text.Html`、`androidx.preference`（`PreferenceScreen`/`EditTextPreference`/
`ListPreference`/`SwitchPreferenceCompat`/`PreferenceCategory`）、`androidx.core.net.toUri`。

`ConfigurableSource` 也已纳入 ABI（之前因为缺 `PreferenceScreen` 被排除）。
### 真实扩展验证（MangaFire / Mangakakalot）

从 keiyoushi 扩展仓库下载真实扩展（仓库同时提供 `.apk` 与 `.jar`，`.jar` 里就是 JVM 字节码，
可以跳过 DEX 转换直接装载）：

```
[MangaFire apk] Android 引用 40 个，缺失 28 个 → 补完垫片后：
  PASS 实例化: MangaFire / en / https://mangafire.to
  PASS 实例化: MangaFire / es / https://mangafire.to
  FAIL 浏览: HttpException: HTTP error 403
```

- **加载、实例化、静态初始化、发请求**全部跑通；
- 403 是站点侧的 Cloudflare 防护——桌面端 `CloudflareInterceptor` 是空实现（没有 WebView），
  这是已知限制，不是加载器的问题。

排查过程中补齐的垫片/运行时（都由真实扩展的报错驱动）：

| 报错 | 补齐 |
|---|---|
| `UncaughtExceptionInterceptor must be present` | 客户端链加入该拦截器 |
| `UserAgentInterceptor must be present` | 同上 |
| `CloudflareInterceptor must be present` | 新增空实现垫片 |
| `NoClassDefFoundError: okhttp3/zstd/Zstd` | 依赖整组 okhttp |
| `NoClassDefFoundError: android/os/SystemClock` | 新增垫片 |
| `IllegalAccessException: package access` | 反射前 `isAccessible = true`（R8 混淆成包私有） |
| `NoSuchMethodError: getStringSet` | 补 `SharedPreferences.getStringSet` |
| `InjektionException: type Json` | 注册 `kotlinx.serialization.json.Json` |
### 真实扩展端到端验证（成功）

从 keiyoushi 官方仓库下载的 **Dragon Ball Multiverse** 扩展（安全向，非成人内容）完整跑通：

```
PASS 实例化: Dragon Ball Multiverse / co / https://www.dragonball-multiverse.com
PASS 浏览: 24 条 [DB Multiverse, DBMultiverse Colors]
PASS 章节: 83 话，首话《Capituli 83: Universe 1 - How it all began》
PASS 图片: 4 页，首图 https://www.dragonball-multiverse.com/co_FR/page-1912.html
```

一个真实的、R8 混淆过的 Mihon 扩展：**加载 → 实例化 → 浏览 → 章节列表 → 图片 URL** 全部成功。

> 注意：这个仓库同时发布 `.apk` 和 `.jar`。上述验证走的是 **jar**（里面就是 JVM class，免 DEX 转换）。
> 同一个扩展的 **apk** 目前发现不到源类（R8 全量混淆后类名变成默认包，dex2jar 转出的 36 个类里没有
> `Source` 子类），这是尚未解决的缺口。
### APK 路径的关键修复：SourceFactory

真实 APK 的源类经过 R8 混淆后**构造器带参数**（`a0(byte)`），按"找无参构造的 Source 子类"是找不到的。
正确入口是扩展里的 `SourceFactory`：

```
[dbm.apk] 源实例: 37 个（factory=37）
  PASS 实例化: Dragon Ball Multiverse / en / https://www.dragonball-multiverse.com
  FAIL 浏览: VerifyError: Bad type on operand stack
```

也就是说：DEX 转换 → 工厂创建 37 个源 → 首个源实例化到位，卡在 dex2jar 对某个类**翻译出的字节码不合法**。

`VerifyError` 是 dex2jar 的已知精度问题（寄存器复用/类型推断），不是我们的 ABI 或垫片问题——同一个扩展的
`.jar` 版本走同一套代码完全正常。
### 漫蛙分类：标签多选

- 标签表来自 Android 端 `AllTags.LIST` 的 **610 个**标签（`desktop/core/.../net/ManwaTags.kt`），不再只有 10 个；
- 分类栏常驻 **28 个快捷标签**，点击即切换选中（多选，可叠加）；
- 「更多标签…」打开全量面板：搜索框过滤 + 网格多选 + 已选可单个移除；
- 接口的 `tag` 参数本身支持逗号分隔（`热血,校园`），所以多选是**服务端筛选**，不是本地过滤；
- 顶栏显示已选数量与标签名。

命令行联调（新增 `classes` 命令）：

```bash
cli classes --tag 热血,校园 --gender 2 --config config/doh.json -v
```
#### 标签全集的来源（694 个）

站点接口 `api/classes/tags` 只给 612 个，**不是全部**：从漫画详情页采样 40 本，就发现了 80 个接口列表里没有的标签。所以
`ManwaTags.ALL` 是三份数据的并集：

| 来源 | 数量 | 获取方式 |
|---|---|---|
| 站点接口 | 612 | `cli tags --out tags-raw.json` |
| Android 端内置 `AllTags.LIST` | 610 | 源码自带 |
| 详情页采样补充 | 80（去重后新增） | `cli harvest --detail 300 --out harvested.txt` |

合并去重后 **694 个**，接口顺序优先，新增标签追加在后面。`cli harvest` 可以重复跑，采样越多越接近全集。

#### 详情页点标签跳转

漫画详情页的标签现在是可点的 chip，点击后：切回漫蛙源 → 分类模式 → 把该标签设为唯一选中 → 回到浏览页并按该标签加载。
### JM 正文图：条带逆序还原（本轮修复）

**症状**：JM 阅读器里的图片是花的（上下错位）。

**原因**：JM 的章节图在服务端被切成 N 条横向条带并**逆序**拼接，客户端必须还原；桌面端的图片管道只做了 Manwa 的
AES 解密，完全没处理 JM，所以显示的是打乱后的图。CLI 的旧冒烟测试只校验魔数，也漏过了这个问题。

**修复**（`desktop/core`）：

| 环节 | 实现 |
|---|---|
| 图床请求头 | UA / Origin / Referer / X-Requested-With（对齐 Android） |
| `_jm_scramble` | 它是**阈值**不是条带数；请求前从 URL 去掉 |
| gzip | 按魔数判断并解压 |
| 条带数 | `<220980` 不打乱；`<268850` 固定 10；否则按 `MD5(章节ID+文件名)` 末位 % base(8/10) × 2 + 2 |
| 还原 | 第 0 条带含 `height % count` 余数且在底部，按"从下往上取、从上往下放"重排 |
| webp | JM 返回 webp，`ImageIO` 默认解不了 → 加 `imageio-webp` 插件 |

代码：[JmImageLoader.kt](desktop/core/src/jvmCommonMain/kotlin/com/zycomic/app/image/JmImageLoader.kt)（公共层，反射调用）
+ [JvmStripRestorer.kt](desktop/core/src/jvmMain/kotlin/com/zycomic/app/image/JvmStripRestorer.kt)（AWT 实现）。
阅读器、离线下载、CLI 三处都已接入。

**验证**（真实章节 1487787）：

```
条带数=6 · 1280x876 · image/jpeg · 53121 字节
JM 冒烟: 16 通过 / 0 失败
```

`cli strips <原始图片>` 可以枚举条带数并给接缝打分，用来自证还原正确性：

```
图像 1280x876，内部行间差异均值=2.30
  条带数=6 接缝均值=6.78      ← 正确
  条带数=2 接缝均值=28.18
  条带数=12 接缝均值=39.21
```
### 启动方式（不用再翻构建目录）

打包产物在 `desktop/app/build/compose/binaries/main/app/ZYComicDesktop/` 下，路径很深。跑一次：

```powershell
pwsh -File desktop\install.ps1
```

它会做三件事：

| 产出 | 位置 |
|---|---|
| 桌面快捷方式 | `桌面\ZYComic.lnk` |
| 开始菜单快捷方式 | `开始菜单\程序\ZYComic.lnk` |
| 浅路径启动器 | `D:\ZYComic\ZYComic.exe`（带图标，双击即启动） |

启动器是脚本用 .NET 自带 `csc` 现编的一个几 KB 的 `winexe`，内部指向打包产物；主程序被删掉时会弹提示而不是静默失败。

参数：

```powershell
# 换个位置放启动器
pwsh -File desktop\install.ps1 -LauncherDir 'D:\Tools\ZYComic'
# 只要快捷方式，不要启动器
pwsh -File desktop\install.ps1 -NoLauncher
```

**重新打包后**：快捷方式和启动器指向的路径不变，一般不用重跑；如果换过 `LauncherDir` 或产物路径变了，重跑一次即可。
### 启动默认视图

每次启动固定进入 **漫蛙 · 一般向 · 分类** 页：

- 不再恢复上次的 `content_source`（以前切到 JM 后重开还是 JM）；
- 默认 `manwaMode = CLASSES`、`manwaGender = 2`（一般向），标签默认不选；
- 常量集中在 `AppState` 的 companion object：`START_SOURCE` / `START_MANWA_MODE` / `START_MANWA_GENDER`，想改默认视图只改这三行。

回归测试：`StartupDefaultsTest`（即使库里存着 `content_source=jm`，启动仍是漫蛙一般向分类）。
### 浏览显示设置与自适应布局

设置 → **浏览显示**：

| 选项 | 说明 | 持久化 key |
|---|---|---|
| 每排显示 | 自适应（默认）/ 2～8 固定列 | `grid_columns` |
| 书名位置 | 封面下方 / 压在封面上 / 不显示 | `grid_title_place` |
| 书名完整显示 | 关：最多两行 + 省略号；开：不截断 | `grid_title_full` |

自适应布局：

- 浏览网格 `GridCells.Adaptive(150.dp)` 随窗口宽度自动增减列数；选了固定列数则用 `Fixed(n)`；
- 书架网格也跟随同一列数设置（列表模式仍是单列）；
- 顶栏用 `BoxWithConstraints`：宽度 < 960dp 时**隐藏线路信息并把搜索框挪到第二行**，源/导航按钮改用 `FlowRow` 自动换行；
- 分类筛选条（含 28 个快捷标签）也是 `FlowRow`，窄窗口自动折行。
### 点作者名搜作品

详情页的作者不再是纯文本，而是可点击的标签（`作者：某某`）：

- 作者字段会按 `/`、`、`、`，`、`,`、`&`、`；` 拆分，多个作者各是一个标签；
- 点一下 → 调 `AppState.searchAuthor(name)` → 复用普通搜索（按当前源查）→ 进搜索页；
- 返回键回到详情页，不会丢失上下文。

拆分逻辑 `parseAuthors()` 有单元测试覆盖（单作者、多分隔符、空白与重复、空值）。
### PicACG：记住密码 / 自动登录

设置 → PicACG 账号 里新增两个开关：

| 开关 | 行为 |
|---|---|
| **记住密码** | 登录成功后把密码用 AES-GCM 加密存进 `app_state.picacg_password`；关闭时**立即删除密文**并强制关闭自动登录 |
| **自动登录** | 启动时若没有 token 就自动用保存的账号密码登录；依赖「记住密码」，未保存密码时无法开启 |

- 密钥在 `%APPDATA%\ZYComic\secret.key`，首次使用时随机生成（32 字节）
- PicACG 源启动时会先验证 token 是否还有效，失效且开了自动登录就**重新登录一次**
- 这是**本机存储加密**，不是密码保险箱：能防止直接翻数据库看到明文，但拿到同一台机器同一用户目录的人仍可解密。界面上有对应说明
