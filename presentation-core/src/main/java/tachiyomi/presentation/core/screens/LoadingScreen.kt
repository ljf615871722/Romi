package tachiyomi.presentation.core.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import tachiyomi.presentation.core.components.RomiSkeletonList

/**
 * 通用加载页。列表页传 [skeleton] = true 使用统一雾玫瑰呼吸骨架屏，
 * 其余弹窗/小区域保留转圈指示器。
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
        CircularProgressIndicator()
    }
}
