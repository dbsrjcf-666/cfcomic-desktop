package com.zycomic.app.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.zycomic.app.desktop.AppState

/** 隐藏条目在书架/历史里显示的占位文案（不解锁就不露出真名）。 */
const val HIDDEN_SHELF_TITLE = "已隐藏的漫画"
const val HIDDEN_SHELF_HINT = "输入口令后查看"

/**
 * 隐藏条目的占位封面。
 *
 * 故意**不去下载封面**：既省一次请求，也不让图片留在内存缓存里被别的入口看到。
 */
@Composable
fun HiddenCoverPlaceholder(modifier: Modifier = Modifier, compact: Boolean = false) {
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "🔒",
                style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.headlineSmall,
            )
            if (!compact) {
                Text(
                    text = "已隐藏",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * 隐藏相关的全局弹框（挂在 AppRoot 里一次即可）。
 *
 * - 挂了「待隐藏」但还没设口令 → 弹设置口令框（设好后自动隐藏）；
 * - 任何页面点到被隐藏的书 → 弹解锁框。
 */
@Composable
fun ShelfHideHost(state: AppState) {
    if (state.pendingHideIds != null) {
        ShelfHidePasswordDialog(state = state, onDismiss = { state.confirmPendingHide() })
    }
    if (state.shelfHideUnlockPrompt) {
        ShelfHideUnlockDialog(
            state = state,
            onDismiss = { state.dismissShelfHideUnlock() },
            onUnlocked = { state.dismissShelfHideUnlock() },
        )
    }
}

/** 输入隐藏口令解锁（只对本次会话有效，重启后重新上锁）。 */
@Composable
fun ShelfHideUnlockDialog(state: AppState, onDismiss: () -> Unit, onUnlocked: () -> Unit) {
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.width(340.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("输入隐藏口令", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; error = null },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("口令") },
                    modifier = Modifier.fillMaxWidth().testTag("shelf-hide-unlock-input"),
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Button(
                        onClick = {
                            val result = state.unlockShelfHide(input)
                            if (result == null) onUnlocked() else error = result
                        },
                        enabled = input.isNotBlank(),
                    ) { Text("解锁") }
                }
            }
        }
    }
}

/**
 * 设置 / 修改隐藏口令。
 *
 * 已有口令时必须先输对原口令（新手口令 + 确认两次）。
 */
@Composable
fun ShelfHidePasswordDialog(state: AppState, onDismiss: () -> Unit) {
    val changing = state.hasShelfHidePassword
    var old by remember { mutableStateOf("") }
    var fresh by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.width(360.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (changing) "修改隐藏口令" else "设置隐藏口令", style = MaterialTheme.typography.titleSmall)
                if (changing) {
                    OutlinedTextField(
                        value = old,
                        onValueChange = { old = it; error = null },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text("原口令") },
                        modifier = Modifier.fillMaxWidth().testTag("shelf-hide-old"),
                    )
                }
                OutlinedTextField(
                    value = fresh,
                    onValueChange = { fresh = it; error = null },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("新口令（至少 4 位）") },
                    modifier = Modifier.fillMaxWidth().testTag("shelf-hide-fresh"),
                )
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { confirm = it; error = null },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("再输一次") },
                    modifier = Modifier.fillMaxWidth().testTag("shelf-hide-confirm"),
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Button(
                        onClick = {
                            val result = if (fresh.trim() != confirm.trim()) {
                                "两次输入的口令不一致"
                            } else {
                                state.setShelfHidePassword(fresh, old.ifBlank { null })
                            }
                            if (result == null) onDismiss() else error = result
                        },
                        enabled = fresh.isNotBlank() && confirm.isNotBlank(),
                    ) { Text(if (changing) "修改并上锁" else "保存并上锁") }
                }
            }
        }
    }
}

/** 清除隐藏口令（要输原口令；同时取消全部隐藏）。 */
@Composable
fun ShelfHideClearPasswordDialog(state: AppState, onDismiss: () -> Unit) {
    var old by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.width(340.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("清除隐藏口令", style = MaterialTheme.typography.titleSmall)
                Text(
                    "清除后书架里被隐藏的 ${state.hiddenShelfCount} 本会全部恢复正常显示。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = old,
                    onValueChange = { old = it; error = null },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("原口令") },
                    modifier = Modifier.fillMaxWidth().testTag("shelf-hide-clear-old"),
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Button(
                        onClick = {
                            val result = state.clearShelfHidePassword(old.ifBlank { null })
                            if (result == null) onDismiss() else error = result
                        },
                        enabled = old.isNotBlank(),
                    ) { Text("确认清除") }
                }
            }
        }
    }
}
