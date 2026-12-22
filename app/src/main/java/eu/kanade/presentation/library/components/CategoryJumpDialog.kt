package eu.kanade.presentation.library.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import eu.kanade.presentation.components.RomiDialog
import androidx.compose.material3.MaterialTheme
import tachiyomi.presentation.core.components.RomiTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.category.visualName
import eu.kanade.presentation.theme.RomiTokens
import kotlinx.coroutines.launch
import tachiyomi.domain.category.model.Category
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.text.Collator
import java.util.Locale

/**
 * Fork (personal use, V2): quick jump for categories.
 *
 * Boss has 2055 manga in dozens of by-author categories, and the top tab row
 * only scrolls sideways, so finding one group meant swiping a long way.
 * This dialog lists every category in the same order as the library tabs
 * (the database `order` chosen in the edit-categories screen), with a search
 * field and the manga count per category; tapping a row jumps straight to that tab.
 * The existing tab row is untouched.
 */
@Composable
fun CategoryJumpDialog(
    categories: List<Category>,
    getItemCountForCategory: (Category) -> Int?,
    onDismissRequest: () -> Unit,
    onCategorySelected: (Int) -> Unit,
) {
    var query by remember { mutableStateOf("") }

    // V4.3: 保持书架 tab 的顺序（传入的 categories 已是数据库 order），
    // 不再按显示名重排，否则弹窗顺序会和书架分类 tab 不一致。
    val entries = categories
        .mapIndexed { index, category -> index to category.visualName }
        .filter { (_, name) -> query.isBlank() || name.contains(query, ignoreCase = true) }

    // 新增：右侧字母索引条。遵循书架原序，索引仅做快速滚动定位，不重排列表。
    // 首字母取显示名首字符（中文按 Unicode 字符，不引入拼音库）；索引项排序用中文 Collator 比较。
    val listState = rememberLazyListState()
    // V4.4 修复：LazyListState.scrollToItem 是 suspend 函数，需在协程里调用。
    val coroutineScope = rememberCoroutineScope()
    val indexLetters = remember(entries) {
        val collator = Collator.getInstance(Locale.CHINESE)
        entries
            .map { (_, name) -> name.firstOrNull()?.uppercaseChar() ?: '#' }
            .distinct()
            .sortedWith { a, b -> collator.compare(a.toString(), b.toString()) }
    }
    val indexDescription = stringResource(MR.strings.jump_to_category_index)

    RomiDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(text = "全部分组")
        },
        text = {
            Column {
                RomiTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(text = "搜索分组") },
                    singleLine = true,
                )
                if (entries.isEmpty()) {
                    Text(
                        text = "没有找到分组",
                        modifier = Modifier.padding(top = 16.dp),
                    )
                } else {
                    Row(modifier = Modifier.padding(top = 8.dp)) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(max = 420.dp),
                        ) {
                            items(entries, key = { (index, _) -> categories[index].id }) { (index, name) ->
                                val category = categories[index]
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = RomiTokens.Sizing.TouchTargetMin)
                                        .clickable { onCategorySelected(index) }
                                        .padding(vertical = 12.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = name,
                                        modifier = Modifier.weight(1f),
                                    )
                                    getItemCountForCategory(category)?.let { count ->
                                        Text(
                                            text = "$count 本",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        // 44dp 宽字母索引条（触控下限），点击只滚动到过滤后列表的对应项，不改变列表顺序
                        Column(
                            modifier = Modifier
                                .width(RomiTokens.Sizing.TouchTargetMin)
                                .heightIn(max = 420.dp)
                                .semantics { contentDescription = indexDescription },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            indexLetters.forEach { letter ->
                                Text(
                                    text = letter.toString(),
                                    modifier = Modifier
                                        .clickable {
                                            val target = entries.indexOfFirst { (_, name) ->
                                                (name.firstOrNull()?.uppercaseChar() ?: '#') == letter
                                            }
                                            if (target >= 0) {
                                                // 索引项与过滤后列表同步：搜索时只显示匹配项首字母
                                                coroutineScope.launch { listState.scrollToItem(target) }
                                            }
                                        }
                                        .padding(vertical = 4.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.padding(top = 4.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = "取消")
            }
        },
    )
}
