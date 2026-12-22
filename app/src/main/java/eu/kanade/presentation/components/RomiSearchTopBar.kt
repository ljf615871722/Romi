package eu.kanade.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import eu.kanade.tachiyomi.ui.home.romiTopBarSurface
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowBack
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Search
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.runOnEnterKeyPressed

/**
 * 4.7.75：二级页统一搜索顶栏（TrackerSearch / 设置搜索等共用）。
 *
 * 返回键 + BasicTextField 搜索框 + 清空按钮，整条顶栏走
 * [romiTopBarSurface]（有 Kyant backdrop 时真玻璃，否则实色），
 * 不再各页重复手写 TopAppBar / 玻璃底 / 占位文案。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RomiSearchTopBar(
    state: TextFieldState,
    placeholder: String,
    onNavigateUp: (() -> Unit)?,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    scrollBehavior: TopAppBarScrollBehavior? = null,
) {
    Column(
        modifier = modifier.romiTopBarSurface(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = Color.Transparent,
            ),
            navigationIcon = {
                if (onNavigateUp != null) {
                    IconButton(onClick = onNavigateUp) {
                        Icon(
                            imageVector = MaterialSymbols.AutoMirroredRounded.ArrowBack,
                            contentDescription = stringResource(MR.strings.action_bar_up_description),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            title = {
                BasicTextField(
                    state = state,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (focusRequester != null) {
                                Modifier.focusRequester(focusRequester)
                            } else {
                                Modifier
                            },
                        )
                        .runOnEnterKeyPressed(action = onSearch),
                    textStyle = MaterialTheme.typography.bodyLarge
                        .copy(color = MaterialTheme.colorScheme.onSurface),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    onKeyboardAction = { onSearch() },
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorator = {
                        if (state.text.isEmpty()) {
                            Text(
                                text = placeholder,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                        it()
                    },
                )
            },
            actions = {
                if (state.text.isNotEmpty()) {
                    // 软键盘搜索键不一定可见；保留回车/IME 提交，并给出同一个可见入口。
                    IconButton(onClick = onSearch) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Search,
                            contentDescription = stringResource(MR.strings.action_search),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(
                        onClick = {
                            state.clearText()
                            focusRequester?.requestFocus()
                        },
                    ) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Close,
                            contentDescription = stringResource(MR.strings.action_reset),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            scrollBehavior = scrollBehavior,
        )
    }
}
