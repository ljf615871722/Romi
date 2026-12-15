package eu.kanade.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.chrisbanes.haze.hazeSource
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.ui.home.rememberGlassHazeState
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

/**
 * 枫漫设计系统 v2：二级页壳层。
 *
 * 全 App 二级页统一在这里处理：
 * - 奶油底 Scaffold + 玻璃 AppBar（返回箭头、操作区、滚动行为）
 * - 列表/内容区作为 Haze 模糊采样源，顶栏自动呈玻璃质感
 * - 可选悬浮按钮槽（FAB 高度自动计入内容 padding）
 * - 返回箭头为 null 时不显示（如需自定义顶栏请直接用 Scaffold）
 *
 * 页面自身只写内容，不再重复 rememberGlassHazeState / AppBar / hazeSource。
 */
@Composable
fun FengmanSecondaryPage(
    title: String,
    onNavigateUp: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    FengmanSecondaryPageInternal(
        title = title,
        titleContent = null,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
        actions = actions,
        floatingActionButton = floatingActionButton,
        content = content,
    )
}

@Composable
fun FengmanSecondaryPage(
    titleRes: StringResource,
    onNavigateUp: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    FengmanSecondaryPageInternal(
        title = stringResource(titleRes),
        titleContent = null,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
        actions = actions,
        floatingActionButton = floatingActionButton,
        content = content,
    )
}

/** 带自定义标题内容（例如标题 + 数量胶囊）的二级页壳层。 */
@Composable
fun FengmanSecondaryPage(
    titleContent: @Composable () -> Unit,
    onNavigateUp: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    FengmanSecondaryPageInternal(
        title = null,
        titleContent = titleContent,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
        actions = actions,
        floatingActionButton = floatingActionButton,
        content = content,
    )
}

@Composable
private fun FengmanSecondaryPageInternal(
    title: String?,
    titleContent: (@Composable () -> Unit)?,
    onNavigateUp: (() -> Unit)?,
    modifier: Modifier,
    actions: @Composable RowScope.() -> Unit,
    floatingActionButton: @Composable () -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) {
    val hazeState = rememberGlassHazeState()
    Scaffold(
        modifier = modifier,
        topBar = { scrollBehavior ->
            if (titleContent != null) {
                AppBar(
                    titleContent = titleContent,
                    navigateUp = onNavigateUp,
                    actions = actions,
                    scrollBehavior = scrollBehavior,
                    hazeState = hazeState,
                )
            } else {
                AppBar(
                    title = title.orEmpty(),
                    navigateUp = onNavigateUp,
                    actions = actions,
                    scrollBehavior = scrollBehavior,
                    hazeState = hazeState,
                )
            }
        },
        floatingActionButton = floatingActionButton,
    ) { contentPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState),
        ) {
            content(contentPadding)
        }
    }
}
