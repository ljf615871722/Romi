package eu.kanade.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.kyant.backdrop.backdrops.layerBackdrop
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.ui.home.LocalGlassBackdrop
import eu.kanade.tachiyomi.ui.home.RomiGlassDialogHost
import eu.kanade.tachiyomi.ui.home.rememberGlassPageBackdrop
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

/**
 * 岚漫设计系统 v2：二级页壳层。
 *
 * 全 App 二级页统一在这里处理：
 * - 奶油底 Scaffold + 玻璃 AppBar（返回箭头、操作区、滚动行为）
 * - 4.7.75：Haze 全量移除，二级页统一 Kyant backdrop（内容区录制 +
 *   topBar 槽同窗采样），与主页顶栏/底栏同一套引擎与配方
 * - 可选悬浮按钮槽（FAB 高度自动计入内容 padding）
 * - 返回箭头为 null 时不显示（如需自定义顶栏请直接用 Scaffold）
 *
 * 页面自身只写内容，不再重复 backdrop / AppBar / hazeSource。
 */
@Composable
fun RomiSecondaryPage(
    title: String,
    onNavigateUp: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    RomiSecondaryPageInternal(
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
fun RomiSecondaryPage(
    titleRes: StringResource,
    onNavigateUp: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    RomiSecondaryPageInternal(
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
fun RomiSecondaryPage(
    titleContent: @Composable () -> Unit,
    onNavigateUp: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    RomiSecondaryPageInternal(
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
private fun RomiSecondaryPageInternal(
    title: String?,
    titleContent: (@Composable () -> Unit)?,
    onNavigateUp: (() -> Unit)?,
    modifier: Modifier,
    actions: @Composable RowScope.() -> Unit,
    floatingActionButton: @Composable () -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) {
    val contentBackdrop = rememberGlassPageBackdrop()
    RomiGlassDialogHost(
        backdrop = contentBackdrop,
        modifier = modifier.fillMaxSize(),
    ) {
    Scaffold(
        topBar = { scrollBehavior ->
            CompositionLocalProvider(LocalGlassBackdrop provides contentBackdrop) {
                if (titleContent != null) {
                    AppBar(
                        titleContent = titleContent,
                        navigateUp = onNavigateUp,
                        actions = actions,
                        scrollBehavior = scrollBehavior,
                    )
                } else {
                    AppBar(
                        title = title.orEmpty(),
                        navigateUp = onNavigateUp,
                        actions = actions,
                        scrollBehavior = scrollBehavior,
                    )
                }
            }
        },
        floatingActionButton = floatingActionButton,
    ) { contentPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(contentBackdrop),
        ) {
            content(contentPadding)
        }
    }
    }
}
