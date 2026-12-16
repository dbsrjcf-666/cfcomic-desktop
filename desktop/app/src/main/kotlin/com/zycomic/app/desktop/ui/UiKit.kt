package com.zycomic.app.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 漫画模式各列表页统一的界面基元。
 *
 * 之前每个页面各写各的：留白 16/20 混用、标题行有时在左有时在右、多选条一个在顶上一个在底部，
 * 用起来很别扭。这里收成三样东西，所有列表页（浏览 / 搜索 / 全局搜索 / 书架 / 历史 / 下载 / 书签）都用它。
 */

/** 所有列表页统一的页面留白。 */
val PagePadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)

/** 内容源的中文简称（列表角标 / 分组标题用）。 */
fun platformLabel(source: com.zycomic.app.desktop.ContentSource): String = when (source) {
    com.zycomic.app.desktop.ContentSource.MANWA -> "漫蛙"
    com.zycomic.app.desktop.ContentSource.JM -> "JM"
    com.zycomic.app.desktop.ContentSource.PICACG -> "哔咔"
    com.zycomic.app.desktop.ContentSource.LOCAL -> "本地"
    com.zycomic.app.desktop.ContentSource.PLUGIN -> "插件"
}

/** 内容源对应的平台色（列表角标 / 圆点用）；本地、插件等无专属色时给中性灰。 */
fun sourceColor(source: com.zycomic.app.desktop.ContentSource): Color =
    when (source) {
        com.zycomic.app.desktop.ContentSource.MANWA -> PlatformColors.manwa
        com.zycomic.app.desktop.ContentSource.JM -> PlatformColors.jm
        com.zycomic.app.desktop.ContentSource.PICACG -> PlatformColors.picacg
        com.zycomic.app.desktop.ContentSource.LOCAL -> NeutralSourceColor
        com.zycomic.app.desktop.ContentSource.PLUGIN -> NeutralSourceColor
    }

/** 浏览标签页的平台色：与 [sourceColor] 同一套色值，宇总排行单独一色。 */
fun browsePlatformColor(platform: com.zycomic.app.desktop.BrowsePlatform): Color =
    when (platform) {
        com.zycomic.app.desktop.BrowsePlatform.MANWA -> PlatformColors.manwa
        com.zycomic.app.desktop.BrowsePlatform.JM -> PlatformColors.jm
        com.zycomic.app.desktop.BrowsePlatform.PICACG -> PlatformColors.picacg
        com.zycomic.app.desktop.BrowsePlatform.YUZONG -> PlatformColors.yuzong
    }

/** 没有平台专属色时的中性色。 */
private val NeutralSourceColor = Color(0xFF9AA0A6)

/**
 * 角标遮罩用固定深色 + 白字：角标压在封面图上（明暗不定），不能跟随主题 surface，
 * 也不能拿平台亮色当底配深色字（深色主题下对比不够）。
 */
private val BadgeScrim = Color.Black.copy(alpha = 0.68f)
private val BadgeContent = Color.White

/**
 * 统一的来源角标：中性底 + 平台色小圆点 + 白字。
 *
 * 网格卡片（封面右上）与列表行尾共用同一形态，深浅主题下都可读；[color] 为空时只显示中性角标。
 */
@Composable
fun PlatformBadge(
    label: String,
    color: Color? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(BadgeScrim, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (color != null) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = BadgeContent,
            maxLines = 1,
        )
    }
}

/** 列表之间统一的间距（网格模式用 18, 纵向排列用 8）。 */
val GridGap = 18.dp
val ListGap = 8.dp

/**
 * 统一的页面标题行：左边「页面名 · 计数」，右边放只属于这一页的操作。
 *
 * @param text 已经拼好的标题文案（如「书架 · 12 本」「历史 · 30 条」）
 */
@Composable
fun PageTitle(
    text: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke(this)
    }
}

/**
 * 各页面「同一个功能」的统一按钮：多选 / 筛选 / 检查更新 / 隐藏 / 清空…
 *
 * 之前同样的功能在浏览页是 `FilterChip`、在书架是 `OutlinedButton`，看着就不是一套东西。
 * 现在统一成 OutlinedButton 外观：
 * - [selected] 非空表示「开关型」（筛选、多选、只看更新…），选中时高亮；
 * - [danger] 用于清空 / 删除 / 移出这类破坏性操作（文字走 error 色）；
 * - [icon] 可选前置图标（筛选的漏斗、多选的 ✓）。
 */
@Composable
fun ToolbarButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    enabled: Boolean = true,
    danger: Boolean = false,
    icon: ZyGlyph? = null,
) {
    val on = selected == true
    val container = if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent
    val content = when {
        danger -> MaterialTheme.colorScheme.error
        on -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            containerColor = container,
            contentColor = content,
        ),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
        ),
    ) {
        if (icon != null) {
            ZyIcon(icon, size = 14.dp, tint = content)
            Spacer(Modifier.width(6.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * 统一的「多选」底部操作条（浏览页 / 书架 / 历史共用）。
 *
 * 「已选 N 本 / 全选 / 取消」是固定部分，中间的动作由页面通过 [actions] 传进来。
 */
@Composable
fun SelectionBar(
    count: Int,
    total: Int,
    onSelectAll: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 4.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "已选 $count 本",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            TextButton(onClick = onSelectAll) {
                Text(if (total > 0 && count >= total) "取消全选" else "全选")
            }
            actions()
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("取消") }
        }
    }
}
