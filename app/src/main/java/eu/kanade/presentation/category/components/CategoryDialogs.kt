package eu.kanade.presentation.category.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import eu.kanade.presentation.components.RomiDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import tachiyomi.presentation.core.components.RomiCheckbox
import tachiyomi.presentation.core.components.RomiTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import eu.kanade.core.preference.asToggleableState
import eu.kanade.presentation.category.visualName
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Add
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.domain.category.model.Category
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.math.roundToInt

@Composable
fun CategoryCreateDialog(
    onDismissRequest: () -> Unit,
    onCreate: (String) -> Unit,
    categories: List<String>,
) {
    var name by remember { mutableStateOf("") }

    val focusRequester = remember { FocusRequester() }
    val nameAlreadyExists = remember(name) { categories.contains(name) }

    RomiDialog(
        // Fork V4.7 (4.6.34): frosted dialog — container 0.85 over the dim scrim.
        onDismissRequest = onDismissRequest,
        confirmButton = {
            TextButton(
                enabled = name.isNotEmpty() && !nameAlreadyExists,
                onClick = {
                    onCreate(name)
                    onDismissRequest()
                },
            ) {
                Text(text = stringResource(MR.strings.action_add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
        title = {
            Text(text = stringResource(MR.strings.action_add_category))
        },
        text = {
            RomiTextField(
                modifier = Modifier
                    .focusRequester(focusRequester),
                value = name,
                onValueChange = { name = it },
                label = {
                    Text(text = stringResource(MR.strings.name))
                },
                supportingText = {
                    val msgRes = if (name.isNotEmpty() && nameAlreadyExists) {
                        MR.strings.error_category_exists
                    } else {
                        MR.strings.information_required_plain
                    }
                    Text(text = stringResource(msgRes))
                },
                isError = name.isNotEmpty() && nameAlreadyExists,
                singleLine = true,
            )
        },
    )

    LaunchedEffect(focusRequester) {
        focusRequester.requestFocus()
    }
}

@Composable
fun CategoryRenameDialog(
    onDismissRequest: () -> Unit,
    onRename: (String) -> Unit,
    categories: List<String>,
    category: String,
) {
    var name by remember { mutableStateOf(category) }
    var valueHasChanged by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }
    val nameAlreadyExists = remember(name) { categories.contains(name) }

    RomiDialog(
        // Fork V4.7 (4.6.34): frosted dialog — container 0.85 over the dim scrim.
        onDismissRequest = onDismissRequest,
        confirmButton = {
            TextButton(
                enabled = valueHasChanged && name.isNotEmpty() && !nameAlreadyExists,
                onClick = {
                    onRename(name)
                    onDismissRequest()
                },
            ) {
                Text(text = stringResource(MR.strings.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
        title = {
            Text(text = stringResource(MR.strings.action_rename_category))
        },
        text = {
            RomiTextField(
                modifier = Modifier.focusRequester(focusRequester),
                value = name,
                onValueChange = {
                    valueHasChanged = name != it
                    name = it
                },
                label = { Text(text = stringResource(MR.strings.name)) },
                supportingText = {
                    val msgRes = if (valueHasChanged && nameAlreadyExists) {
                        MR.strings.error_category_exists
                    } else {
                        MR.strings.information_required_plain
                    }
                    Text(text = stringResource(msgRes))
                },
                isError = valueHasChanged && nameAlreadyExists,
                singleLine = true,
            )
        },
    )

    LaunchedEffect(focusRequester) {
        focusRequester.requestFocus()
    }
}

@Composable
fun CategoryDeleteDialog(
    onDismissRequest: () -> Unit,
    onDelete: () -> Unit,
    category: String,
) {
    RomiDialog(
        // Fork V4.7 (4.6.34): frosted dialog — container 0.85 over the dim scrim.
        onDismissRequest = onDismissRequest,
        confirmButton = {
            TextButton(onClick = {
                onDelete()
                onDismissRequest()
            }) {
                Text(text = stringResource(MR.strings.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
        title = {
            Text(text = stringResource(MR.strings.delete_category))
        },
        text = {
            Text(text = stringResource(MR.strings.delete_category_confirmation, category))
        },
    )
}

@Composable
fun ChangeCategoryDialog(
    initialSelection: List<CheckboxState<Category>>,
    onDismissRequest: () -> Unit,
    onEditCategories: () -> Unit,
    onConfirm: (List<Long>, List<Long>) -> Unit,
    // Fork: when non-null, a "+ New category" row is shown at the top of the
    // dialog; creating a category here immediately assigns the current
    // selection to it (see LibraryViewModel.createCategoryAndAssign). Other
    // callers (Browse, History) pass nothing and keep the old dialog.
    onCreateCategory: ((String) -> Unit)? = null,
) {
    if (initialSelection.isEmpty()) {
        RomiDialog(
            // Fork V4.7 (4.6.34): frosted dialog — container 0.85 over the dim scrim.
            onDismissRequest = onDismissRequest,
            confirmButton = {
                tachiyomi.presentation.core.components.material.TextButton(
                    onClick = {
                        onDismissRequest()
                        onEditCategories()
                    },
                ) {
                    Text(text = stringResource(MR.strings.action_edit_categories))
                }
            },
            title = {
                Text(text = stringResource(MR.strings.action_move_category))
            },
            text = {
                Text(text = stringResource(MR.strings.information_empty_category_dialog))
            },
        )
        return
    }
    var selection by remember { mutableStateOf(initialSelection) }
    // Fork: inline new-category creation. Kept inside this dialog so Boss
    // never has to leave the library to create the category he is moving
    // manga into.
    var newCategoryName by remember { mutableStateOf("") }
    // Fork: 新建分组输入行默认收起，点右上角 + 才展开，平时不占地方。
    var showCreateRow by remember { mutableStateOf(false) }
    val createFieldFocusRequester = remember { FocusRequester() }
    val existingNames = remember(selection) { selection.map { it.value.name } }
    // Fork: 按去空格后的名字校验，免得 "白玉汤 " 这种带空格的绕过重名检查。
    val trimmedNewCategoryName = newCategoryName.trim()
    val newCategoryInvalid = trimmedNewCategoryName.isBlank() || trimmedNewCategoryName in existingNames
    // Fork: 右侧可拖动进度条用的滚动状态（列表内容超出框高时才显示滑块）。
    val scrollState = rememberScrollState()
    // Fork: 点 + 后把列表滚回顶部并聚焦输入框，不然输入行藏在视口上方看不见。
    LaunchedEffect(showCreateRow) {
        if (showCreateRow) {
            scrollState.scrollTo(0)
            createFieldFocusRequester.requestFocus()
        }
    }
    RomiDialog(
        // Fork V4.7 (4.6.34): frosted dialog — container 0.85 over the dim scrim.
        onDismissRequest = onDismissRequest,
        confirmButton = {
            Row {
                tachiyomi.presentation.core.components.material.TextButton(onClick = {
                    onDismissRequest()
                    onEditCategories()
                }) {
                    Text(text = stringResource(MR.strings.action_edit))
                }
                Spacer(modifier = Modifier.weight(1f))
                tachiyomi.presentation.core.components.material.TextButton(onClick = onDismissRequest) {
                    Text(text = stringResource(MR.strings.action_cancel))
                }
                tachiyomi.presentation.core.components.material.TextButton(
                    onClick = {
                        onDismissRequest()
                        onConfirm(
                            selection
                                .filter { it is CheckboxState.State.Checked || it is CheckboxState.TriState.Include }
                                .map { it.value.id },
                            selection
                                .filter { it is CheckboxState.State.None || it is CheckboxState.TriState.None }
                                .map { it.value.id },
                        )
                    },
                ) {
                    Text(text = stringResource(MR.strings.action_ok))
                }
            }
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(MR.strings.action_move_category),
                    modifier = Modifier.weight(1f),
                )
                // Fork: 右上角 + 直接新建分组，不用先进编辑页。
                // onCreateCategory 为空（跳转模式等）时不显示。
                if (onCreateCategory != null) {
                    IconButton(onClick = { showCreateRow = true }) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Add,
                            contentDescription = stringResource(MR.strings.action_add_category),
                        )
                    }
                }
            }
        },
        text = {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val imeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
                val availableHeight = if (maxHeight.value.isFinite()) {
                    maxHeight
                } else {
                    LocalConfiguration.current.screenHeightDp.dp
                }
                // 按可用高度收缩列表，给标题/按钮/内边距预留空间，
                // 避免横屏或键盘弹出时弹窗内容溢出屏幕。
                val listMaxHeight = (availableHeight - 160.dp)
                    .coerceIn(96.dp, 420.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = listMaxHeight)
                        .padding(end = 16.dp)
                        .verticalScroll(scrollState),
                ) {
                    if (onCreateCategory != null && showCreateRow) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RomiTextField(
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(createFieldFocusRequester),
                                value = newCategoryName,
                                onValueChange = { newCategoryName = it },
                                label = {
                                    Text(text = stringResource(MR.strings.action_add_category))
                                },
                                singleLine = true,
                            )
                            tachiyomi.presentation.core.components.material.TextButton(
                                enabled = !newCategoryInvalid,
                                onClick = {
                                    onCreateCategory(trimmedNewCategoryName)
                                    onDismissRequest()
                                },
                            ) {
                                Text(text = stringResource(MR.strings.action_add))
                            }
                        }
                    }
                    selection.forEach { checkbox ->
                        val onChange: (CheckboxState<Category>) -> Unit = {
                            val index = selection.indexOf(it)
                            if (index != -1) {
                                val mutableList = selection.toMutableList()
                                mutableList[index] = it.next()
                                selection = mutableList.toList()
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onChange(checkbox) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            when (checkbox) {
                                is CheckboxState.TriState -> {
                                    TriStateCheckbox(
                                        state = checkbox.asToggleableState(),
                                        onClick = { onChange(checkbox) },
                                    )
                                }
                                is CheckboxState.State -> {
                                    RomiCheckbox(
                                        checked = checkbox.isChecked,
                                        onCheckedChange = { onChange(checkbox) },
                                    )
                                }
                            }

                            Text(
                                text = checkbox.value.visualName,
                                modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                            )
                        }
                    }
                }
                // Fork: 右侧可拖动进度条，分类多时直接拖滑块跳段，不用一屏一屏滑。
                if (scrollState.maxValue > 0) {
                    CategoryDialogScrollbar(
                        scrollState = scrollState,
                        modifier = Modifier.align(Alignment.CenterEnd).height(listMaxHeight),
                    )
                }
            }
        },
    )
}

/**
 * Fork: 设置分类框右侧的可拖动进度条。滑块高度按可视内容比例算，
 * 最短 48dp；拖滑块 1px 按比例滚动内容。内容没超出框高时不显示。
 */
@Composable
private fun CategoryDialogScrollbar(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var viewportHeightPx by remember { mutableFloatStateOf(0f) }
    val maxValue = scrollState.maxValue.toFloat()
    val minThumbPx = with(density) { 48.dp.toPx() }
    val thumbHeightPx = if (maxValue > 0f && viewportHeightPx > 0f) {
        (viewportHeightPx * viewportHeightPx / (viewportHeightPx + maxValue))
            .coerceAtLeast(minThumbPx)
            .coerceAtMost(viewportHeightPx)
    } else {
        0f
    }
    val trackHeightPx = (viewportHeightPx - thumbHeightPx).coerceAtLeast(0f)
    val thumbOffsetPx = if (maxValue > 0f) {
        scrollState.value / maxValue * trackHeightPx
    } else {
        0f
    }
    // 拖滑块 1px = 内容滚动 maxValue / trackHeight px。
    // 直接按轨道高度算，滑块被 48dp 下限钳位后仍能跟手拖到底。
    val dragRatio = if (trackHeightPx > 0f) {
        maxValue / trackHeightPx
    } else {
        1f
    }
    Box(
        modifier = modifier
            .width(20.dp)
                        .onSizeChanged { viewportHeightPx = it.height.toFloat() }
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { delta ->
                    scrollState.dispatchRawDelta(delta * dragRatio)
                },
            ),
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(with(density) { thumbHeightPx.toDp() })
                .offset { IntOffset(0, thumbOffsetPx.roundToInt()) }
                .background(
                    color = MaterialTheme.colorScheme.primary,
                    shape = eu.kanade.presentation.theme.RomiTokens.Radius.PillShape,
                ),
        )
    }
}
