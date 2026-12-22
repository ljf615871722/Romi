package eu.kanade.presentation.library.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.components.DropdownMenu
import eu.kanade.presentation.components.RomiChip
import java.time.Instant
import java.time.ZoneOffset
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Autorenew
import mihon.icons.materialsymbols.rounded.Book
import mihon.icons.materialsymbols.rounded.Bookmark
import mihon.icons.materialsymbols.rounded.CalendarMonth
import mihon.icons.materialsymbols.rounded.Code
import mihon.icons.materialsymbols.rounded.CollectionsBookmark
import mihon.icons.materialsymbols.rounded.DoneAll
import mihon.icons.materialsymbols.rounded.Edit
import mihon.icons.materialsymbols.rounded.EditNote
import mihon.icons.materialsymbols.rounded.Explore
import mihon.icons.materialsymbols.rounded.FormatListNumbered
import mihon.icons.materialsymbols.rounded.KeyboardArrowDown
import mihon.icons.materialsymbols.rounded.Numbers
import mihon.icons.materialsymbols.rounded.Palette
import mihon.icons.materialsymbols.rounded.Person
import mihon.icons.materialsymbols.rounded.Public
import mihon.icons.materialsymbols.rounded.Schedule
import mihon.icons.materialsymbols.rounded.SortByAlpha
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

// J2K 同款可视化搜索：点字段就往搜索框里插 token，比较字段给 > / < / =，
// 日期字段弹日期选择器。不改搜索/过滤逻辑本身，只拼查询文本。
// 跟 J2K 的区别：没有 AND/NOT 选择器和“可选（OR）”开关——岚漫的查询语
// 言本身就支持在文本里写 - 前缀和 ||，而搜索框只能把光标放末尾，做不
// 了 J2K 那种插到引号中间的光标操作；也没有分值/系列类型下拉，岚漫
// 的查询语言里没有这两个字段。

private enum class BuilderFieldKind { Text, Count, Date }

private data class BuilderField(
    val labelRes: StringResource,
    val icon: ImageVector,
    val token: String,
    val kind: BuilderFieldKind,
)

private val textFields = listOf(
    BuilderField(MR.strings.title, MaterialSymbols.Rounded.SortByAlpha, "title", BuilderFieldKind.Text),
    BuilderField(MR.strings.author, MaterialSymbols.Rounded.Person, "author", BuilderFieldKind.Text),
    BuilderField(MR.strings.artist, MaterialSymbols.Rounded.Palette, "artist", BuilderFieldKind.Text),
    BuilderField(
        MR.strings.library_search_builder_description,
        MaterialSymbols.Rounded.EditNote,
        "description",
        BuilderFieldKind.Text,
    ),
    BuilderField(
        MR.strings.library_search_builder_genre,
        MaterialSymbols.Rounded.CollectionsBookmark,
        "genre",
        BuilderFieldKind.Text,
    ),
    BuilderField(
        MR.strings.library_search_builder_source,
        MaterialSymbols.Rounded.Explore,
        "source",
        BuilderFieldKind.Text,
    ),
    BuilderField(
        MR.strings.library_search_builder_notes,
        MaterialSymbols.Rounded.Edit,
        "notes",
        BuilderFieldKind.Text,
    ),
    BuilderField(
        MR.strings.action_display_language_badge,
        MaterialSymbols.Rounded.Public,
        "language",
        BuilderFieldKind.Text,
    ),
    BuilderField(
        MR.strings.library_search_builder_source_id,
        MaterialSymbols.Rounded.Numbers,
        "source_id",
        BuilderFieldKind.Text,
    ),
)

private val countFields = listOf(
    BuilderField(MR.strings.unread, MaterialSymbols.Rounded.Bookmark, "unread", BuilderFieldKind.Count),
    BuilderField(
        MR.strings.library_search_builder_read,
        MaterialSymbols.Rounded.DoneAll,
        "read",
        BuilderFieldKind.Count,
    ),
    BuilderField(
        MR.strings.label_total_chapters,
        MaterialSymbols.Rounded.FormatListNumbered,
        "total",
        BuilderFieldKind.Count,
    ),
    BuilderField(
        MR.strings.library_search_builder_id,
        MaterialSymbols.Rounded.Code,
        "id",
        BuilderFieldKind.Count,
    ),
    BuilderField(
        MR.strings.library_search_builder_fetch_interval,
        MaterialSymbols.Rounded.Schedule,
        "fetchinterval",
        BuilderFieldKind.Count,
    ),
)

private val dateFields = listOf(
    BuilderField(
        MR.strings.action_sort_date_added,
        MaterialSymbols.Rounded.CalendarMonth,
        "added",
        BuilderFieldKind.Date,
    ),
    BuilderField(
        MR.strings.library_search_builder_next_update,
        MaterialSymbols.Rounded.Autorenew,
        "nextupdate",
        BuilderFieldKind.Date,
    ),
)

// 日期选择器正在等哪一步：单值（带比较符）或范围的起/止日期。
private sealed interface PendingDate {
    data class Single(val field: BuilderField, val comparator: String) : PendingDate
    data class RangeStart(val field: BuilderField) : PendingDate
    data class RangeEnd(val field: BuilderField, val startDate: String) : PendingDate
}

/**
 * 书架搜索的可视化查询构造器（AdaptiveSheet 里的内容）。
 *
 * @param onInsertToken 拼好的 token（例如 `genre:`、`unread>10`、
 * `added>=2026-01-01`），调用方负责追加到现有查询文本末尾。
 * @param onDismiss 关闭本表。
 */
@Composable
fun LibrarySearchBuilderSheet(
    onInsertToken: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var pendingDate by remember { mutableStateOf<PendingDate?>(null) }
    // 每打开一次日期选择器就加一，让 key 换掉旧的 DatePickerState。
    var datePickerRound by remember { mutableIntStateOf(0) }

    fun insertAndClose(token: String) {
        onInsertToken(token)
        onDismiss()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 24.dp),
    ) {
        Text(
            text = stringResource(MR.strings.library_search_builder_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        Text(
            text = stringResource(MR.strings.library_search_builder_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 12.dp),
        )

        BuilderFieldGroup(
            titleRes = MR.strings.library_search_builder_text_fields,
            fields = textFields,
            onTextFieldClick = { field -> insertAndClose("${field.token}:") },
            onCountFieldClick = { _, _ -> },
            onDateFieldClick = { _, _ -> },
        )
        BuilderFieldGroup(
            titleRes = MR.strings.library_search_builder_count_fields,
            fields = countFields,
            onTextFieldClick = { },
            onCountFieldClick = { field, comparator -> insertAndClose("${field.token}$comparator") },
            onDateFieldClick = { _, _ -> },
        )
        BuilderFieldGroup(
            titleRes = MR.strings.library_search_builder_date_fields,
            fields = dateFields,
            onTextFieldClick = { },
            onCountFieldClick = { _, _ -> },
            onDateFieldClick = { field, comparator ->
                if (comparator == "range") {
                    pendingDate = PendingDate.RangeStart(field)
                    datePickerRound++
                } else {
                    pendingDate = PendingDate.Single(field, comparator)
                    datePickerRound++
                }
            },
        )
    }

    val pending = pendingDate
    if (pending != null) {
        key(datePickerRound) {
            val datePickerState = rememberDatePickerState()
            val headerRes = when (pending) {
                is PendingDate.Single -> MR.strings.library_search_builder_pick_date
                is PendingDate.RangeStart -> MR.strings.library_search_builder_pick_start_date
                is PendingDate.RangeEnd -> MR.strings.library_search_builder_pick_end_date
            }
            DatePickerDialog(
                onDismissRequest = { pendingDate = null },
                confirmButton = {
                    TextButton(
                        enabled = datePickerState.selectedDateMillis != null,
                        onClick = {
                            val millis = datePickerState.selectedDateMillis
                            if (millis != null) {
                                val date = Instant.ofEpochMilli(millis)
                                    .atZone(ZoneOffset.UTC).toLocalDate().toString()
                                when (pending) {
                                    is PendingDate.Single -> {
                                        insertAndClose("${pending.field.token}${pending.comparator}$date")
                                        pendingDate = null
                                    }
                                    is PendingDate.RangeStart -> {
                                        // 起始日已定，再开一次选结束日。
                                        pendingDate = PendingDate.RangeEnd(pending.field, date)
                                        datePickerRound++
                                    }
                                    is PendingDate.RangeEnd -> {
                                        insertAndClose(
                                            "(${pending.field.token}>=${pending.startDate}, " +
                                                "${pending.field.token}<=$date)",
                                        )
                                        pendingDate = null
                                    }
                                }
                            }
                        },
                    ) {
                        Text(stringResource(MR.strings.action_apply))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDate = null }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        text = stringResource(headerRes),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    DatePicker(state = datePickerState)
                }
            }
        }
    }
}

@Composable
private fun BuilderFieldGroup(
    titleRes: StringResource,
    fields: List<BuilderField>,
    onTextFieldClick: (BuilderField) -> Unit,
    onCountFieldClick: (BuilderField, String) -> Unit,
    onDateFieldClick: (BuilderField, String) -> Unit,
) {
    Text(
        text = stringResource(titleRes),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        fields.forEach { field ->
            when (field.kind) {
                BuilderFieldKind.Text -> {
                    RomiChip(
                        selected = false,
                        onClick = { onTextFieldClick(field) },
                        label = { Text(stringResource(field.labelRes)) },
                        leadingIcon = { Icon(field.icon, contentDescription = null) },
                    )
                }
                BuilderFieldKind.Count, BuilderFieldKind.Date -> {
                    BuilderComparisonChip(
                        field = field,
                        isDate = field.kind == BuilderFieldKind.Date,
                        onSelectComparator = { comparator ->
                            if (field.kind == BuilderFieldKind.Date) {
                                onDateFieldClick(field, comparator)
                            } else {
                                onCountFieldClick(field, comparator)
                            }
                        },
                    )
                }
            }
        }
    }
}

/**
 * 比较字段的 chip：点一下弹出 > / < / = 菜单（日期字段多一个“介于…”），
 * 选中的比较符由调用方处理（数字直接插 token，日期再开日期选择器）。
 */
@Composable
private fun BuilderComparisonChip(
    field: BuilderField,
    isDate: Boolean,
    onSelectComparator: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        RomiChip(
            selected = expanded,
            onClick = { expanded = true },
            label = { Text(stringResource(field.labelRes)) },
            leadingIcon = { Icon(field.icon, contentDescription = null) },
            trailingIcon = {
                Icon(MaterialSymbols.Rounded.KeyboardArrowDown, contentDescription = null)
            },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(MR.strings.library_search_builder_more_than)) },
                onClick = {
                    expanded = false
                    onSelectComparator(">")
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(MR.strings.library_search_builder_less_than)) },
                onClick = {
                    expanded = false
                    onSelectComparator("<")
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(MR.strings.library_search_builder_exactly)) },
                onClick = {
                    expanded = false
                    onSelectComparator("=")
                },
            )
            if (isDate) {
                DropdownMenuItem(
                    text = { Text(stringResource(MR.strings.library_search_builder_between)) },
                    onClick = {
                        expanded = false
                        onSelectComparator("range")
                    },
                )
            }
        }
    }
}
