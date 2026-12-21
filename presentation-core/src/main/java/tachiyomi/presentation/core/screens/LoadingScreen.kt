package tachiyomi.presentation.core.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import tachiyomi.presentation.core.components.RomiSkeletonList

/**
 * 通用加载页。4.7.75 起默认走统一雾玫瑰呼吸骨架屏；
 * 仅极少数确实需要转圈的调用方显式传 [skeleton] = false。
 */
@Composable
fun LoadingScreen(
    modifier: Modifier = Modifier,
    skeleton: Boolean = true,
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
