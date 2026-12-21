package eu.kanade.presentation.reader.appbars

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import eu.kanade.presentation.reader.components.ChapterNavigator
import eu.kanade.presentation.reader.components.ChapterNavigatorType
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import tachiyomi.presentation.core.components.material.padding

/** 顶/底栏滑入滑出时长。 */
private const val ReaderAppBarsAnimationMillis = 200

private const val ReaderBarsFadeMillis = 150

@Composable
fun ReaderAppBars(
    visible: Boolean,

    mangaTitle: String?,
    chapterTitle: String?,
    navigateUp: () -> Unit,
    onClickTopAppBar: () -> Unit,
    bookmarked: Boolean,
    onToggleBookmarked: () -> Unit,
    onOpenInWebView: (() -> Unit)?,
    onOpenInBrowser: (() -> Unit)?,
    onShare: (() -> Unit)?,

    chapterNavigatorType: ChapterNavigatorType,
    verticalNavigatorHeight: Float,
    onNextChapter: () -> Unit,
    enabledNext: Boolean,
    onPreviousChapter: () -> Unit,
    enabledPrevious: Boolean,
    currentPage: Int,
    totalPages: Int,
    onPageIndexChange: (Int) -> Unit,
    onPageIndexChangeFinished: () -> Unit,

    readingMode: ReadingMode,
    onClickReadingMode: () -> Unit,
    orientation: ReaderOrientation,
    onClickOrientation: () -> Unit,
    cropEnabled: Boolean,
    onClickCropBorder: () -> Unit,
    onClickSettings: () -> Unit,
    translateActive: Boolean = false,
    onClickTranslate: () -> Unit = {},

    // V4.4: 阅读页快调入口（默认关闭，调用方按需开启）
    showQuickSettings: Boolean = false,
    onBrightnessChange: (Int) -> Unit = {},
    onToggleFullscreen: () -> Unit = {},
    onThemeChange: (Int) -> Unit = {},
) {
    // 顶/底栏常驻组合，不进退场；动画只写 graphicsLayer 的 alpha/translation，
    // 不增删节点、不改布局高度。State 在 graphicsLayer lambda 里延迟读，
    // 动画期间不触发重组，只更新图层属性。
    val slideProgress = animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(ReaderAppBarsAnimationMillis),
        label = "ReaderBarsSlide",
    )
    val fadeProgress = animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(ReaderBarsFadeMillis),
        label = "ReaderBarsFade",
    )

    Column(modifier = Modifier.fillMaxHeight()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = fadeProgress.value
                    translationY = -size.height * (1f - slideProgress.value)
                }
                .then(
                    if (visible) Modifier else Modifier.clearAndSetSemantics {},
                ),
        ) {
            ReaderTopBar(
                modifier = Modifier.clickable(enabled = visible, onClick = onClickTopAppBar),
                mangaTitle = mangaTitle,
                chapterTitle = chapterTitle,
                navigateUp = navigateUp,
                bookmarked = bookmarked,
                onToggleBookmarked = onToggleBookmarked,
                onOpenInWebView = onOpenInWebView,
                onOpenInBrowser = onOpenInBrowser,
                onShare = onShare,
            )
        }

        if (!chapterNavigatorType.isHorizontal()) {
            val sliderOnLeft = chapterNavigatorType == ChapterNavigatorType.VERTICAL_LEFT
            CompositionLocalProvider(
                LocalLayoutDirection provides if (sliderOnLeft) LayoutDirection.Ltr else LayoutDirection.Rtl,
            ) {
                Row(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .graphicsLayer {
                                alpha = fadeProgress.value
                                translationX = (if (sliderOnLeft) -1f else 1f) *
                                    size.width * (1f - slideProgress.value)
                            }
                            .then(
                                if (visible) {
                                    Modifier
                                } else {
                                    Modifier.clearAndSetSemantics {}
                                },
                            ),
                    ) {
                        Spacer(modifier = Modifier.width(MaterialTheme.padding.small))
                        Box(
                            modifier = Modifier.fillMaxHeight(),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            ChapterNavigator(
                                modifier = Modifier.fillMaxHeight(verticalNavigatorHeight),
                                type = chapterNavigatorType,
                                onNextChapter = onNextChapter,
                                enabledNext = enabledNext,
                                onPreviousChapter = onPreviousChapter,
                                enabledPrevious = enabledPrevious,
                                currentPage = currentPage,
                                totalPages = totalPages,
                                onPageIndexChange = onPageIndexChange,
                                onPageIndexChangeFinished = onPageIndexChangeFinished,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = fadeProgress.value
                    translationY = size.height * (1f - slideProgress.value)
                }
                .then(
                    if (visible) Modifier else Modifier.clearAndSetSemantics {},
                ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                if (chapterNavigatorType.isHorizontal()) {
                    ChapterNavigator(
                        type = chapterNavigatorType,
                        onNextChapter = onNextChapter,
                        enabledNext = enabledNext,
                        onPreviousChapter = onPreviousChapter,
                        enabledPrevious = enabledPrevious,
                        currentPage = currentPage,
                        totalPages = totalPages,
                        onPageIndexChange = onPageIndexChange,
                        onPageIndexChangeFinished = onPageIndexChangeFinished,
                    )
                }
                ReaderBottomBar(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MaterialTheme.padding.small)
                        // 底栏底部 inset 用不随系统栏显隐变化的稳定值，
                        // 避免菜单显隐时系统栏切换导致底栏高度跳动/重排。
                        .windowInsetsPadding(
                            WindowInsets.navigationBarsIgnoringVisibility.only(
                                WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                            ),
                        ),
                    readingMode = readingMode,
                    onClickReadingMode = onClickReadingMode,
                    orientation = orientation,
                    onClickOrientation = onClickOrientation,
                    cropEnabled = cropEnabled,
                    onClickCropBorder = onClickCropBorder,
                    onClickSettings = onClickSettings,
                    translateActive = translateActive,
                    onClickTranslate = onClickTranslate,
                )
            }
        }

        // V4.4: 悬浮快调按钮，独立显示，不受顶/底栏显隐影响
        if (showQuickSettings) {
            ReaderQuickSettings(
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(MaterialTheme.padding.medium),
                onBrightnessChange = onBrightnessChange,
                onToggleFullscreen = onToggleFullscreen,
                onThemeChange = onThemeChange,
                onPreviousChapter = onPreviousChapter,
                enabledPrevious = enabledPrevious,
                onNextChapter = onNextChapter,
                enabledNext = enabledNext,
            )
        }
    }
}
