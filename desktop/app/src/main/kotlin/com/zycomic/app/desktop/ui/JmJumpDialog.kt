package com.zycomic.app.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.JmAlbumJump
import kotlinx.coroutines.launch

/** 禁漫号跳转 + 随机本，对应手机端浏览页左下角的入口。 */
@Composable
fun JmJumpDialog(state: AppState, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    fun errorText(): String = state.notice.ifBlank { state.error ?: "操作失败，请稍后重试" }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("禁漫号 / 随机本") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        invalid = false
                        failure = null
                    },
                    label = { Text("禁漫号（专辑 ID）") },
                    singleLine = true,
                    isError = invalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = if (invalid) {
                        { Text("请输入正整数") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text(
                    "随机本从 JM「连载更新」板块抽取，5 分钟内复用推荐缓存。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(
                    enabled = !loading,
                    onClick = {
                        loading = true
                        failure = null
                        scope.launch {
                            val ok = state.openRandomJmAlbum()
                            loading = false
                            if (ok) onDismiss() else failure = errorText()
                        }
                    },
                ) {
                    Text(if (loading) "抽取中…" else "随机本")
                }
                Row {
                    TextButton(enabled = !loading, onClick = onDismiss) { Text("取消") }
                    TextButton(
                        enabled = !loading,
                        onClick = {
                            val id = JmAlbumJump.albumId(input)
                            if (id == null) {
                                invalid = true
                                return@TextButton
                            }
                            loading = true
                            failure = null
                            scope.launch {
                                val ok = state.openJmAlbumId(id)
                                loading = false
                                if (ok) onDismiss() else failure = errorText()
                            }
                        },
                    ) { Text("打开") }
                }
            }
        },
    )
}
