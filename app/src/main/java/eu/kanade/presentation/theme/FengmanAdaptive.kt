package eu.kanade.presentation.theme

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration

/**
 * 枫漫设计系统 v2：响应式断点统一入口。
 *
 * 沿用上游 isTabletUi() 的 720dp 分界作为双栏 / 导航栏（rail）开关，
 * 避免各页自己写 `isTabletUi()` / `screenWidthDp` 造成分界不一致：
 * - Compact  (<600dp)  ：手机单栏、底部玻璃胶囊导航
 * - Medium   (600–719dp)：大屏手机/小折叠，单栏
 * - Expanded (>=720dp)  ：平板双栏设置、导航 rail
 */
object FengmanBreakpoints {
    const val CompactMaxWidth = 599
    const val MediumMinWidth = 600
    const val TabletMinWidth = 720
}

enum class FengmanWindowClass { Compact, Medium, Expanded }

fun Configuration.fengmanWindowClass(): FengmanWindowClass = when {
    smallestScreenWidthDp >= FengmanBreakpoints.TabletMinWidth -> FengmanWindowClass.Expanded
    smallestScreenWidthDp >= FengmanBreakpoints.MediumMinWidth -> FengmanWindowClass.Medium
    else -> FengmanWindowClass.Compact
}

/** 双栏 / rail 布局统一判定（与上游 isTabletUi() 等价）。 */
fun Configuration.isFengmanTwoPane(): Boolean =
    smallestScreenWidthDp >= FengmanBreakpoints.TabletMinWidth

@Composable
@ReadOnlyComposable
fun rememberFengmanWindowClass(): FengmanWindowClass =
    LocalConfiguration.current.fengmanWindowClass()

@Composable
@ReadOnlyComposable
fun rememberFengmanTwoPane(): Boolean =
    LocalConfiguration.current.isFengmanTwoPane()
