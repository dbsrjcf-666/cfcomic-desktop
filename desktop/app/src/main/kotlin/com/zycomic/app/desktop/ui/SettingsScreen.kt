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
import androidx.compose.foundation.layout.widthIn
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
import com.zycomic.app.desktop.NEXT_PREFETCH_PAGES_MAX
import com.zycomic.app.desktop.NEXT_PREFETCH_PAGES_MIN
import com.zycomic.app.desktop.ProbeCachePolicy
import com.zycomic.app.desktop.READER_PREFETCH_CONCURRENCY_MAX
import com.zycomic.app.desktop.READER_PREFETCH_CONCURRENCY_MIN
import kotlin.math.roundToInt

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
        // 宽屏限宽：设置项都是「标签 + 值 + 按钮」，拉满 1900px 会很难读
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(max = 1040.dp)
            .testTag("settings-list"),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (tab == SettingsTab.ROUTES) {
        item { SectionTitle("配置概览") }
        item { InfoRow("配置版本", state.configStatusText) }
        item {
            InfoRow(
                "线路 / 图源",
                "漫蛙 ${state.link.availableLines.size} 条 / ${state.link.manwaImageCandidates.size} 个 · " +
                    "JM ${state.link.availableLines2.size} 条 / ${state.link.jmImageCandidates.size} 个 · " +
                    "哔咔 ${state.link.picacgLines.size} 条 / ${state.link.picacgImageCandidates.size} 个",
            )
        }
        if (state.configCheckResult.isNotBlank()) {
            item { Hint(state.configCheckResult) }
        }
        if (state.configUnknownFields.isNotEmpty()) {
            item {
                Hint(
                    "配置里有本版本还不认识的字段：${state.configUnknownFields.joinToString("、")}。" +
                        "可能是新平台的线路/图源（如 lines4/sources4），当前版本不会使用；" +
                        "可以先「复制全部可用域名」手动查看。",
                )
            }
        }

        item { SectionTitle("平台") }
        item {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlatformToggleRow("漫蛙", state.isSourceEnabled(ContentSource.MANWA)) {
                    scope.launch { state.setSourceEnabled(ContentSource.MANWA, it) }
                }
                PlatformToggleRow("JM", state.isSourceEnabled(ContentSource.JM)) {
                    scope.launch { state.setSourceEnabled(ContentSource.JM, it) }
                }
                PlatformToggleRow("哔咔", state.isSourceEnabled(ContentSource.PICACG)) {
                    scope.launch { state.setSourceEnabled(ContentSource.PICACG, it) }
                }
                Text(
                    text = "关闭的平台会从浏览/搜索中隐藏，并跳过启动测速；至少保留一个。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "测速缓存：" + ProbeCachePolicy.describe(state.link.lastFullProbeAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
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
                value = "${state.link.availableLines.size} 条（配置 lines）",
            )
        }
        item {
            InfoRow(
                label = "图源数",
                value = "${state.link.manwaImageCandidates.size} 个（配置 sources）",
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
                // 「自动选最快」与下面的「重新测速线路与图源」做的是同一件事，只保留后者
                if (state.pinnedLine != null) {
                    OutlinedButton(onClick = onAutoSelect) { Text("取消固定") }
                }
            }
        }

        item {
            OutlinedButton(onClick = { manwaExpanded = !manwaExpanded }) {
                Text(if (manwaExpanded) "收起线路列表" else "展开线路列表（${state.link.availableLines.size} 条）")
            }
        }
        if (manwaExpanded) {
            if (state.link.availableLines.isEmpty()) {
                item { Hint("线路列表为空：配置还没加载成功，或还没联网。") }
            } else {
                items(state.link.availableLines, key = { it }) { target ->
                    LineRow(
                        target = target,
                        selected = state.line == target || state.pinnedLine == target,
                        onClick = { onPinLine(target) },
                        millis = state.probeHistoryOf(target),
                    )
                }
            }
        }



        // ---- JM 线路：来自配置的 lines2，与漫蛙分开维护 ----
        item { Spacer(Modifier.height(12.dp)) }
        item { SectionTitle("线路 · JM") }
        item {
            InfoRow(
                label = "线路数",
                value = "${state.link.availableLines2.size} 条（配置 lines2）",
            )
        }
        item {
            InfoRow(
                label = "图源数",
                value = "${state.link.jmImageCandidates.size} 个（配置 sources2）",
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
                Text(if (jmExpanded) "收起 JM 线路" else "展开 JM 线路（${state.link.availableLines2.size} 条）")
            }
        }
        if (jmExpanded) {
            items(state.link.availableLines2, key = { "jm-$it" }) { target ->
                LineRow(
                    target = target,
                    selected = state.currentJmLine == target,
                    onClick = { scope.launch { state.selectJmLine(target) } },
                    millis = state.probeHistoryOf(target),
                )
            }
        }
        item { Hint("点线路即固定使用该条（会写入测速缓存）；下方「重新测速线路与图源」可恢复自动选择。") }


        // ---- PicACG 线路：配置里有 lines3/sources3 就用它，否则用内置池 ----
        item { Spacer(Modifier.height(12.dp)) }
        item { SectionTitle("线路 · PicACG") }
        item {
            InfoRow(
                "线路数",
                "${state.link.picacgLines.size} 条（${if (state.link.picacgFromConfig) "配置 lines3" else "内置固定池"}）",
            )
        }
        item {
            InfoRow(
                "图源数",
                "${state.link.picacgImageCandidates.size} 个（${if (state.link.picacgFromConfig) "配置 sources3" else "内置候选"}）",
            )
        }
        item {
            InfoRow(
                label = "当前线路",
                value = state.currentPicacgLine.removePrefix("https://").removePrefix("http://").ifBlank { "未选择" },
            )
        }
        item {
            OutlinedButton(onClick = { picacgExpanded = !picacgExpanded }) {
                Text(if (picacgExpanded) "收起哔咔线路" else "展开哔咔线路（${state.link.picacgLines.size} 条）")
            }
        }
        if (picacgExpanded) {
            items(state.link.picacgLines, key = { "pica-$it" }) { target ->
                LineRow(
                    target = target,
                    selected = state.currentPicacgLine == target,
                    onClick = { scope.launch { state.selectPicacgLine(target) } },
                    millis = state.probeHistoryOf(target),
                )
            }
        }
        item { Hint("点线路即固定使用该条；哔咔线路默认是内置池，配置里出现 lines3 后会自动改用配置。") }

        item { Spacer(Modifier.height(12.dp)) }

        // ---- 配置与诊断：原来「开发」页的独有内容并到这里，重复按钮只保留一套 ----
        item { SectionTitle("配置与诊断") }
        item {
            Hint(
                "「获取配置并重新测速」= 从网上拉最新配置 + 重新测所有线路与图源 + 用新结果重连；" +
                    "「重新测速线路与图源」= 按当前配置重测一遍。测速过程不会跳回启动页。",
            )
        }
        item {
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(
                    enabled = !state.reprobeBusy,
                    onClick = { scope.launch { state.reprobeFromSettings(fromRemote = true) } },
                ) { Text("获取配置并重新测速") }
                OutlinedButton(
                    enabled = !state.reprobeBusy,
                    onClick = { scope.launch { state.reprobeFromSettings(fromRemote = false) } },
                ) { Text("重新测速线路与图源") }
                OutlinedButton(onClick = onResetImageHost) { Text("清除图源缓存") }
            }
        }
        if (state.reprobeBusy || state.reprobeMessage.isNotBlank()) {
            item {
                Text(
                    text = if (state.reprobeBusy) state.reprobeMessage else "最近一次测速：${state.reprobeMessage}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.reprobeBusy) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        if (state.imageHostInfo.isNotBlank()) {
            item { Hint(state.imageHostInfo) }
        }

        item {
            OutlinedButton(onClick = {
                val text = buildString {
                    appendLine("# ZYComic 可用域名（v${state.configVersion}）")
                    appendLine("# 漫蛙线路 (${state.link.availableLines.size})")
                    state.link.availableLines.forEach { appendLine(it) }
                    appendLine("# 漫蛙图源 (${state.link.manwaImageCandidates.size})")
                    state.link.manwaImageCandidates.forEach { appendLine(it) }
                    appendLine("# JM 线路 (${state.link.availableLines2.size})")
                    state.link.availableLines2.forEach { appendLine(it) }
                    appendLine("# JM 图源 (${state.link.jmImageCandidates.size})")
                    state.link.jmImageCandidates.forEach { appendLine(it) }
                    appendLine("# 哔咔 (${state.link.picacgLines.size})")
                    state.link.picacgLines.forEach { appendLine(it) }
                }
                runCatching {
                    java.awt.Toolkit.getDefaultToolkit().systemClipboard
                        .setContents(java.awt.datatransfer.StringSelection(text), null)
                }
                state.showNotice("已复制全部可用域名到剪贴板")
            }) { Text("复制全部可用域名") }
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
        item { InfoRow("有记录的线路", "${state.link.probeHistoryCount} 条") }
        item {
            val top = state.link.availableLines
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
            ToolbarButton(label = "清空测速历史", onClick = { state.clearProbeHistory() }, danger = true)
        }
        }
        if (tab == SettingsTab.IMAGES) {
        // 图源单独一页：和线路分开，图片域名走这里
            // ---- 漫蛙图源：与线路分开，图片走这条域名 ---
            item { SectionTitle("图源 · 漫蛙") }
            item { InfoRow("当前图源", state.link.planManwaImage.ifBlank { "未测速" }) }
            item { InfoRow("图源数", "${state.link.manwaImageCandidates.size} 个（配置 sources）") }
            item { ImageProbeSummary("漫蛙", state.imageProbesFor("漫蛙")) }
            item {
                OutlinedButton(onClick = { manwaImgExpanded = !manwaImgExpanded }) {
                    Text(if (manwaImgExpanded) "收起图源列表" else "展开图源列表（${state.link.manwaImageCandidates.size} 个）")
                }
            }
            if (manwaImgExpanded) {
                items(state.link.manwaImageCandidates, key = { "img-manwa-$it" }) { host ->
                    LineRow(
                        target = host,
                        selected = state.link.planManwaImage == host,
                        onClick = { state.selectManwaImage(host) },
                        millis = state.imageProbesFor("漫蛙").firstOrNull { it.host == host }?.millis,
                    )
                }
            }
            if (state.configIsBundled) {
                item { Hint("当前用的是程序内置的线路快照，可能过期。点下方「获取配置并重新测速」拉最新配置。") }
            }

            // ---- JM 图源 ----
            item { SectionTitle("图源 · JM") }
            item { InfoRow("当前图源", state.link.planJmImage.ifBlank { "未测速" }) }
            item { InfoRow("图源数", "${state.link.jmImageCandidates.size} 个（配置 sources2）") }
            item { ImageProbeSummary("JM", state.imageProbesFor("JM")) }
            item {
                OutlinedButton(onClick = { jmImgExpanded = !jmImgExpanded }) {
                    Text(if (jmImgExpanded) "收起 JM 图源" else "展开 JM 图源（${state.link.jmImageCandidates.size} 个）")
                }
            }
            if (jmImgExpanded) {
                items(state.link.jmImageCandidates, key = { "img-jm-$it" }) { host ->
                    LineRow(
                        target = host,
                        selected = state.link.planJmImage == host,
                        onClick = { state.selectJmImage(host) },
                        millis = state.imageProbesFor("JM").firstOrNull { it.host == host }?.millis,
                    )
                }
            }

            // ---- 哔咔图源 ----
            item { SectionTitle("图源 · 哔咔") }
            item { InfoRow("当前图源", state.link.planPicacgImage.ifBlank { "未测速" }) }
            item {
                InfoRow(
                    "图源数",
                    "${state.link.picacgImageCandidates.size} 个（${if (state.link.picacgFromConfig) "配置 sources3" else "内置候选"}）",
                )
            }
            item { ImageProbeSummary("哔咔", state.imageProbesFor("哔咔")) }
            item {
                OutlinedButton(onClick = { picacgImgExpanded = !picacgImgExpanded }) {
                    Text(if (picacgImgExpanded) "收起哔咔图源" else "展开哔咔图源（${state.link.picacgImageCandidates.size} 个）")
                }
            }
            if (picacgImgExpanded) {
                items(state.link.picacgImageCandidates, key = { "img-pica-$it" }) { host ->
                    LineRow(
                        target = host,
                        selected = state.link.planPicacgImage == host,
                        onClick = { state.selectPicacgImage(host) },
                        millis = state.imageProbesFor("哔咔").firstOrNull { it.host == host }?.millis,
                    )
                }
            }

        }

        if (tab == SettingsTab.ACCOUNT) {
        item { SectionTitle("漫蛙账号") }
        item {
            if (state.manwaLoggedIn) {
                InfoRow("已登录", state.manwaUser?.displayName.orEmpty().ifBlank { "—" })
                InfoRow("UID", state.manwaUser?.uid.orEmpty().ifBlank { "—" })
                InfoRow("等级 / 积分", "${state.manwaUser?.level ?: 0} 级 · ${state.manwaUser?.point ?: 0} 分")
                InfoRow("收藏", "${state.manwaUser?.favoriteCount ?: 0} 部")
                InfoRow(
                    "签到",
                    if (state.manwaSignedToday) {
                        "今天已签 · 连续 ${state.manwaWelfare?.consecutiveSign ?: 0} 天 · 本月 ${state.manwaWelfare?.signedDays ?: 0} 天"
                    } else {
                        "今天未签"
                    },
                )
            } else {
                Hint("未登录也能浏览与阅读；登录后可同步站点收藏、历史，并领取每日签到积分。")
            }
        }
        item {
            if (!state.manwaLoggedIn) {
                var manwaName by remember { mutableStateOf("") }
                var manwaPass by remember { mutableStateOf("") }
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = manwaName,
                        onValueChange = { manwaName = it },
                        label = { Text("账号 / 邮箱") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("manwa-account"),
                    )
                    OutlinedTextField(
                        value = manwaPass,
                        onValueChange = { manwaPass = it },
                        label = { Text("密码") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("manwa-password"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                scope.launch {
                                    state.loginManwa(manwaName, manwaPass)?.let { state.showNotice(it) }
                                }
                            },
                            enabled = !state.manwaAccountBusy && manwaName.isNotBlank() && manwaPass.isNotEmpty(),
                        ) { Text(if (state.manwaAccountBusy) "登录中…" else "登录漫蛙") }
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { scope.launch { state.refreshManwaUser() } },
                        enabled = !state.manwaAccountBusy,
                    ) { Text("刷新账号") }
                    OutlinedButton(
                        onClick = { scope.launch { state.logoutManwa() } },
                        enabled = !state.manwaAccountBusy,
                    ) { Text("退出登录") }
                }
                Spacer(Modifier.height(10.dp))
                Text("收藏同步", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { scope.launch { state.importManwaFavorites() } },
                        enabled = !state.manwaSyncing,
                    ) { Text(if (state.manwaSyncing) "同步中…" else "导入站点收藏") }
                    OutlinedButton(
                        onClick = { scope.launch { state.pushManwaFavorites() } },
                        enabled = !state.manwaSyncing,
                    ) { Text("上传书架到站点") }
                }
                Spacer(Modifier.height(10.dp))
                Text("历史与签到", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { scope.launch { state.importManwaHistory() } },
                        enabled = !state.manwaSyncing,
                    ) { Text("导入站点历史") }
                    OutlinedButton(
                        onClick = { scope.launch { state.signInManwa() } },
                        enabled = !state.manwaSigning,
                    ) { Text(if (state.manwaSignedToday) "重新签到" else "签到") }
                }
                if (state.manwaSyncResult.isNotBlank()) {
                    Text(
                        text = state.manwaSyncResult,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }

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
                    modifier = Modifier.fillMaxWidth().testTag("picacg-email"),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().testTag("picacg-password"),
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
                    ) { Text(if (state.picacgLoggedIn) "重新登录 PicACG" else "登录 PicACG") }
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
                    ToolbarButton(
                        label = "刷新",
                        onClick = { cacheBytes = com.zycomic.app.desktop.ui.ImageDiskCache.sizeBytes() },
                    )
                    ToolbarButton(
                        label = "清空缓存",
                        onClick = {
                            com.zycomic.app.desktop.ui.ImageDiskCache.clear()
                            com.zycomic.app.desktop.ui.RemoteImageCache.clear()
                            cacheBytes = 0
                            state.showNotice("图片缓存已清空")
                        },
                        danger = true,
                    )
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
                ToolbarButton(label = "清空历史", onClick = onClearHistory, danger = true)
                var confirmClearDownloads by remember { mutableStateOf(false) }
                ToolbarButton(label = "清空已下载", onClick = { confirmClearDownloads = true }, danger = true)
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
        item { SectionTitle("书架隐藏") }
        item { InfoRow("隐藏口令", if (state.hasShelfHidePassword) "已设置" else "未设置") }
        item { InfoRow("已隐藏", "${state.hiddenShelfCount} 本") }
        item {
            var pwdDialog by remember { mutableStateOf(false) }
            var clearDialog by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(onClick = { pwdDialog = true }) {
                    Text(if (state.hasShelfHidePassword) "修改隐藏口令" else "设置隐藏口令")
                }
                OutlinedButton(onClick = { clearDialog = true }, enabled = state.hasShelfHidePassword) {
                    Text("清除口令")
                }
            }
            if (pwdDialog) ShelfHidePasswordDialog(state = state, onDismiss = { pwdDialog = false })
            if (clearDialog) ShelfHideClearPasswordDialog(state = state, onDismiss = { clearDialog = false })
        }
        item {
            Hint(
                "隐藏的书仍在书架原位，但封面不下载、书名与进度显示成占位；点击要输入口令解锁，" +
                    "重启后自动上锁。历史页里同一本也会一起遮住；隐藏只在本机生效，不会去站点取消收藏。",
            )
        }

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
            item { SectionTitle("阅读") }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Switch(
                        checked = state.readerPreloadChapter,
                        onCheckedChange = { state.switchReaderPreload(it) },
                    )
                    Column {
                        Text("预加载整章图片", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (state.readerPreloadChapter) {
                                "打开章节后按顺序把后面所有图片下载到本地缓存（不解码，不占内存），翻页不再等"
                            } else {
                                "只加载当前页附近的几张图，翻页时可能短暂等待"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Switch(
                        checked = state.readerPreloadNextChapter,
                        onCheckedChange = { state.switchReaderPreloadNext(it) },
                        enabled = state.readerPreloadChapter,
                    )
                    Column {
                        Text("预加载下一话", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "读到本章末尾 3 页时，先把下一话的前 ${state.nextChapterPrefetchPages} 页下载好，换话不用等" +
                                if (state.readerPreloadChapter) "" else "（需先开启上一项）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (state.readerPreloadChapter) {
                item {
                    SliderRow(
                        label = "预取并发数",
                        value = state.readerPrefetchConcurrency.toFloat(),
                        range = READER_PREFETCH_CONCURRENCY_MIN.toFloat()..READER_PREFETCH_CONCURRENCY_MAX.toFloat(),
                        steps = READER_PREFETCH_CONCURRENCY_MAX - READER_PREFETCH_CONCURRENCY_MIN - 1,
                        valueLabel = "${state.readerPrefetchConcurrency} 路",
                        tag = "settings-prefetch-concurrency",
                        onChange = { state.switchReaderPrefetchConcurrency(it.toInt()) },
                    )
                }
                item {
                    Hint("同时下载几张图：网络好可以调高（4~6 路），容易限流或卡顿就调低（1~2 路）。")
                }
                item {
                    SliderRow(
                        label = "下一话预热页数",
                        value = state.nextChapterPrefetchPages.toFloat(),
                        range = NEXT_PREFETCH_PAGES_MIN.toFloat()..NEXT_PREFETCH_PAGES_MAX.toFloat(),
                        steps = NEXT_PREFETCH_PAGES_MAX - NEXT_PREFETCH_PAGES_MIN - 1,
                        valueLabel = "${state.nextChapterPrefetchPages} 页",
                        tag = "settings-prefetch-pages",
                        enabled = state.readerPreloadNextChapter,
                        onChange = { state.switchNextChapterPrefetchPages(it.toInt()) },
                    )
                }
            }
            item {
                SliderRow(
                    label = "自动滚动速度",
                    value = state.readerAutoScrollSpeed.toFloat(),
                    range = AUTO_SCROLL_SPEED_MIN.toFloat()..AUTO_SCROLL_SPEED_MAX.toFloat(),
                    steps = AUTO_SCROLL_SPEED_MAX - AUTO_SCROLL_SPEED_MIN - 1,
                    valueLabel = "${state.readerAutoScrollSpeed}/5",
                    tag = "settings-auto-scroll-speed",
                    onChange = { state.switchReaderAutoScrollSpeed(it.roundToInt()) },
                )
            }
            item {
                Hint("条漫模式自动匀速滚动的速度（1 慢 ～ 5 快）；阅读器顶栏开关负责开启/关闭，空格/单击在滚动中暂停与恢复。")
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Switch(
                        checked = state.readerCropBorders,
                        onCheckedChange = { state.switchReaderCrop(it) },
                    )
                    Column {
                        Text("裁掉页面白边", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "把图片四周的纯色留白裁掉，条漫更紧凑",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Switch(
                        checked = state.doublePage,
                        onCheckedChange = { state.switchDoublePage() },
                    )
                    Column {
                        Text("分页模式双页", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "只在「分页」模式下生效；条漫模式始终单列",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("阅读滤镜", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.zycomic.app.desktop.ReaderFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = state.readerFilter == filter,
                                onClick = { state.switchReaderFilter(filter) },
                                label = { Text(filter.label) },
                                modifier = Modifier.testTag("settings-filter-${filter.name}"),
                            )
                        }
                    }
                    Text(
                        "只影响显示不改原图；阅读器顶栏的滤镜图标也能循环切换",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Switch(
                        checked = state.readerPageAnimation,
                        onCheckedChange = { state.switchReaderPageAnimation(it) },
                    )
                    Column {
                        Text("翻页动画", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "关闭后分页模式用键盘 / 点击翻页是瞬切，翻得快时更干脆",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "分页模式点击区",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    TapZoneSettingsRow(
                        title = "点击左区",
                        selected = state.readerTapLeft,
                        tagPrefix = "settings-tap-left",
                        onSelect = { state.switchReaderTapLeft(it) },
                    )
                    TapZoneSettingsRow(
                        title = "点击中区",
                        selected = state.readerTapCenter,
                        tagPrefix = "settings-tap-center",
                        onSelect = { state.switchReaderTapCenter(it) },
                    )
                    TapZoneSettingsRow(
                        title = "点击右区",
                        selected = state.readerTapRight,
                        tagPrefix = "settings-tap-right",
                        onSelect = { state.switchReaderTapRight(it) },
                    )
                    Text(
                        "只在「分页」模式生效；「菜单」= 显隐顶栏与进度条。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
        item { InfoRow("版本", "1.34.0（预览版）") }
        item { InfoRow("数据目录", "%APPDATA%\\ZYComic") }
        item {
            Hint(
                "内容来自第三方站点，本程序只做客户端解析；书架与下载均为本地数据。" +
                    "阅读器支持条漫/分页两种模式，可在阅读页顶栏切换。",
            )
        }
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

/**
 * 图源测速明细：每个候选域名的耗时，失败的显示「超时」。
 *
 * 之前设置页只有「当前图源 / 图源数」，看不出测速到底跑没跑、哪个域名不通。
 */
@Composable
private fun ImageProbeSummary(platform: String, probes: List<com.zycomic.app.desktop.ImageHostProbe>) {
    if (probes.isEmpty()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("图源测速", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(120.dp))
            Text(
                "还没测过（点下方「重新测速线路与图源」）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val ok = probes.filter { it.millis != null }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("图源测速", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(120.dp))
        Text(
            "可用 ${ok.size}/${probes.size}" +
                (ok.minByOrNull { it.millis ?: Long.MAX_VALUE }?.let { " · 最快 ${it.label}" } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
    probes.forEach { probe ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                probe.label,
                style = MaterialTheme.typography.labelSmall,
                color = if (probe.millis != null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
    }
    Text(
        "测速方式：GET 每个域名根路径（1KB Range）；全部超时会回落到默认域名。",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 12.dp, top = 2.dp),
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

/** 带标题、档位值与当前值文字的滑杆行（设置页里替代一堆单选项）。 */
@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueLabel: String,
    tag: String,
    onChange: (Float) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        androidx.compose.material3.Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps.coerceAtLeast(0),
            enabled = enabled,
            modifier = Modifier.weight(1f).testTag(tag),
        )
        Text(
            valueLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun LineRow(
    target: String,
    selected: Boolean,
    onClick: () -> Unit,
    /** 测速耗时（毫秒）；null 表示这条没测到/还没测。 */
    millis: Long? = null,
) {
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
            Text(
                text = millis?.let { "$it ms" } ?: "未测",
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    millis == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    // 500ms 内算快，1500ms 以上标红，方便一眼看出该用哪条
                    millis <= 500 -> MaterialTheme.colorScheme.primary
                    millis >= 1500 -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.padding(end = if (selected) 8.dp else 0.dp),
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

/** 设置页左侧导航的分类。「开发」页已并入「线路与图源」，避免同一批按钮出现两遍。 */
enum class SettingsTab(val label: String) {
    ROUTES("线路与测速"),
    IMAGES("图源"),
    ACCOUNT("账号"),
    STORAGE("存储"),
    PLUGINS("插件"),
    DISPLAY("显示"),
    BACKUP("备份"),
}
@Composable
private fun TapZoneSettingsRow(
    title: String,
    selected: TapZoneAction,
    tagPrefix: String,
    onSelect: (TapZoneAction) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TapZoneAction.entries.forEach { action ->
                FilterChip(
                    selected = selected == action,
                    onClick = { onSelect(action) },
                    label = { Text(action.label) },
                    modifier = Modifier.testTag("$tagPrefix-${action.name.lowercase()}"),
                )
            }
        }
    }
}

@Composable
private fun PlatformToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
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
