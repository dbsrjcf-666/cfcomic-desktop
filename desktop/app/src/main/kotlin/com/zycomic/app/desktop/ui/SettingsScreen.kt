package com.zycomic.app.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.ContentSource

/**
 * 设置页。
 *
 * 三块：线路（自动/固定）、存储（书架/历史/下载 + 清理）、关于。
 * 线路列表来自远程配置，固定后写入 `app_state.pinned_line`，下次启动直接用。
 */
@Composable
fun SettingsScreen(
    state: AppState,
    onPinLine: (String) -> Unit,
    onAutoSelect: () -> Unit,
    onClearHistory: () -> Unit,
    onClearDownloads: () -> Unit,
    onRefreshConfig: () -> Unit,
    onLoginPicacg: (String, String) -> Unit = { _, _ -> },
    onResetImageHost: () -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    onToggleTheme: () -> Unit = {},
    onPickLocalRoot: () -> Unit = {},
    onRescanLocal: () -> Unit = {},
    onReloadPlugins: () -> Unit = {},
    onUninstallPlugin: (String) -> Unit = {},
    onUsePlugin: (String) -> Unit = {},
    onLogoutPicacg: () -> Unit = {},
    onOpenExtensions: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { state.refreshStats() }

    var tab by remember { mutableStateOf(SettingsTab.ROUTES) }
    var manwaExpanded by remember { mutableStateOf(false) }
    var jmExpanded by remember { mutableStateOf(false) }
    var picacgExpanded by remember { mutableStateOf(false) }
    var manwaImgExpanded by remember { mutableStateOf(false) }
    var jmImgExpanded by remember { mutableStateOf(false) }
    var picacgImgExpanded by remember { mutableStateOf(false) }

    Row(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.width(150.dp).fillMaxHeight().padding(top = 16.dp, start = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            SettingsTab.entries.forEach { item ->
                TextButton(onClick = { tab = item }, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = item.label,
                        color = if (tab == item) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        VerticalDivider()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    ScrollableLazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("settings-list"),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (tab == SettingsTab.ROUTES) {
        item { SectionTitle("网络代理") }
        item {
            var proxy by remember { mutableStateOf(state.proxyUrl) }
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = proxy,
                    onValueChange = { proxy = it },
                    singleLine = true,
                    label = { Text("代理地址（留空=直连）") },
                    placeholder = { Text("127.0.0.1:7890 或 socks5://127.0.0.1:1080") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { scope.launch { state.applyProxy(proxy) } }) { Text("应用") }
                    OutlinedButton(
                        onClick = {
                            proxy = ""
                            scope.launch { state.applyProxy("") }
                        },
                    ) { Text("关闭代理") }
                }
            }
        }
        item { Hint("支持 http:// 与 socks5://；改完会重连线路。部分源在特定网络下需要代理才能访问。") }

        item { SectionTitle("线路 · 漫蛙") }

        item {
            InfoRow(
                label = "当前线路",
                value = state.line?.removePrefix("https://")?.removePrefix("http://") ?: "未连接",
            )
        }
        item {
            InfoRow(
                label = "线路数",
                value = "API ${state.manwaApiCount} 条 + 备用 ${state.manwaBackupCount} 个",
            )
        }
        item {
            InfoRow(
                label = "选择方式",
                value = if (state.pinnedLine != null) "固定（不自动切换）" else "自动选最快",
            )
        }

        item {
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(onClick = onAutoSelect) { Text("自动选最快") }
                OutlinedButton(onClick = { scope.launch { state.reprobeRoutes() } }) { Text("重新测速线路与图源") }
                if (state.pinnedLine != null) {
                    OutlinedButton(onClick = onAutoSelect) { Text("取消固定") }
                }
            }
        }

        item {
            OutlinedButton(onClick = { manwaExpanded = !manwaExpanded }) {
                Text(if (manwaExpanded) "收起线路列表" else "展开线路列表（${state.availableLines.size} 条）")
            }
        }
        if (manwaExpanded) {
            if (state.availableLines.isEmpty()) {
                item { Hint("线路列表为空：配置还没加载成功，或还没联网。") }
            } else {
                items(state.availableLines, key = { it }) { target ->
                    LineRow(
                        target = target,
                        selected = state.line == target || state.pinnedLine == target,
                        onClick = { onPinLine(target) },
                    )
                }
            }
        }


        // ---- 漫蛙图源：与线路分开，图片走这条域名 ---
        item { SectionTitle("图源 · 漫蛙") }
        item { InfoRow("当前图源", state.planManwaImage.ifBlank { "未测速" }) }
        item { InfoRow("图源数", "${state.manwaImageCandidates.size} 个") }
        item {
            OutlinedButton(onClick = { manwaImgExpanded = !manwaImgExpanded }) {
                Text(if (manwaImgExpanded) "收起图源列表" else "展开图源列表（${state.manwaImageCandidates.size} 个）")
            }
        }
        if (manwaImgExpanded) {
            items(state.manwaImageCandidates, key = { "img-manwa-$it" }) { host ->
                LineRow(
                    target = host,
                    selected = state.planManwaImage == host,
                    onClick = { state.selectManwaImage(host) },
                )
            }
        }
        item { InfoRow("配置版本", "v${state.configVersion}" + if (state.configIsBundled) "（内置快照，可能过期）" else "") }

        // ---- JM 线路：来自配置的 lines2，与漫蛙分开维护 ----
        item { Spacer(Modifier.height(12.dp)) }
        item { SectionTitle("线路 · JM") }
        item {
            InfoRow(
                label = "线路数",
                value = "API ${state.jmApiCount} 条 + 备用 ${state.jmBackupCount} 个 + 内置 ${com.zycomic.app.desktop.JM_OFFLINE_LINES.size} 条",
            )
        }
        item {
            InfoRow(
                label = "当前线路",
                value = state.currentJmLine.removePrefix("https://").removePrefix("http://").ifBlank { "未选择" },
            )
        }
        item {
            OutlinedButton(onClick = { jmExpanded = !jmExpanded }) {
                Text(if (jmExpanded) "收起 JM 线路" else "展开 JM 线路（${state.availableLines2.size} 条）")
            }
        }
        if (jmExpanded) {
            items(state.availableLines2, key = { "jm-$it" }) { target ->
                LineRow(
                    target = target,
                    selected = state.currentJmLine == target,
                    onClick = { scope.launch { state.selectJmLine(target) } },
                )
            }
        }
        item { Hint("点线路即固定使用该条（会写入测速缓存）；「重新测速线路与图源」可恢复自动选择。") }

        // ---- JM 图源 ----
        item { SectionTitle("图源 · JM") }
        item { InfoRow("当前图源", state.planJmImage.ifBlank { "未测速" }) }
        item { InfoRow("图源数", "${state.jmImageCandidates.size} 个") }
        item {
            OutlinedButton(onClick = { jmImgExpanded = !jmImgExpanded }) {
                Text(if (jmImgExpanded) "收起 JM 图源" else "展开 JM 图源（${state.jmImageCandidates.size} 个）")
            }
        }
        if (jmImgExpanded) {
            items(state.jmImageCandidates, key = { "img-jm-$it" }) { host ->
                LineRow(
                    target = host,
                    selected = state.planJmImage == host,
                    onClick = { state.selectJmImage(host) },
                )
            }
        }

        // ---- PicACG 线路：内置固定池 ----
        item { Spacer(Modifier.height(12.dp)) }
        item { SectionTitle("线路 · PicACG") }
        item { InfoRow("线路数", "${com.zycomic.app.net.PicacgHosts.API.size} 条（内置固定池）") }
        item {
            InfoRow(
                label = "当前线路",
                value = state.currentPicacgLine.removePrefix("https://").removePrefix("http://").ifBlank { "未选择" },
            )
        }
        item {
            OutlinedButton(onClick = { picacgExpanded = !picacgExpanded }) {
                Text(if (picacgExpanded) "收起哔咔线路" else "展开哔咔线路（${com.zycomic.app.net.PicacgHosts.API.size} 条）")
            }
        }
        if (picacgExpanded) {
            items(com.zycomic.app.net.PicacgHosts.API, key = { "pica-$it" }) { target ->
                LineRow(
                    target = target,
                    selected = state.currentPicacgLine == target,
                    onClick = { scope.launch { state.selectPicacgLine(target) } },
                )
            }
        }
        item { Hint("点线路即固定使用该条；哔咔线路是内置池，不随配置更新。") }

        // ---- 哔咔图源 ----
        item { SectionTitle("图源 · 哔咔") }
        item { InfoRow("当前图源", state.planPicacgImage.ifBlank { "未测速" }) }
        item { InfoRow("图源数", "${state.picacgImageCandidates.size} 个") }
        item {
            OutlinedButton(onClick = { picacgImgExpanded = !picacgImgExpanded }) {
                Text(if (picacgImgExpanded) "收起哔咔图源" else "展开哔咔图源（${state.picacgImageCandidates.size} 个）")
            }
        }
        if (picacgImgExpanded) {
            items(state.picacgImageCandidates, key = { "img-pica-$it" }) { host ->
                LineRow(
                    target = host,
                    selected = state.planPicacgImage == host,
                    onClick = { state.selectPicacgImage(host) },
                )
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = onResetImageHost) { Text("重新探测图源") }
                if (state.imageHostInfo.isNotBlank()) {
                    Text(
                        text = state.imageHostInfo,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(onClick = onRefreshConfig) { Text("刷新线路配置") }
            }
        }
        item { Hint("打包版首次启动用的是内置配置；线路失效时点这里从网上拉最新的。") }

        item { Spacer(Modifier.height(12.dp)) }
        }
        if (tab == SettingsTab.ACCOUNT) {
        item { SectionTitle("PicACG 账号") }
        item {
            if (state.picacgLoggedIn) {
                InfoRow("已登录", state.picacgEmail.ifBlank { "—" })
            } else {
                Hint("PicACG 的所有接口都需要账号，未登录时该源不可用。")
            }
        }
        item {
            var email by remember { mutableStateOf(state.picacgEmail) }
            var password by remember { mutableStateOf("") }
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("邮箱") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                // 记住密码 / 自动登录
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Switch(
                        checked = state.rememberPicacgPassword,
                        onCheckedChange = { state.switchRememberPicacgPassword(it) },
                    )
                    Text("记住密码", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(16.dp))
                    Switch(
                        checked = state.autoLoginPicacg,
                        onCheckedChange = { state.switchAutoLoginPicacg(it) },
                        enabled = state.rememberPicacgPassword,
                    )
                    Text(
                        "自动登录",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.rememberPicacgPassword) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Text(
                    text = "密码用 AES-GCM 加密后保存在本机数据目录，不会上传；" +
                        "关闭「记住密码」会立即删除已保存的密文。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { onLoginPicacg(email, password) },
                        enabled = email.isNotBlank() && password.isNotBlank(),
                    ) { Text(if (state.picacgLoggedIn) "重新登录" else "登录") }
                    if (state.picacgLoggedIn) {
                        OutlinedButton(onClick = { scope.launch { state.testPicacgConnection() } }) {
                            Text("测试连接")
                        }
                        OutlinedButton(onClick = onLogoutPicacg) { Text("退出登录") }
                    }
                }
                if (state.picacgTestResult.isNotBlank()) {
                    // 结果就地显示：之前只写到全局 notice，而 notice 渲染在页面最底部，
                    // 用户点完按钮看不到任何反馈。
                    Text(
                        text = state.picacgTestResult,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
        }
        if (tab == SettingsTab.STORAGE) {
        item { SectionTitle("存储") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("自动检查更新", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "关闭", 1 to "1 小时", 3 to "3 小时", 6 to "6 小时", 12 to "12 小时", 24 to "24 小时").forEach { (hours, label) ->
                        FilterChip(
                            selected = state.autoUpdateHours == hours,
                            onClick = { state.switchAutoUpdate(hours) },
                            label = { Text(label) },
                        )
                    }
                }
                Text(
                    text = if (state.lastUpdateCheckAt > 0) {
                        "上次检查：" + java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm")
                            .format(java.time.LocalDateTime.ofInstant(
                                java.time.Instant.ofEpochMilli(state.lastUpdateCheckAt),
                                java.time.ZoneId.systemDefault(),
                            ))
                    } else {
                        "还没有检查过；有新章节时会弹托盘通知"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("图片缓存", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                var cacheBytes by remember { mutableStateOf(com.zycomic.app.desktop.ui.ImageDiskCache.sizeBytes()) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(formatSize(cacheBytes), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { cacheBytes = com.zycomic.app.desktop.ui.ImageDiskCache.sizeBytes() }) { Text("刷新") }
                    OutlinedButton(onClick = {
                        com.zycomic.app.desktop.ui.ImageDiskCache.clear()
                        com.zycomic.app.desktop.ui.RemoteImageCache.clear()
                        cacheBytes = 0
                        state.showNotice("图片缓存已清空")
                    }) { Text("清空缓存") }
                }
            }
        }

        item { InfoRow("书架", "${state.stats.shelf} 本") }
        item { InfoRow("阅读历史", "${state.stats.history} 条") }
        item {
            InfoRow(
                label = "已下载",
                value = "${state.stats.downloadChapters} 章 · ${formatSize(state.stats.downloadBytes)}",
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(onClick = onClearHistory) { Text("清空历史") }
                var confirmClearDownloads by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { confirmClearDownloads = true }) { Text("清空已下载") }
                if (confirmClearDownloads) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { confirmClearDownloads = false },
                        title = { Text("清空所有已下载章节？") },
                        text = { Text("会删除磁盘上的全部章节图片，且无法恢复。") },
                        confirmButton = {
                            TextButton(onClick = {
                                confirmClearDownloads = false
                                onClearDownloads()
                            }) { Text("确认清空") }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmClearDownloads = false }) { Text("取消") }
                        },
                    )
                }
            }
        }
        item { Hint("清空历史不会移除书架上的漫画；清空下载会删除磁盘上的图片。") }

        item { Spacer(Modifier.height(12.dp)) }
        item { SectionTitle("本地漫画") }
        item {
            InfoRow("目录", state.localRoot.ifBlank { "未选择" })
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(onClick = onPickLocalRoot) { Text("选择目录") }
                OutlinedButton(onClick = onRescanLocal, enabled = state.localRoot.isNotBlank()) { Text("重新扫描") }
                Text(
                    text = "${state.localItems.size} 本",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { Hint("支持 .cbz / .zip 压缩包和图片文件夹；扫描只针对所选目录的第一层。") }

        item { Spacer(Modifier.height(12.dp)) }
        }
        if (tab == SettingsTab.PLUGINS) {
        item { SectionTitle("插件源（JVM）") }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onOpenExtensions) { Text("扩展商店") }
                Text(
                    "从 keiyoushi 仓库在线安装/更新扩展（优先装 jar）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { InfoRow("插件目录", com.zycomic.app.plugin.PluginLoader.defaultDir().toString()) }
        item { InfoRow("扩展目录（APK）", com.zycomic.app.apk.ApkExtensionLoader.defaultDir().toString()) }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = onReloadPlugins) { Text("重新加载") }
                Text(
                    text = "已加载 ${state.plugins.size} 个",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (state.plugins.isEmpty()) {
            item { Hint("把插件 jar 放进上面的目录，点「重新加载」。示例插件：:desktop:sample-plugin 构建后复制进去。") }
        }
        state.plugins.forEach { loaded ->
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PluginIcon(
                        fileName = loaded.jar,
                        label = ExtensionNames.nameForFile(loaded.jar) ?: loaded.source.name,
                        iconUrl = state.extensionIconUrl(loaded.jar),
                    )
                    Text(
                        text = ExtensionNames.nameForFile(loaded.jar) ?: loaded.source.name,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    val lang = runCatching { loaded.source.language }.getOrDefault("")
                    if (lang.isNotBlank()) {
                        Text(
                            text = lang,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = if (state.activePluginId == loaded.source.id) "使用中" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    OutlinedButton(onClick = { onUsePlugin(loaded.source.id) }) { Text("使用") }
                    OutlinedButton(onClick = { onUninstallPlugin(loaded.jar) }) { Text("卸载") }
                }
            }
        }
        state.pluginErrors.forEach { failure ->
            item {
                Text(
                    text = "${failure.jar}: ${failure.reason}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
        }
        if (tab == SettingsTab.DISPLAY) {
        item { SectionTitle("浏览显示") }
        item { Hint("每排显示数量：自适应会随窗口宽度自动增减列数，拖动窗口大小即可看到变化。") }
        item {
            GridDisplaySettings(
                viewMode = state.viewMode,
                columns = state.gridColumns,
                titlePlace = state.titlePlace,
                titleFull = state.titleFull,
                onViewMode = { state.switchViewMode(it) },
                onColumns = { state.switchGridColumns(it) },
                onTitlePlace = { state.switchTitlePlace(it) },
                onTitleFull = { state.switchTitleFull(it) },
            )
        }

        }
        if (tab == SettingsTab.DISPLAY) {
            item { SectionTitle("窗口大小") }
            item {
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(onClick = { state.requestResetWindow() }) { Text("大窗口（90%）") }
                    OutlinedButton(onClick = { state.requestPhoneWindow() }) { Text("手机比例窗口") }
                    Text(
                        text = "手机比例按 9:19.5 计算；屏幕较矮时宽度会偏窄，可用大窗口。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (tab == SettingsTab.BACKUP) {
        item { SectionTitle("备份与外观") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("强调色", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.zycomic.app.desktop.AccentTheme.entries.forEach { accent ->
                        val label = when (accent) {
                            com.zycomic.app.desktop.AccentTheme.PINK -> "粉"
                            com.zycomic.app.desktop.AccentTheme.BLUE -> "蓝"
                            com.zycomic.app.desktop.AccentTheme.GREEN -> "绿"
                            com.zycomic.app.desktop.AccentTheme.PURPLE -> "紫"
                            com.zycomic.app.desktop.AccentTheme.ORANGE -> "橙"
                            com.zycomic.app.desktop.AccentTheme.TEAL -> "青"
                        }
                        FilterChip(
                            selected = state.accentTheme == accent && state.customAccent.isBlank(),
                            onClick = {
                                state.switchCustomAccent("")
                                state.switchAccent(accent)
                            },
                            label = { Text(label) },
                        )
                    }
                }

                // 自定义强调色（#RRGGBB）
                var customHex by remember { mutableStateOf(state.customAccent) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = customHex,
                        onValueChange = { customHex = it },
                        singleLine = true,
                        label = { Text("自定义主色") },
                        placeholder = { Text("#FF6B81") },
                        modifier = Modifier.width(200.dp),
                    )
                    Button(onClick = { state.switchCustomAccent(customHex) }) { Text("应用") }
                    if (state.customAccent.isNotBlank()) {
                        OutlinedButton(onClick = {
                            customHex = ""
                            state.switchCustomAccent("")
                        }) { Text("清除") }
                    }
                }

                if (state.frostedGlass) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { state.refreshFrostedBackdrop() }) { Text("重新截取磨砂背景") }
                        Text(
                            "移动窗口后背景不会自动更新，点这里重拍",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 背景强度（蒙版不透明度）
                if (state.backgroundImage.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("背景强度", style = MaterialTheme.typography.bodyMedium)
                        androidx.compose.material3.Slider(
                            value = state.backgroundDim.toFloat(),
                            onValueChange = { state.switchBackgroundDim(it.toInt()) },
                            valueRange = 0f..100f,
                            steps = 19,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${state.backgroundDim}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                // 自定义背景图
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = {
                        val chooser = javax.swing.JFileChooser().apply {
                            fileSelectionMode = javax.swing.JFileChooser.FILES_ONLY
                            fileFilter = javax.swing.filechooser.FileNameExtensionFilter(
                                "图片 (png/jpg/webp)", "png", "jpg", "jpeg", "webp", "bmp",
                            )
                        }
                        if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                            state.switchBackgroundImage(chooser.selectedFile.absolutePath)
                        }
                    }) { Text("选择背景图") }
                    if (state.backgroundImage.isNotBlank()) {
                        OutlinedButton(onClick = { state.switchBackgroundImage("") }) { Text("清除背景图") }
                        Text(
                            state.backgroundImage.substringAfterLast('\\'),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 磨砂背景
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Switch(checked = state.frostedGlass, onCheckedChange = { state.switchFrostedGlass(it) })
                    Column {
                        Text("磨砂背景", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (state.frostedGlass) {
                                if (state.osBlurActive) "已生效：截取窗口背后的屏幕并模糊" else "正在生成背景…"
                            } else {
                                "截取窗口背后的屏幕做模糊，界面半透明透出来"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = onExportBackup) { Text("导出备份") }
                OutlinedButton(onClick = onImportBackup) { Text("导入备份") }
                OutlinedButton(onClick = onToggleTheme) {
                    Text(if (state.themeMode == com.zycomic.app.desktop.ThemeMode.LIGHT) "切换到深色" else "切换到浅色")
                }
            }
        }
        item {
            Text(
                text = "书架 ${state.readStats.shelfCount} 本 · 历史 ${state.readStats.historyCount} 条 · " +
                    "已开始 ${state.readStats.chaptersStarted} 章 · 分类 ${state.readStats.categories} 个",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.notice.isNotBlank()) {
            item {
                Text(state.notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
        item { SectionTitle("关于") }
        item { InfoRow("应用", "CFComic（漫画 + 小说）") }
        item { InfoRow("版本", "1.0.0（预览版）") }
        item { InfoRow("数据目录", "%APPDATA%\\ZYComic") }
        item {
            Hint(
                "内容来自第三方站点，本程序只做客户端解析；书架与下载均为本地数据。" +
                    "阅读器支持条漫/分页两种模式，可在阅读页顶栏切换。",
            )
        }
        }
        if (tab == SettingsTab.DEV) {
            item { SectionTitle("开发者工具") }
            item { InfoRow("配置版本", "v${state.configVersion}" + if (state.configIsBundled) "（内置快照）" else "（远端）") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { scope.launch { state.checkConfigUpdate() } }) { Text("检查配置更新") }
                    Text(
                        text = state.configCheckResult.ifBlank { "查远端配置版本，有新版会自动写入本地" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { InfoRow("漫蛙线路池", "${state.availableLines.size} 条") }
            item { InfoRow("JM 线路池", "${state.availableLines2.size} 条") }
            item { InfoRow("哔咔线路池", "${com.zycomic.app.net.PicacgHosts.API.size} 条") }
            item { InfoRow("漫蛙当前", state.planManwa.removePrefix("https://").ifBlank { "未选择" }) }
            item { InfoRow("JM 当前", state.currentJmLine.removePrefix("https://").ifBlank { "未选择" }) }
            item { InfoRow("哔咔当前", state.currentPicacgLine.removePrefix("https://").ifBlank { "未选择" }) }
            item { SectionTitle("图源（图片域名，与线路分开测速）") }
            item { InfoRow("漫蛙图源", state.planManwaImage.ifBlank { "未测速" }) }
            item { InfoRow("JM 图源", state.planJmImage.ifBlank { "未测速" }) }
            item { InfoRow("哔咔图源", state.planPicacgImage.ifBlank { "未测速" }) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { scope.launch { state.reprobeRoutes() } }) { Text("重新测速线路与图源") }
                    OutlinedButton(onClick = {
                        val text = buildString {
                            appendLine("# ZYComic 可用域名（v${state.configVersion}）")
                            appendLine("# 漫蛙 (${state.availableLines.size})")
                            state.availableLines.forEach { appendLine(it) }
                            appendLine("# JM (${state.availableLines2.size})")
                            state.availableLines2.forEach { appendLine(it) }
                            appendLine("# 哔咔 (${com.zycomic.app.net.PicacgHosts.API.size})")
                            com.zycomic.app.net.PicacgHosts.API.forEach { appendLine(it) }
                        }
                        runCatching {
                            java.awt.Toolkit.getDefaultToolkit().systemClipboard
                                .setContents(java.awt.datatransfer.StringSelection(text), null)
                        }
                        state.showNotice("已复制全部可用域名到剪贴板")
                    }) { Text("复制全部可用域名") }
                }
            }
            item { SectionTitle("诊断") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = {
                        val path = state.exportDiagnostics()
                        state.showNotice("诊断日志已导出：$path")
                    }) { Text("导出诊断日志") }
                    Text(
                        text = "包含配置版本、线路/图源、测速历史、最近错误和 crash.log",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { SectionTitle("测速历史") }
            item { InfoRow("有记录的线路", "${state.probeHistoryCount} 条") }
            item {
                val top = state.availableLines
                    .mapNotNull { line -> state.probeHistoryOf(line)?.let { line to it } }
                    .sortedBy { it.second }
                    .take(3)
                if (top.isEmpty()) {
                    Text(
                        "还没有历史记录：下次启动测速后会自动积累，之后启动优先测历史快的线路。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        top.forEach { (line, ms) ->
                            InfoRow(line.removePrefix("https://").removePrefix("http://"), "${ms}ms")
                        }
                    }
                }
            }
            item {
                OutlinedButton(onClick = { state.clearProbeHistory() }) { Text("清空测速历史") }
            }
            item { Hint("配置检查只更新线路池；点「重新测速线路与图源」后当前连接才切到新池。") }
        }
    }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1.4f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}

@Composable
private fun LineRow(target: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = target.removePrefix("https://").removePrefix("http://"),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Text(
                    text = "已固定",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
}
}

private fun formatSize(bytes: Long): String = when {
    bytes > 1024L * 1024 * 1024 -> "%.1f GB".format(bytes / 1024.0 / 1024 / 1024)
    bytes > 1024L * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024)
    bytes > 1024L -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

/** 设置页左侧导航的分类。 */
enum class SettingsTab(val label: String) {
    ROUTES("线路"),
    ACCOUNT("账号"),
    STORAGE("存储"),
    PLUGINS("插件"),
    DISPLAY("显示"),
    BACKUP("备份"),
    DEV("开发"),
}
/** 设置页插件图标：有图用图，没图用名称首字（图片走磁盘缓存，不会每次重下）。 */
@Composable
private fun PluginIcon(fileName: String, label: String, iconUrl: String) {
    val image = rememberRemoteImage(
        iconUrl.takeIf { it.isNotBlank() },
        emptyList(),
    )
    Box(
        modifier = Modifier
            .width(32.dp)
            .height(32.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            androidx.compose.foundation.Image(
                bitmap = image,
                contentDescription = label,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = label.take(1).uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}