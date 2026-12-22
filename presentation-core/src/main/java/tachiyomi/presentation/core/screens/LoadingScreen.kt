package tachiyomi.presentation.core.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import tachiyomi.presentation.core.components.RomiLoadingIndicator
import tachiyomi.presentation.core.components.RomiSkeletonList

/**
 * 通用加载页。
 *
 * 4.7.77 起默认显示「Rose Bloom」品牌加载动画（全屏居中）；
 * 列表页显式传 [skeleton] = true 才使用统一雾玫瑰呼吸骨架屏。
 * （4.7.75 曾把默认改成骨架，导致阅读器等非列表页误显示成 6 行书列表骨架，
 * 4.7.77 已恢复默认非骨架并换成新动画。）
 */
@Composable
fun LoadingScreen(
    modifier: Modifier = Modifier,
    skeleton: Boolean = false,
) {
    if (skeleton) {
        RomiSkeletonList(modifier = modifier)
        return
    }
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        RomiLoadingIndicator()
    }
}
