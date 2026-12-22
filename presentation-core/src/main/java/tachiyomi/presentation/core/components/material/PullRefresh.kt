package tachiyomi.presentation.core.components.material

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import tachiyomi.presentation.core.components.RomiLoadingIndicator
import tachiyomi.presentation.core.theme.RomiCoreTokens

/**
 * 下拉刷新容器（1.2.2）：指示器换成岚漫「花信」加载动画 + 实色圆形底，
 * 不再使用 M3 默认圆环指示器。
 *
 * @param refreshing Whether the layout is currently refreshing
 * @param onRefresh Lambda which is invoked when a swipe to refresh gesture is completed.
 * @param enabled Whether the the layout should react to swipe gestures or not.
 * @param indicatorPadding Content padding for the indicator, to inset the indicator in if required.
 * @param content The content containing a vertically scrollable composable.
 */
@Composable
fun PullRefresh(
    refreshing: Boolean,
    enabled: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    indicatorPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable () -> Unit,
) {
    val state = rememberPullToRefreshState()
    Box(
        modifier = modifier
            .pullToRefresh(
                isRefreshing = refreshing,
                state = state,
                enabled = enabled,
                onRefresh = onRefresh,
            ),
    ) {
        content()

        if (refreshing) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(indicatorPadding),
                shape = RomiCoreTokens.Radius.CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                RomiLoadingIndicator(
                    modifier = Modifier.padding(8.dp),
                    size = 28.dp,
                )
            }
        }
    }
}
