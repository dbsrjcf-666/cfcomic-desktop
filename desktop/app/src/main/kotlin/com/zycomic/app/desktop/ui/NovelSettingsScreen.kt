package com.zycomic.app.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.NovelTheme
import kotlinx.coroutines.launch

/**
 * 小说模式专属设置：书源 + 阅读排版 + 书架信息。
 *
 * 和漫画设置完全分开：漫画那边的线路/账号/插件/开发在这里都不出现。
 */
@Composable
fun NovelSettingsScreen(state: AppState) {
    val scope = rememberCoroutineScope()
    var showImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    var showUrlImport by remember { mutableStateOf(false) }
    var sourceUrl by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("书源", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

        // 书源列表：内置笔趣阁 + 用户导入
        state.novel.rules.forEachIndexed { index, rule ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                androidx.compose.material3.RadioButton(
                    selected = index == state.novel.activeRuleIndex,
                    onClick = { state.novel.selectNovelRule(index) },
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = rule.name + if (rule.builtin) "（内置）" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = rule.baseUrls.firstOrNull().orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!rule.builtin) {
                    OutlinedButton(onClick = { state.novel.removeNovelRule(index) }) { Text("删除") }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { showImport = true }) { Text("粘贴书源") }
            OutlinedButton(onClick = { showUrlImport = true }) { Text("从 URL 导入") }
            OutlinedButton(onClick = { pickLocalBook(onPicked = { path -> scope.launch { state.novel.importLocalNovel(path) } }) }) {
                Text("导入 TXT / EPUB")
            }
            OutlinedButton(onClick = { scope.launch { state.novel.testNovelSource() } }) { Text("测试书源") }
        }
        Text(
            text = state.novel.testResult.ifBlank { "书源规则是 JSON，可粘贴任意站点配置" },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(6.dp))
        Text("阅读排版", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

        Text("字号：${state.novel.fontSize}sp", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { state.novel.switchNovelFontSize(-2) }) { Text("A-") }
            OutlinedButton(onClick = { state.novel.switchNovelFontSize(2) }) { Text("A+") }
        }

        Text("行距：${"%.1f".format(state.novel.lineHeight)}", style = MaterialTheme.typography.labelMedium)
        Slider(
            value = state.novel.lineHeight,
            onValueChange = { state.novel.switchNovelLineHeight(it) },
            valueRange = 1.2f..2.6f,
            modifier = Modifier.width(320.dp),
        )

        Text("左右边距：${state.novel.margin}dp", style = MaterialTheme.typography.labelMedium)
        Slider(
            value = state.novel.margin.toFloat(),
            onValueChange = { state.novel.switchNovelMargin(it.toInt()) },
            valueRange = 8f..80f,
            modifier = Modifier.width(320.dp),
        )

        Text("背景", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                NovelTheme.PAPER to "纸白",
                NovelTheme.SEPIA to "米黄",
                NovelTheme.DARK to "夜间",
            ).forEach { (theme, label) ->
                FilterChip(
                    selected = state.novel.theme == theme,
                    onClick = { state.novel.switchNovelTheme(theme) },
                    label = { Text(label) },
                )
            }
        }

        Text("字体", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.novel.serif, onClick = { state.novel.switchNovelSerif(true) }, label = { Text("宋体") })
            FilterChip(selected = !state.novel.serif, onClick = { state.novel.switchNovelSerif(false) }, label = { Text("黑体") })
        }

        Spacer(Modifier.height(6.dp))
        Text("缓存", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text("同时缓存的章节数（越大越快，但更容易被站点限流）", style = MaterialTheme.typography.labelMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("限流后自动续传", style = MaterialTheme.typography.labelMedium)
            FilterChip(
                selected = state.novel.cacheAutoResume,
                onClick = { state.novel.switchNovelCacheAutoResume(!state.novel.cacheAutoResume) },
                label = { Text(if (state.novel.cacheAutoResume) "开" else "关") },
            )
            Text(
                text = "每 5 分钟自动重试，直到整本缓存完",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1, 2, 4, 6, 8).forEach { value ->
                FilterChip(
                    selected = state.novel.cacheConcurrency == value,
                    onClick = { state.novel.switchNovelCacheConcurrency(value) },
                    label = { Text("$value 章") },
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Text("关于", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        NovelInfoRow("应用", "CFComic（漫画 + 小说）")
        NovelInfoRow("书架里的书", "${state.shelfItemsForMode.size} 本")
        Text(
            text = "小说书源目前只有内置的笔趣阁；后续会支持导入自定义书源（JSON 规则）。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    if (showImport) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showImport = false }) {
            androidx.compose.material3.Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(Modifier.width(540.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("导入书源（JSON）", style = MaterialTheme.typography.titleSmall)
                    androidx.compose.material3.OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it; importError = null },
                        label = { Text("粘贴书源 JSON") },
                        minLines = 10,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    importError?.let { message ->
                        Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val error = state.novel.addNovelRule(importText)
                            if (error == null) {
                                showImport = false
                                importText = ""
                            } else {
                                importError = error
                            }
                        }) { Text("导入") }
                        OutlinedButton(onClick = { showImport = false }) { Text("取消") }
                        OutlinedButton(onClick = { importText = SAMPLE_NOVEL_RULE }) { Text("填入示例") }
                    }
                    Text(
                        text = "示例里的选择器需按目标站点改：css 或 css@href / css@src。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    }
    if (showUrlImport) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showUrlImport = false }) {
            androidx.compose.material3.Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(Modifier.width(540.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("从 URL 导入书源", style = MaterialTheme.typography.titleSmall)
                    androidx.compose.material3.OutlinedTextField(
                        value = sourceUrl,
                        onValueChange = { sourceUrl = it },
                        label = { Text("书源 JSON 地址（GitHub raw / jsDelivr / 合集链接）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = sourceUrl.isNotBlank() && !state.novel.importing,
                            onClick = { scope.launch { state.novel.importNovelRulesFromUrl(sourceUrl) } },
                        ) { Text(if (state.novel.importing) "导入中…" else "开始导入") }
                        OutlinedButton(onClick = { showUrlImport = false }) { Text("关闭") }
                    }
                    if (state.novel.importResult.isNotBlank()) {
                        Text(
                            text = state.novel.importResult,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.novel.importResult.startsWith("导入完成")) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Text(
                        text = "支持单个书源或书源数组；GitHub 直连失败会自动尝试 jsDelivr / gh-proxy 镜像。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun NovelInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(120.dp),
        )
        Text(text = value, style = MaterialTheme.typography.bodySmall)
    }
}

/** 用系统文件对话框选 TXT / EPUB（AWT FileDialog，Windows 原生）。 */
private fun pickLocalBook(onPicked: (String) -> Unit) {
    val dialog = java.awt.FileDialog(null as java.awt.Frame?, "选择 TXT / EPUB", java.awt.FileDialog.LOAD)
    dialog.setFilenameFilter { _, name ->
        name.lowercase().endsWith(".txt") || name.lowercase().endsWith(".epub")
    }
    dialog.isVisible = true
    val dir = dialog.directory ?: return
    val file = dialog.file ?: return
    onPicked(java.nio.file.Path.of(dir, file).toAbsolutePath().toString())
}

private val SAMPLE_NOVEL_RULE = """
{
  "name": "示例书源",
  "baseUrls": ["https://www.example-novel.com"],
  "charset": "auto",
  "search": {
    "url": "/search.php?keyword={{key}}",
    "item": "tr",
    "title": "a",
    "link": "a@href",
    "author": "td:nth-child(3)"
  },
  "detail": { "title": "#info h1", "intro": "#intro", "cover": "#fmimg img@src" },
  "chapters": { "item": "#list dd a" },
  "content": { "text": "#content", "remove": ["script", ".ad"] }
}
""".trim()
