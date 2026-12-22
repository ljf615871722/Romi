package eu.kanade.tachiyomi.ui.reader

import android.app.assist.AssistContent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import eu.kanade.presentation.components.RomiDialog
import eu.kanade.presentation.theme.RomiTokens
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.zacsweers.metro.Inject
import eu.kanade.domain.base.BasePreferences
import eu.kanade.presentation.reader.DisplayRefreshHost
import eu.kanade.presentation.reader.OrientationSelectDialog
import eu.kanade.presentation.reader.ReaderContentOverlay
import eu.kanade.presentation.reader.ReaderNavigationOverlay
import eu.kanade.presentation.reader.ReaderNavigationOverlayState
import eu.kanade.presentation.reader.ReaderPageActionsDialog
import eu.kanade.presentation.reader.ReaderPageIndicator
import eu.kanade.presentation.reader.ReadingModeSelectDialog
import eu.kanade.presentation.reader.OverlayTapAction
import eu.kanade.presentation.reader.TranslatedPageOverlay
import eu.kanade.presentation.reader.appbars.ReaderAppBars
import eu.kanade.presentation.reader.components.ChapterNavigatorType
import eu.kanade.presentation.reader.settings.ReaderSettingsDialog
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.reader.ReaderViewModel.SetAsCoverResult.AddToLibraryFirst
import eu.kanade.tachiyomi.ui.reader.ReaderViewModel.SetAsCoverResult.Error
import eu.kanade.tachiyomi.ui.reader.ReaderViewModel.SetAsCoverResult.Success
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.tachiyomi.ui.reader.translate.MangaPageTranslator
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReaderSettingsViewModel
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.ui.reader.viewer.LocalPageColorFilter
import eu.kanade.tachiyomi.ui.reader.viewer.Viewer
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerNavigation.Action
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerNavigation.NavigationRegion
import eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerViewer
import eu.kanade.tachiyomi.ui.reader.viewer.webtoon.WebtoonViewer
import eu.kanade.tachiyomi.ui.webview.WebViewActivity
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.readerBackgroundColor
import eu.kanade.tachiyomi.util.system.toShareIntent
import eu.kanade.tachiyomi.util.system.toast
import eu.kanade.tachiyomi.util.view.setComposeContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.app.di.AppGraph
import mihon.core.metro.metroGraph
import tachiyomi.core.common.Constants
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.RomiLoadingIndicator
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.util.collectAsState

class ReaderActivity : BaseActivity() {

    private val graph: AppGraph by lazy { metroGraph() }

    companion object {
        fun newIntent(context: Context, mangaId: Long?, chapterId: Long?): Intent {
            return Intent(context, ReaderActivity::class.java).apply {
                putExtra("manga", mangaId)
                putExtra("chapter", chapterId)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }
    }

    @Inject private lateinit var readerPreferences: ReaderPreferences

    @Inject private lateinit var preferences: BasePreferences

    @Inject private lateinit var mangaPageTranslator: MangaPageTranslator


    val viewModel by viewModels<ReaderViewModel> { graph.viewModelFactory }
    val settingsViewModel by viewModels<ReaderSettingsViewModel> {
        viewModelFactory { initializer { ReaderSettingsViewModel(viewModel, readerPreferences, preferences, mangaPageTranslator) } }
    }
    private var assistUrl: String? = null

    private var menuToggleToast: Toast? = null
    // p38 点「看原图」后阅读器 UI 全弹出：覆盖层控件
    // 点击与底层 viewer 的点按检测同收一次点按（AndroidView
    // 互操作下 Compose 消费挡不住 viewer），viewer 把它
    // 当中心点按 toggleMenu。记录控件点击时刻，300ms 内
    // 的 viewer 点按视为同一次穿透，忽略。
    private var lastOverlayControlTapMs = 0L
    // p50 覆盖层控件是否真可见（淡出后 false），顶部抑制据此开关。
    private var overlayControlsVisible = false
    private var readingModeToast: Toast? = null
    private val displayRefreshHost = DisplayRefreshHost()
    private val navigationOverlayState = ReaderNavigationOverlayState()

    private val windowInsetsController by lazy { WindowInsetsControllerCompat(window, window.decorView) }

    private var isLoadingViewer by mutableStateOf(false)
    // 1.1：首图真正上屏前保持「花信」加载遮罩（翻页 / 条漫阅读器都适用），
    // 避免先全屏「花信」再切页面「花信」两段加载。
    private var firstImageReady by mutableStateOf(true)

    /**
     * Viewer used to display the pages (pager, webtoon, ...).
     */
    private val viewerFlow = MutableStateFlow<Viewer?>(null)
    private val viewer: Viewer? inline get() = viewerFlow.value

    var isScrollingThroughPages = false
        private set

    /**
     * Called when the activity is created. Initializes the presenter and configuration.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        graph.inject(this)
        registerSecureActivity(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                OVERRIDE_TRANSITION_OPEN,
                R.anim.shared_axis_x_push_enter,
                R.anim.shared_axis_x_push_exit,
            )
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.shared_axis_x_push_enter, R.anim.shared_axis_x_push_exit)
        }

        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        windowInsetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        super.onCreate(savedInstanceState)

        setComposeContent {
            val state by viewModel.state.collectAsState()
            val general by settingsViewModel.general.collectAsState()
            val showPageNumber by readerPreferences.showPageNumber.collectAsState()
            val flashOnPageChange by readerPreferences.flashOnPageChange.collectAsState()
            val colorOverlayEnabled by readerPreferences.colorFilter.collectAsState()
            val colorOverlay by readerPreferences.colorFilterValue.collectAsState()
            val colorOverlayMode by readerPreferences.colorFilterMode.collectAsState()
            val brightness by settingsViewModel.brightness.collectAsState()
            val navigation = settingsViewModel.navigation.collectAsState().value

            // p37 背景色：智能档用当前页采样色（未采样到先
            // 占位色），其余档跟设置。原图层与译图层共用
            // 同一个 backgroundColor，译图不再写死黑色。
            val smartBackground by viewModel.smartBackground.collectAsState()
            val settingBackground = remember(general.theme) {
                Color(baseContext.readerBackgroundColor(general.theme))
            }
            val backgroundColor = if (
                general.theme == ReaderPreferences.ReaderTheme.SMART && smartBackground != null
            ) {
                Color(smartBackground!!)
            } else {
                settingBackground
            }
            val colorOverlayBlendMode = remember(colorOverlayMode) {
                ReaderPreferences.ColorFilterMode.getOrNull(colorOverlayMode)?.second
            }

            LaunchedEffect(brightness) { setWindowBrightness(brightness) }
            // 阅读器背景可能是白/黑/灰/智能采样，状态栏与导航栏图标
            // 明暗必须跟阅读背景走，不能跟系统主题走。
            val isLightReaderBackground = backgroundColor.luminance() > 0.5f
            LaunchedEffect(isLightReaderBackground) {
                windowInsetsController.isAppearanceLightStatusBars = isLightReaderBackground
                windowInsetsController.isAppearanceLightNavigationBars = isLightReaderBackground
            }

            val forceNavigationOverlay = remember { settingsViewModel.takeNavigationOverlayForNewUser() }
            LaunchedEffect(navigation) {
                if (navigation == null) return@LaunchedEffect
                val showOnStart = forceNavigationOverlay || settingsViewModel.general.value.navigationOverlayOnStart
                navigationOverlayState.setNavigation(navigation, showOnStart)
            }

            val focusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) { focusRequester.requestFocus() }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(backgroundColor)
                    .onPreviewKeyEvent(::onKeyEvent)
                    .focusRequester(focusRequester)
                    .focusable()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            navigationOverlayState.hide()
                        }
                    }
                    .then(if (general.keepScreenOn) Modifier.keepScreenOn() else Modifier),
            ) {
                val currentViewer by viewerFlow.collectAsState()
                ReaderViewer()

                // 1.2.2：条漫阅读器（WebtoonViewer）同样接入首图遮罩，
                // 之前只判断 PagerViewer，条漫打开时仍是全屏「花信」结束后又出现页面「花信」。
                val awaitingFirstPage =
                    (currentViewer is PagerViewer || currentViewer is WebtoonViewer) && !firstImageReady
                if (isLoadingViewer || awaitingFirstPage) {
                    LoadingScreen(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(backgroundColor),
                        darkBackground = !isLightReaderBackground,
                    )
                    return@Box
                }

                ReaderContentOverlay(
                    brightness = brightness,
                    color = colorOverlay.takeIf { colorOverlayEnabled },
                    colorBlendMode = colorOverlayBlendMode,
                )

                // 页码牌常驻组合、淡入淡出，不再随菜单显隐硬切；alpha 只在
                // graphicsLayer lambda 里读，动画期间不触发整页重组。
                val pageIndicatorAlpha = animateFloatAsState(
                    targetValue = if (!state.menuVisible && showPageNumber) 1f else 0f,
                    animationSpec = tween(RomiTokens.Motion.StandardMs),
                    label = "ReaderPageIndicatorAlpha",
                )
                if (showPageNumber) {
                    ReaderPageIndicator(
                        currentPage = state.currentPage,
                        totalPages = state.totalPages,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(
                                WindowInsets.navigationBarsIgnoringVisibility.only(
                                    WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                                ),
                            )
                            .graphicsLayer { alpha = pageIndicatorAlpha.value },
                    )
                }

                if (flashOnPageChange) {
                    DisplayRefreshHost(hostState = displayRefreshHost)
                }

                ReaderNavigationOverlay(state = navigationOverlayState)


                // 日漫本地翻译 P0：译图覆盖层（翻页自动退出，见 ReaderViewModel）。
                val translationState by viewModel.translationState.collectAsState()
                val chapterPretranslate by
                    viewModel.chapterPretranslateState.collectAsState()
                // p11：失败完整原因对话框（多行可选中复制），
                // toast 只留短句——p10 长 detail 被 toast 截断看不全。
                var translationErrorDetail by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(translationState) {
                    val error = translationState as? ReaderViewModel.PageTranslationState.Error
                    if (error != null) {
                        if (error.detail != null) {
                            // p40 失败只留弹窗一种提示，不再
                            // toast+弹窗双打断。
                            translationErrorDetail = error.detail
                        } else toast(
                            when (error.kind) {
                                ReaderViewModel.TranslationError.ModelNotReady ->
                                    MR.strings.translation_model_not_ready
                                ReaderViewModel.TranslationError.NoTextFound ->
                                    MR.strings.translation_no_text_found
                                ReaderViewModel.TranslationError.PageNotReady ->
                                    MR.strings.translation_page_not_ready
                                ReaderViewModel.TranslationError.Failed ->
                                    MR.strings.translation_failed
                            },
                        )
                        viewModel.consumeTranslationError()
                    }
                }
                val overlayReadingMode = ReadingMode.fromPreference(viewModel.getMangaReadingMode())
                // p13 实时进度+引擎徽标：翻译中取 Translating 的
                // 进度，流式上屏取 Showing 带的进度，终版只留徽标。
                val translationProgress = when (val ts = translationState) {
                    is ReaderViewModel.PageTranslationState.Translating -> ts.progress
                    is ReaderViewModel.PageTranslationState.Showing -> ts.progress
                    else -> null
                }
                // p74：译图边距 modifier remember 住，菜单显隐重组时
                // 参数引用不变，译图绘制子树可跳过重组。
                val translatedImageInsets = when {
                    !general.fullscreen -> WindowInsets.systemBars
                    !general.drawUnderCutout -> WindowInsets.displayCutout
                    else -> WindowInsets(0)
                }
                val translatedImageModifier = remember(
                    general.fullscreen,
                    general.drawUnderCutout,
                    translatedImageInsets,
                ) {
                    Modifier.windowInsetsPadding(translatedImageInsets)
                }
                TranslatedPageOverlay(
                    bitmap = (translationState as? ReaderViewModel.PageTranslationState.Showing)?.bitmap,
                    isTranslating = translationState is ReaderViewModel.PageTranslationState.Translating,
                    diagnostics = (translationState as? ReaderViewModel.PageTranslationState.Showing)?.diagnostics,
                    progressLabel = translationProgress?.label,
                    progressFraction = translationProgress?.fraction,
                    engineLabel = (translationState as? ReaderViewModel.PageTranslationState.Showing)
                        ?.engineLabel,
                    verticalSwipe = overlayReadingMode.direction == ReadingMode.Direction.Vertical,
                    reversedSwipe = overlayReadingMode == ReadingMode.RIGHT_TO_LEFT,
                    onSwipeForward = { viewer?.moveForward() },
                    onSwipeBackward = { viewer?.moveBackward() },
                    onDismiss = viewModel::dismissTranslation,
                    onMainThreadStall = viewModel::logMainThreadStall,
                    onOriginalToggle = { original, peek ->
                        viewModel.logOriginalToggle(original, peek)
                        // p39 切原图/译图后恢复沉浸：菜单自动
                        // 隐藏，不再一直挂着（长按预览不算切换，
                        // 松手恢复原状，菜单不动）。
                        if (!peek) hideMenu()
                    },
                    backgroundColor = backgroundColor,
                    menuVisible = state.menuVisible,
                    fullscreen = general.fullscreen,
                    onControlTap = {
                        lastOverlayControlTapMs = System.currentTimeMillis()
                    },
                    onControlsVisibleChanged = { visible ->
                        overlayControlsVisible = visible
                    },
                    // p39 译图与原图同尺寸：缩放档/裁边跟
                    // 阅读器设置（分页/条漫各取其裁边开关），
                    // 边距与 viewer 同款 insets。
                    imageScaleTypeValue = readerPreferences.imageScaleType.get(),
                    cropBorders = if (
                        ReadingMode.isPagerType(viewModel.getMangaReadingMode())
                    ) {
                        readerPreferences.cropBorders.get()
                    } else {
                        readerPreferences.cropBordersWebtoon.get()
                    },
                    imageModifier = translatedImageModifier,
                    onTapToggleMenu = ::toggleMenu,
                    // p40 点按分区跟阅读器 navigation 设置走。
                    resolveTapAction = { pos ->
                        when (
                            settingsViewModel.navigation.value?.getAction(pos)
                        ) {
                            Action.FORWARD -> OverlayTapAction.Forward
                            Action.BACKWARD -> OverlayTapAction.Backward
                            else -> OverlayTapAction.Menu
                        }
                    },
                    pageKey = "${state.currentChapter?.chapter?.id}-${state.currentPage}",
                    onRetry = viewModel::retryTranslateCurrentPage,
                    pretranslateLabel = chapterPretranslate?.label,
                    pretranslateRunning =
                        chapterPretranslate?.running == true,
                    onPretranslateChapter =
                        viewModel::startChapterPretranslate,
                    onCancelPretranslate =
                        viewModel::cancelChapterPretranslate,
                    onDisplayInfo = { info ->
                        viewModel.logReaderUi("译图显示", info)
                    },
                    onTapLog = { info ->
                        viewModel.logReaderUi("译图点按", info)
                    },
                )
                // p41 顶/底栏必须在译图覆盖层之上：旧版
                // AppBars 在覆盖层之前，译图不透明底色把
                // 菜单整层盖住——中心点按其实切换了
                // menuVisible，但 Boss 看不见；切原图时
                // 覆盖层透明，菜单才露出来。现移到覆盖层
                // 之后，译图/原图点中心都能唤出菜单。
                AppBars(state = state)
                // p50 失败小条盖在覆盖层与顶/底栏之上，按钮可点。
                translationErrorDetail?.let { detail ->
                    // p50 失败改非模态小条：贴底部不挡阅读，
                    // 可继续翻页；重试/查看原因/关闭都在条上，
                    // 完整原因展开在条内滚动看。
                    var showErrorDetail by remember(detail) { mutableStateOf(false) }
                    Surface(
                        shape = RomiTokens.Radius.CardShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 6.dp,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 88.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(
                                horizontal = 16.dp,
                                vertical = 10.dp,
                            ),
                        ) {
                            Text(
                                "翻译失败：这一页没翻出来，可以重试；原图不受影响。",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (showErrorDetail) {
                                SelectionContainer(
                                    Modifier
                                        .heightIn(max = 220.dp)
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    Text(
                                        detail,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.End,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                TextButton(
                                    onClick = { showErrorDetail = !showErrorDetail },
                                ) {
                                    Text(if (showErrorDetail) "收起原因" else "查看原因")
                                }
                                TextButton(
                                    onClick = { translationErrorDetail = null },
                                ) {
                                    Text("关闭")
                                }
                                TextButton(
                                    onClick = {
                                        translationErrorDetail = null
                                        viewModel.retryTranslateCurrentPage()
                                    },
                                ) {
                                    Text("重试")
                                }
                            }
                        }
                    }
                }
            }

            if (state.isLoadingAdjacentChapter) {
                RomiDialog(
                    onDismissRequest = {},
                    confirmButton = {},
                    text = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RomiLoadingIndicator(size = 32.dp)
                            Text(stringResource(MR.strings.loading))
                        }
                    },
                )
            }

            val onDismissRequest = viewModel::closeDialog
            when (state.dialog) {
                is ReaderViewModel.Dialog.Settings -> {
                    ReaderSettingsDialog(
                        onDismissRequest = onDismissRequest,
                        onShowMenus = { setMenuVisibility(true) },
                        onHideMenus = { setMenuVisibility(false) },
                        viewModel = settingsViewModel,
                    )
                }
                is ReaderViewModel.Dialog.ReadingModeSelect -> {
                    ReadingModeSelectDialog(
                        onDismissRequest = onDismissRequest,
                        viewModel = settingsViewModel,
                        onChange = { stringRes ->
                            menuToggleToast?.cancel()
                            if (!readerPreferences.showReadingMode.get()) {
                                menuToggleToast = toast(stringRes)
                            }
                        },
                    )
                }
                is ReaderViewModel.Dialog.OrientationModeSelect -> {
                    OrientationSelectDialog(
                        onDismissRequest = onDismissRequest,
                        viewModel = settingsViewModel,
                        onChange = { stringRes ->
                            menuToggleToast?.cancel()
                            menuToggleToast = toast(stringRes)
                        },
                    )
                }
                is ReaderViewModel.Dialog.PageActions -> {
                    ReaderPageActionsDialog(
                        onDismissRequest = onDismissRequest,
                        onSetAsCover = viewModel::setAsCover,
                        onShare = viewModel::shareImage,
                        onSave = viewModel::saveImage,
                    )
                }
                null -> {}
            }
        }

        if (!viewModel.hasValidArgs) {
            finish()
            return
        }

        NotificationReceiver.dismissNotification(
            this,
            viewModel.mangaId.hashCode(),
            Notifications.ID_NEW_CHAPTERS,
        )

        setMenuVisibility(viewModel.state.value.menuVisible)

        // Finish when incognito mode is disabled
        preferences.incognitoMode.changes()
            .drop(1)
            .onEach { if (!it) finish() }
            .launchIn(lifecycleScope)

        viewModel.state
            .map { it.initError }
            .distinctUntilChanged()
            .filterNotNull()
            .onEach(::setInitialChapterError)
            .launchIn(lifecycleScope)

        viewModel.state
            .map { it.manga }
            .distinctUntilChanged()
            .filterNotNull()
            .onEach { updateViewer() }
            .launchIn(lifecycleScope)

        viewModel.state
            .map { it.viewerChapters }
            .distinctUntilChanged()
            .filterNotNull()
            .onEach(::setChapters)
            .launchIn(lifecycleScope)

        viewModel.eventFlow
            .onEach { event ->
                when (event) {
                    ReaderViewModel.Event.ReloadViewerChapters -> {
                        viewModel.state.value.viewerChapters?.let(::setChapters)
                    }
                    ReaderViewModel.Event.PageChanged -> {
                        displayRefreshHost.flash()
                    }
                    is ReaderViewModel.Event.SetOrientation -> {
                        setOrientation(event.orientation)
                    }
                    is ReaderViewModel.Event.SavedImage -> {
                        onSaveImageResult(event.result)
                    }
                    is ReaderViewModel.Event.ShareImage -> {
                        onShareImageResult(event.uri, event.page)
                    }
                    is ReaderViewModel.Event.CopyImage -> {
                        onCopyImageResult(event.uri)
                    }
                    is ReaderViewModel.Event.SetCoverResult -> {
                        onSetAsCoverResult(event.result)
                    }
                }
            }
            .launchIn(lifecycleScope)
    }

    /**
     * Called when the activity is destroyed. Cleans up the viewer and any view.
     */
    override fun onDestroy() {
        super.onDestroy()
        viewer?.destroy()
        menuToggleToast?.cancel()
        readingModeToast?.cancel()
    }

    override fun onPause() {
        viewModel.saveHistory()
        super.onPause()
    }

    /**
     * Set menu visibility again on activity resume to apply immersive mode again if needed.
     * Helps with rotations.
     */
    override fun onResume() {
        super.onResume()
        viewModel.restartReadTimer()
        setMenuVisibility(viewModel.state.value.menuVisible)
    }

    /**
     * Called when the window focus changes. It sets the menu visibility to the last known state
     * to apply immersive mode again if needed.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            setMenuVisibility(viewModel.state.value.menuVisible)
        }
    }

    override fun onProvideAssistContent(outContent: AssistContent) {
        super.onProvideAssistContent(outContent)
        assistUrl?.let { outContent.webUri = it.toUri() }
    }

    /**
     * Called when the user clicks the back key or the button on the toolbar. The call is
     * delegated to the presenter.
     */
    override fun finish() {
        viewModel.onActivityFinish()
        super.finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                OVERRIDE_TRANSITION_CLOSE,
                R.anim.shared_axis_x_pop_enter,
                R.anim.shared_axis_x_pop_exit,
            )
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.shared_axis_x_pop_enter, R.anim.shared_axis_x_pop_exit)
        }
    }

    @Composable
    private fun ReaderViewer() {
        val viewer by viewerFlow.collectAsState()
        val general by settingsViewModel.general.collectAsState()
        val insets = when {
            !general.fullscreen -> WindowInsets.systemBars
            !general.drawUnderCutout -> WindowInsets.displayCutout
            else -> WindowInsets(0)
        }
        val colorFilter = remember(general.grayscale, general.invertedColors) {
            viewerColorFilter(general.grayscale, general.invertedColors)
        }

        // Each viewer filters its page images alone: transition, loading and error pages keep their colours.
        CompositionLocalProvider(LocalPageColorFilter provides colorFilter) {
            key(viewer) {
                viewer?.Content(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(insets),
                )
            }
        }
    }

    /**
     * Handles a key [event] before anything else in the reader. Movement happens on key up.
     */
    private fun onKeyEvent(event: KeyEvent): Boolean {
        val viewer = viewer ?: return false
        val navigation = settingsViewModel.navigation.value ?: return false
        val isUp = event.type == KeyEventType.KeyUp
        val action = when (event.key) {
            Key.VolumeDown, Key.VolumeUp -> {
                val general = settingsViewModel.general.value
                if (!general.volumeKeysEnabled || viewModel.state.value.menuVisible) return false
                if ((event.key == Key.VolumeDown) != general.volumeKeysInverted) Action.FORWARD else Action.BACKWARD
            }
            Key.DirectionRight -> if (event.isCtrlPressed) {
                Action.FORWARD
            } else {
                navigation.actionOf(
                    NavigationRegion.RIGHT,
                )
            }
            Key.DirectionLeft -> if (event.isCtrlPressed) {
                Action.BACKWARD
            } else {
                navigation.actionOf(
                    NavigationRegion.LEFT,
                )
            }
            Key.DirectionDown, Key.PageDown -> Action.FORWARD
            Key.DirectionUp, Key.PageUp -> Action.BACKWARD
            Key.Menu -> Action.MENU
            Key.N -> {
                if (isUp) loadNextChapter()
                return true
            }
            Key.P -> {
                if (isUp) loadPreviousChapter()
                return true
            }
            else -> return false
        }
        if (isUp) {
            when (action) {
                Action.MENU -> toggleMenu()
                Action.FORWARD -> viewer.moveForward()
                Action.BACKWARD -> viewer.moveBackward()
            }
        }
        return true
    }

    /**
     * Called from the viewer when it's tapped at [pos], given as a fraction of its size.
     */
    fun onViewerTap(pos: Offset) {
        // p38 穿透抑制（操作日志定位：切原图与菜单弹出
        // 同一时刻）：译图覆盖层在场时，顶部控件区
        // （感叹号/看原图所在带）的点按、以及控件点击后
        // 300ms 内的点按，都不触发菜单/翻页，保持沉浸。
        val overlayActive = viewModel.translationState.value.let {
            it is ReaderViewModel.PageTranslationState.Showing ||
                it is ReaderViewModel.PageTranslationState.Translating
        }
        val inControlBand = pos.y < 0.14f && (pos.x < 0.25f || pos.x > 0.65f)
        val recentControlTap =
            System.currentTimeMillis() - lastOverlayControlTapMs < 300L
        // p50 控件淡出且菜单没开时顶部带不抑制，点按正常
        // 唤菜单/翻页；只在控件可见或刚点过控件（防穿透
        // 300ms）时才吞。
        val controlsShowing = overlayControlsVisible ||
            viewModel.state.value.menuVisible
        if (overlayActive &&
            ((inControlBand && controlsShowing) || recentControlTap)
        ) {
            viewModel.logReaderUi(
                "点按穿透抑制",
                "x=${"%.2f".format(pos.x)} y=${"%.2f".format(pos.y)}" +
                    " 控件区=$inControlBand 近控件点击=$recentControlTap",
            )
            return
        }
        val action = settingsViewModel.navigation.value?.getAction(pos) ?: Action.MENU
        when (action) {
            Action.MENU -> toggleMenu()
            Action.FORWARD -> viewer?.moveForward()
            Action.BACKWARD -> viewer?.moveBackward()
        }
    }

    @Composable
    fun AppBars(state: ReaderViewModel.State) {
        val isHttpSource = state.source is HttpSource
        val readingMode = ReadingMode.fromPreference(viewModel.getMangaReadingMode())

        val cropBorderPaged by readerPreferences.cropBorders.collectAsState()
        val cropBorderWebtoon by readerPreferences.cropBordersWebtoon.collectAsState()
        val isPagerType = ReadingMode.isPagerType(viewModel.getMangaReadingMode())
        val cropEnabled = if (isPagerType) cropBorderPaged else cropBorderWebtoon

        val verticalNavigatorModes by readerPreferences.verticalNavigator.collectAsState()
        val verticalNavigator = verticalNavigatorModes.contains(readingMode)
        val verticalNavigatorOnLeft by readerPreferences.verticalNavigatorOnLeft.collectAsState()
        val verticalNavigatorHeight by readerPreferences.verticalNavigatorHeight.collectAsState()

        ReaderAppBars(
            visible = state.menuVisible,

            mangaTitle = state.manga?.title,
            chapterTitle = state.currentChapter?.chapter?.name,
            navigateUp = ::navigateUp,
            onClickTopAppBar = ::openMangaScreen,
            bookmarked = state.bookmarked,
            onToggleBookmarked = viewModel::toggleChapterBookmark,
            onOpenInWebView = ::openChapterInWebView.takeIf { isHttpSource },
            onOpenInBrowser = ::openChapterInBrowser.takeIf { isHttpSource },
            onShare = ::shareChapter.takeIf { isHttpSource },

            chapterNavigatorType = if (!verticalNavigator) {
                if (readingMode == ReadingMode.RIGHT_TO_LEFT) {
                    ChapterNavigatorType.HORIZONTAL_RTL
                } else {
                    ChapterNavigatorType.HORIZONTAL_LTR
                }
            } else {
                if (verticalNavigatorOnLeft) {
                    ChapterNavigatorType.VERTICAL_LEFT
                } else {
                    ChapterNavigatorType.VERTICAL_RIGHT
                }
            },
            verticalNavigatorHeight = verticalNavigatorHeight / 100f,
            onNextChapter = ::loadNextChapter,
            enabledNext = state.viewerChapters?.nextChapter != null,
            onPreviousChapter = ::loadPreviousChapter,
            enabledPrevious = state.viewerChapters?.prevChapter != null,
            currentPage = state.currentPage,
            totalPages = state.totalPages,
            onPageIndexChange = {
                isScrollingThroughPages = true
                moveToPageIndex(it)
            },
            onPageIndexChangeFinished = {
                isScrollingThroughPages = false
            },

            readingMode = ReadingMode.fromPreference(
                viewModel.getMangaReadingMode(resolveDefault = false),
            ),
            onClickReadingMode = viewModel::openReadingModeSelectDialog,
            orientation = ReaderOrientation.fromPreference(
                viewModel.getMangaOrientation(resolveDefault = false),
            ),
            onClickOrientation = viewModel::openOrientationModeSelectDialog,
            cropEnabled = cropEnabled,
            onClickCropBorder = {
                val enabled = viewModel.toggleCropBorders()
                menuToggleToast?.cancel()
                menuToggleToast = toast(if (enabled) MR.strings.on else MR.strings.off)
            },
            onClickSettings = viewModel::openSettingsDialog,
            // p40 翻译中（含流式）底栏「译」也高亮，点它=取消。
            translateActive = viewModel.translationState.collectAsState().value.let {
                it is ReaderViewModel.PageTranslationState.Showing ||
                    it is ReaderViewModel.PageTranslationState.Translating
            },
            onClickTranslate = viewModel::toggleTranslateCurrentPage,

            // 悬浮快调入口已移除：亮度在正规阅读设置的「滤镜」页，背景主题/全屏在「常规」页，
            // 上一章/下一章走阅读器既有的章节导航器，无需再在页面边缘放悬浮按钮。
            showQuickSettings = false,
            onBrightnessChange = {},
            onToggleFullscreen = {},
            onThemeChange = {},
        )
    }

    /**
     * Sets the visibility of the menu according to [visible].
     */
    private fun setMenuVisibility(visible: Boolean) {
        viewModel.showMenus(visible)
        // 系统栏显隐与顶/底栏动画同步：立即切换，不再延后 200ms。
        // 顶栏顶部 inset 已用 statusBarsIgnoringVisibility 固定，系统栏
        // 显隐变化不会改变顶栏高度、触发整页重排。
        applySystemBarsVisibility(visible)
    }

    private fun applySystemBarsVisibility(visible: Boolean) {
        if (visible) {
            windowInsetsController.show(WindowInsetsCompat.Type.systemBars())
        } else if (readerPreferences.fullscreen.get()) {
            windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    /**
     * Called from the presenter when a manga is ready. Used to instantiate the appropriate viewer.
     */
    private var lastViewerReadingMode: Int? = null
    private var lastViewerOrientation: Int? = null

    private fun updateViewer() {
        val prevViewer = viewer
        val readingMode = viewModel.getMangaReadingMode()
        val orientation = viewModel.getMangaOrientation()
        // 1.1：自动识别阅读模式 / 仅方向变化会再次更新 manga，导致重复 updateViewer；
        // 阅读模式未变时不重建 viewer，只在方向变化时更新屏幕方向。
        if (prevViewer != null && readingMode == lastViewerReadingMode) {
            if (orientation != lastViewerOrientation) {
                lastViewerOrientation = orientation
                setOrientation(orientation)
            }
            return
        }
        lastViewerReadingMode = readingMode
        lastViewerOrientation = orientation
        settingsViewModel.setViewerReadingMode(ReadingMode.fromPreference(readingMode))
        val newViewer = ReadingMode.toViewer(readingMode, this)

        setOrientation(orientation)

        // Destroy previous viewer if there was one
        prevViewer?.destroy()
        viewerFlow.value = newViewer

        if (prevViewer == null && readerPreferences.showReadingMode.get()) {
            showReadingModeToast(readingMode)
        }

        // 1.1：运行中切阅读模式时复用已有章节直接换壳，不再整屏重新加载与闪屏。
        // 1.2.2：保留当前首图状态——首次加载中自动识别阅读模式导致换壳时，
        // 遮罩不能提前结束，否则又会出现全屏「花信」→ 页面「花信」两段加载。
        val existingChapters = viewModel.state.value.viewerChapters
        if (existingChapters != null) {
            newViewer.setChapters(existingChapters)
        } else {
            firstImageReady = false
            isLoadingViewer = true
        }
    }

    /** 由页面 View 在首图解码完成或加载失败时调用，结束首图「花信」遮罩。 */
    fun notifyPageImageReady() {
        firstImageReady = true
    }

    private fun navigateUp() {
        if (isTaskRoot) {
            openMangaScreen()
            finish()
        } else {
            onBackPressedDispatcher.onBackPressed()
        }
    }

    private fun openMangaScreen() {
        viewModel.manga?.id?.let { id ->
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    action = Constants.SHORTCUT_MANGA
                    putExtra(Constants.MANGA_EXTRA, id)
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                },
            )
        }
    }

    private fun openChapterInWebView() {
        val manga = viewModel.manga ?: return
        val source = viewModel.getSource() ?: return
        assistUrl?.let {
            val intent = WebViewActivity.newIntent(this@ReaderActivity, it, source.id, manga.title)
            startActivity(intent)
        }
    }

    private fun openChapterInBrowser() {
        assistUrl?.let {
            openInBrowser(it.toUri(), forceDefaultBrowser = false)
        }
    }

    private fun shareChapter() {
        assistUrl?.let {
            val intent = it.toUri().toShareIntent(this, type = "text/plain")
            startActivity(intent)
        }
    }

    private fun showReadingModeToast(mode: Int) {
        try {
            readingModeToast?.cancel()
            readingModeToast = toast(ReadingMode.fromPreference(mode).stringRes)
        } catch (_: ArrayIndexOutOfBoundsException) {
            logcat(LogPriority.ERROR) { "Unknown reading mode: $mode" }
        }
    }

    /**
     * Called from the presenter whenever a new [viewerChapters] have been set. It delegates the
     * method to the current viewer, but also set the subtitle on the toolbar, and
     * hides or disables the reader prev/next buttons if there's a prev or next chapter
     */
    private fun setChapters(viewerChapters: ViewerChapters) {
        isLoadingViewer = false
        viewer?.setChapters(viewerChapters)
        // 没有页面可显示时不会有首图回调，直接结束遮罩，避免卡在全屏「花信」。
        if (viewerChapters.currChapter.pages.isNullOrEmpty()) {
            firstImageReady = true
        }

        lifecycleScope.launch(Dispatchers.IO) {
            viewModel.getChapterUrl()?.let { url ->
                assistUrl = url
            }
        }
    }

    /**
     * Called from the presenter if the initial load couldn't load the pages of the chapter. In
     * this case the activity is closed and a toast is shown to the user.
     */
    private fun setInitialChapterError(error: Throwable) {
        logcat(LogPriority.ERROR, error)
        finish()
        toast(error.message)
    }

    /**
     * Moves the viewer to the given page [index]. It does nothing if the viewer is null or the
     * page is not found.
     */
    private fun moveToPageIndex(index: Int) {
        val viewer = this.viewer ?: return
        val currentChapter = viewModel.state.value.currentChapter ?: return
        val page = currentChapter.pages?.getOrNull(index) ?: return
        viewer.moveToPage(page)
    }

    /**
     * Tells the presenter to load the next chapter and mark it as active. The progress dialog
     * should be automatically shown.
     */
    private fun loadNextChapter() {
        lifecycleScope.launch {
            viewModel.loadNextChapter()
            moveToPageIndex(0)
        }
    }

    /**
     * Tells the presenter to load the previous chapter and mark it as active. The progress dialog
     * should be automatically shown.
     */
    private fun loadPreviousChapter() {
        lifecycleScope.launch {
            viewModel.loadPreviousChapter()
            moveToPageIndex(0)
        }
    }

    /**
     * Called from the viewer whenever a [page] is marked as active. It updates the values of the
     * bottom menu and delegates the change to the presenter.
     */
    fun onPageSelected(page: ReaderPage) {
        viewModel.onPageSelected(page)
    }

    /**
     * Called from the viewer whenever a [page] is long clicked. A bottom sheet with a list of
     * actions to perform is shown.
     */
    fun onPageLongTap(page: ReaderPage) {
        viewModel.openPageDialog(page)
    }

    /**
     * Called from the viewer when the given [chapter] should be preloaded. It should be called when
     * the viewer is reaching the beginning or end of a chapter or the transition page is active.
     */
    fun requestPreloadChapter(chapter: ReaderChapter) {
        lifecycleScope.launch(Dispatchers.IO) { viewModel.preload(chapter) }
    }

    /**
     * Called from the viewer to toggle the visibility of the menu. It's implemented on the
     * viewer because each one implements its own touch and key events.
     */
    fun toggleMenu() {
        // p38 操作日志：菜单显隐来源定位，区分点按穿透
        // 与用户主动点中心唤出。
        viewModel.logReaderUi(
            "菜单切换",
            "visible=${!viewModel.state.value.menuVisible}",
        )
        setMenuVisibility(!viewModel.state.value.menuVisible)
    }

    /**
     * Called from the viewer to show the menu.
     */
    fun showMenu() {
        if (!viewModel.state.value.menuVisible) {
            setMenuVisibility(true)
        }
    }

    /**
     * Called from the viewer to hide the menu.
     */
    fun hideMenu() {
        if (viewModel.state.value.menuVisible) {
            setMenuVisibility(false)
        }
    }

    /**
     * Called from the presenter when a page is ready to be shared. It shows Android's default
     * sharing tool.
     */
    private fun onShareImageResult(uri: Uri, page: ReaderPage) {
        val manga = viewModel.manga ?: return
        val chapter = page.chapter.chapter

        val intent = uri.toShareIntent(
            context = applicationContext,
            message = stringResource(MR.strings.share_page_info, manga.title, chapter.name, page.number),
        )
        startActivity(intent)
    }

    private fun onCopyImageResult(uri: Uri) {
        val clipboardManager = applicationContext.getSystemService<ClipboardManager>() ?: return
        val clipData = ClipData.newUri(applicationContext.contentResolver, "", uri)
        clipboardManager.setPrimaryClip(clipData)
    }

    /**
     * Called from the presenter when a page is saved or fails. It shows a message or logs the
     * event depending on the [result].
     */
    private fun onSaveImageResult(result: ReaderViewModel.SaveImageResult) {
        when (result) {
            is ReaderViewModel.SaveImageResult.Success -> {
                toast(MR.strings.picture_saved)
            }
            is ReaderViewModel.SaveImageResult.Error -> {
                logcat(LogPriority.ERROR, result.error)
            }
        }
    }

    /**
     * Called from the presenter when a page is set as cover or fails. It shows a different message
     * depending on the [result].
     */
    private fun onSetAsCoverResult(result: ReaderViewModel.SetAsCoverResult) {
        toast(
            when (result) {
                Success -> MR.strings.cover_updated
                AddToLibraryFirst -> MR.strings.notification_first_add_to_library
                Error -> MR.strings.notification_cover_update_failed
            },
        )
    }

    /**
     * Forces the user preferred [orientation] on the activity.
     */
    private fun setOrientation(orientation: Int) {
        // V4.4: 开启横幅适配竖屏时，用户方向为竖屏/自由类则强制锁定竖屏，
        // 避免横图旋转 90° 后随设备方向再次翻转
        if (viewModel.readerPreferences.autoAdaptWidePagesToPortrait.get()) {
            val current = ReaderOrientation.fromPreference(orientation)
            if (current == ReaderOrientation.DEFAULT ||
                current == ReaderOrientation.FREE ||
                current == ReaderOrientation.LOCKED_PORTRAIT ||
                current == ReaderOrientation.REVERSE_PORTRAIT
            ) {
                if (requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) {
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
                return
            }
        }
        val newOrientation = ReaderOrientation.fromPreference(orientation)
        if (newOrientation.flag != requestedOrientation) {
            requestedOrientation = newOrientation.flag
        }
    }

    /**
     * Sets the brightness of the screen. Range is [-75, 100].
     * From -75 to -1 the minimum brightness is used, and the overlay darkens further.
     * From 1 to 100 it sets that value as brightness.
     * 0 sets system brightness.
     */
    private fun setWindowBrightness(value: Int) {
        // Calculate and set reader brightness.
        val readerBrightness = when {
            value > 0 -> {
                value / 100f
            }
            value < 0 -> {
                0.01f
            }
            else -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        window.attributes = window.attributes.apply { screenBrightness = readerBrightness }
    }
}

private fun viewerColorFilter(grayscale: Boolean, invertedColors: Boolean): ColorFilter? {
    if (!grayscale && !invertedColors) return null
    val matrix = ColorMatrix()
    if (invertedColors) {
        matrix *= ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
    }
    if (grayscale) {
        matrix *= ColorMatrix().apply { setToSaturation(0f) }
    }
    return ColorFilter.colorMatrix(matrix)
}
