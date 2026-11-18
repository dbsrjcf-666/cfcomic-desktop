package com.zycomic.app.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zycomic.app.ext.ExtensionEntry
import com.zycomic.app.ext.ExtensionMarket

/**
 * 扩展商店：在线列表 + 搜索 + 语言/内容筛选 + 安装/更新/卸载。
 *
 * 多语言扩展（一个包里带多个语言的源）安装前会弹窗让你选语言。
 */
@Composable
fun ExtensionsScreen(
    entries: List<ExtensionEntry>,
    installed: Set<String>,
    loading: Boolean,
    error: String,
    installing: String,
    onRefresh: () -> Unit,
    onInstall: (ExtensionEntry) -> Unit,
    onUninstall: (ExtensionEntry) -> Unit,
    onBack: () -> Unit,
    onSetLanguage: (String, String) -> Unit = { _, _ -> },
) {
    var query by remember { mutableStateOf("") }
    var langFilter by remember { mutableStateOf("all") }
    var nsfwFilter by remember { mutableStateOf("all") }
    var langPicker by remember { mutableStateOf<ExtensionEntry?>(null) }

    val languages = remember(entries) {
        entries.flatMap { it.languages }.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key }
            .take(12)
    }

    val shown = remember(entries, query, langFilter, nsfwFilter) {
        val q = query.trim()
        entries.asSequence()
            .filter { entry ->
                when (nsfwFilter) {
                    "safe" -> !entry.isNsfw
                    "nsfw" -> entry.isNsfw
                    else -> true
                }
            }
            .filter { entry ->
                langFilter == "all" || entry.languages.any { it.equals(langFilter, ignoreCase = true) }
            }
            .filter { entry ->
                q.isEmpty() || entry.name.contains(q, ignoreCase = true) || entry.pkg.contains(q, ignoreCase = true)
            }
            .toList()
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(onClick = onBack) { Text("← 返回") }
            Text("扩展商店", style = MaterialTheme.typography.titleMedium)
            Text(
                text = if (entries.isEmpty()) "共 0 个" else "共 ${entries.size} 个 · 已装 ${installed.size} 个",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = onRefresh, enabled = !loading) {
                Text(if (loading) "加载中…" else "刷新索引")
            }
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            label = { Text("搜索扩展（名称或包名）") },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(6.dp))

        FilterRow {
            listOf("all" to "全部内容", "safe" to "正常", "nsfw" to "NSFW").forEach { (value, label) ->
                FilterChip(
                    selected = nsfwFilter == value,
                    onClick = { nsfwFilter = value },
                    label = { Text(label) },
                )
            }
        }

        if (languages.size > 1) {
            FilterRow {
                FilterChip(
                    selected = langFilter == "all",
                    onClick = { langFilter = "all" },
                    label = { Text("全部语言") },
                )
                languages.forEach { lang ->
                    FilterChip(
                        selected = langFilter == lang,
                        onClick = { langFilter = if (langFilter == lang) "all" else lang },
                        label = { Text(lang) },
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        when {
            loading && entries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                    Spacer(Modifier.height(10.dp))
                    Text("正在拉取索引…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            error.isNotBlank() && entries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(error, color = MaterialTheme.colorScheme.error)
            }
            shown.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("没有匹配的扩展", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                ScrollableLazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(shown, key = { it.pkg }) { entry ->
                        ExtensionRow(
                            entry = entry,
                            installed = ExtensionMarket.isInstalled(entry, installed),
                            installing = installing == entry.pkg,
                            onInstall = {
                                if (entry.languages.size > 1) {
                                    langPicker = entry
                                } else {
                                    onInstall(entry)
                                }
                            },
                            onUninstall = { onUninstall(entry) },
                        )
                    }
                }
            }
        }
    }

    langPicker?.let { entry ->
        AlertDialog(
            onDismissRequest = { langPicker = null },
            title = { Text("选择 ${ExtensionNames.displayName(entry)} 的语言") },
            text = {
                Column {
                    Text(
                        "该扩展包里包含多个语言的源。选一个就只加载该语言；选「全部语言」则全部加载。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    val key = entry.pkg.substringAfterLast('.').lowercase()
                    FilterRow {
                        OutlinedButton(onClick = {
                            onSetLanguage(key, "all")
                            onInstall(entry)
                            langPicker = null
                        }) { Text("全部语言") }
                        entry.languages.forEach { lang ->
                            FilterChip(
                                selected = lang == langFilter,
                                onClick = {
                                    onSetLanguage(key, lang)
                                    onInstall(entry)
                                    langPicker = null
                                },
                                label = { Text(lang) },
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { langPicker = null }) { Text("取消") }
            },
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FilterRow(content: @Composable androidx.compose.foundation.layout.FlowRowScope.() -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

@Composable
private fun ExtensionRow(
    entry: ExtensionEntry,
    installed: Boolean,
    installing: Boolean,
    onInstall: () -> Unit,
    onUninstall: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExtensionIcon(entry)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = ExtensionNames.displayName(entry),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (installed) {
                        Text("已安装", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (entry.isNsfw) {
                        Text("NSFW", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                Text(
                    text = buildString {
                        val english = ExtensionNames.englishName(entry)
                        if (english.isNotBlank()) append(english)
                        if (entry.version.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append("v${entry.version}")
                        }
                        if (entry.languages.isNotEmpty()) {
                            if (isNotEmpty()) append(" · ")
                            append(entry.languages.joinToString("/"))
                        }
                        if (entry.jarUrl.isBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append("仅 APK")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (installing) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.width(22.dp).height(22.dp))
            } else {
                Button(onClick = onInstall) { Text(if (installed) "更新" else "安装") }
                if (installed) {
                    OutlinedButton(onClick = onUninstall) { Text("卸载") }
                }
            }
        }
    }
}

@Composable
private fun ExtensionIcon(entry: ExtensionEntry) {
    val image = rememberRemoteImage(entry.iconUrl.takeIf { it.isNotBlank() })
    Box(
        modifier = Modifier
            .width(40.dp)
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            androidx.compose.foundation.Image(
                bitmap = image,
                contentDescription = entry.name,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = ExtensionNames.displayName(entry).take(1).uppercase(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
