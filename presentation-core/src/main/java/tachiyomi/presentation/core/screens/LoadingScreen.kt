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
 * 1.1 起默认显示「花信 · Petal Bloom」品牌加载动画（全屏居中）；
 * 列表页显式传 [skeleton] = true 才使用统一雾玫瑰呼吸骨架屏。
 * [darkBackground] 用于明确告诉动画当前底色是深色（例如黑色阅读器背景），
 * 为空时按当前主题 surface 明暗自适应。
 */
@Composable
fun LoadingScreen(
    modifier: Modifier = Modifier,
    skeleton: Boolean = false,
    darkBackground: Boolean? = null,
) {
    if (skeleton) {
        RomiSkeletonList(modifier = modifier)
        return
    }
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        RomiLoadingIndicator(darkBackground = darkBackground)
    }
}
