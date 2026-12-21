@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package eu.kanade.presentation.util

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.navigation3.ui.LocalNavAnimatedContentScope

/**
 * 4.7.73：书架封面 → 详情封面共享元素。
 * SharedTransitionScope 由 MainActivity 的 SharedTransitionLayout 提供；
 * AnimatedVisibilityScope 从当前 NavEntry 的 LocalNavAnimatedContentScope 读取。
 * 仅封面使用，不把玻璃录制层放进共享动画。
 */
val LocalRomiSharedTransitionScope: ProvidableCompositionLocal<SharedTransitionScope?> =
    compositionLocalOf { null }

private const val COVER_SHARED_KEY_PREFIX = "romi_manga_cover_"

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.romiSharedCover(mangaId: Long): Modifier {
    val sharedScope = LocalRomiSharedTransitionScope.current ?: return this
    val animatedScope = LocalNavAnimatedContentScope.current
    return with(sharedScope) {
        this@romiSharedCover.sharedElement(
            rememberSharedContentState(key = "$COVER_SHARED_KEY_PREFIX$mangaId"),
            animatedVisibilityScope = animatedScope,
        )
    }
}
