package eu.kanade.presentation.library.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import eu.kanade.presentation.components.RomiDialog
import androidx.compose.material3.MaterialTheme
import tachiyomi.presentation.core.components.RomiCheckbox
import tachiyomi.presentation.core.components.RomiTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.ui.library.GroupFilter

/**
 * P1: 组内搜索/筛选弹层。只对当前分组生效：按标题关键词、仅未读、仅已下载过滤，
 * 减少在几十上百本的分组里上下滑。过滤逻辑复用 LibraryItem 的现有字段
 * （unreadCount / downloadCount / isLocal），与全局筛选同一语义。
 */
@Composable
fun GroupFilterDialog(
    initial: GroupFilter?,
    onConfirm: (GroupFilter?) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf(initial?.query.orEmpty()) }
    var unreadOnly by remember { mutableStateOf(initial?.unreadOnly == true) }
    var downloadedOnly by remember { mutableStateOf(initial?.downloadedOnly == true) }

    RomiDialog(
        // Fork V4.7 (4.6.34): frosted dialog — container 0.85 over the dim scrim.
        onDismissRequest = onDismiss,
        title = { Text(text = "组内筛选") },
        text = {
            Column {
                RomiTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(text = "标题关键词") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    RomiCheckbox(
                        checked = unreadOnly,
                        onCheckedChange = { unreadOnly = it },
                    )
                    Text(
                        text = "仅未读",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    RomiCheckbox(
                        checked = downloadedOnly,
                        onCheckedChange = { downloadedOnly = it },
                    )
                    Text(
                        text = "仅已下载",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (initial != null) {
                    Text(
                        text = "当前已筛选：${initial.describe()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(GroupFilter(query = query, unreadOnly = unreadOnly, downloadedOnly = downloadedOnly))
                },
            ) {
                Text(text = "确定")
            }
        },
        dismissButton = {
            Row {
                if (initial != null) {
                    TextButton(onClick = { onConfirm(null) }) {
                        Text(text = "清除")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(text = "取消")
                }
            }
        },
    )
}
