@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package eu.kanade.presentation.util

import androidx.compose.animation.AnimatedVisibilityScope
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

/**
 * 4.7.73 修复：HomeScreen 内层 Tab NavDisplay 的 AnimatedContentScope 在
 * 主页 Route 退场时不会变 invisible，导致封面 overlay 卡在书架原位置/回程错位。
 * 由 HomeScreen 把外层 HomeRoute 的 AnimatedContentScope 透传进来，共享元素源端
 * 才能跟随外层路由一起退场。
 */
val LocalOuterNavAnimatedContentScope: ProvidableCompositionLocal<AnimatedVisibilityScope?> =
    compositionLocalOf { null }

private const val COVER_SHARED_KEY_PREFIX = "romi_manga_cover_"

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.romiSharedCover(mangaId: Long): Modifier {
    val sharedScope = LocalRomiSharedTransitionScope.current ?: return this
    val animatedScope = LocalOuterNavAnimatedContentScope.current
        ?: LocalNavAnimatedContentScope.current
    return with(sharedScope) {
        this@romiSharedCover.sharedElement(
            rememberSharedContentState(key = "$COVER_SHARED_KEY_PREFIX$mangaId"),
            animatedVisibilityScope = animatedScope,
        )
    }
}
