package eu.kanade.presentation.theme

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.ui.home.RomiGlassPerformance
import tachiyomi.presentation.core.util.collectAsState
import eu.kanade.domain.ui.model.AppTheme
import eu.kanade.presentation.theme.colorscheme.BaseColorScheme
import eu.kanade.presentation.theme.colorscheme.GreenAppleColorScheme
import eu.kanade.presentation.theme.colorscheme.MonetColorScheme
import eu.kanade.presentation.theme.colorscheme.MonochromeColorScheme
import eu.kanade.presentation.theme.colorscheme.StrawberryColorScheme
import eu.kanade.presentation.theme.colorscheme.TachiyomiColorScheme
import eu.kanade.presentation.theme.colorscheme.TealTurqoiseColorScheme
import eu.kanade.presentation.theme.colorscheme.TidalWaveColorScheme
import eu.kanade.presentation.theme.colorscheme.YinYangColorScheme
import eu.kanade.presentation.theme.colorscheme.YotsubaColorScheme
import mihon.app.di.appGraph

@Composable
fun TachiyomiTheme(
    appTheme: AppTheme? = null,
    amoled: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val uiPreferences = remember { context.appGraph.uiPreferences }
    // 4.7.75：省电模式 / 低内存设备自动降低玻璃，无需用户手动开关。
    val isLowRam = remember(context) {
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
    }
    var powerSaveMode by remember(context) {
        mutableStateOf(
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true,
        )
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                powerSaveMode = (ctx?.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                    ?.isPowerSaveMode == true
            }
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        onDispose { context.unregisterReceiver(receiver) }
    }
    // 4.7.71：主题偏好改为可观察状态，切主题就地重组（不再重建 Activity）。
    BaseTachiyomiTheme(
        appTheme = appTheme ?: uiPreferences.appTheme.collectAsState().value,
        isAmoled = amoled ?: uiPreferences.themeDarkAmoled.collectAsState().value,
        reduceGlassEffects = uiPreferences.reduceGlassEffects.collectAsState().value ||
            isLowRam || powerSaveMode,
        content = content,
    )
}

@Composable
fun TachiyomiPreviewTheme(
    appTheme: AppTheme = AppTheme.DEFAULT,
    isAmoled: Boolean = false,
    content: @Composable () -> Unit,
) = BaseTachiyomiTheme(appTheme, isAmoled, false, content)

@Composable
private fun BaseTachiyomiTheme(
    appTheme: AppTheme,
    isAmoled: Boolean,
    reduceGlassEffects: Boolean,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    // 4.7.73：性能开关同步到全局玻璃降级开关。
    SideEffect { RomiGlassPerformance.reduceEffects = reduceGlassEffects }
    val targetColorScheme = remember(appTheme, isDark, isAmoled) {
        getThemeColorScheme(
            context = context,
            appTheme = appTheme,
            isDark = isDark,
            isAmoled = isAmoled,
        )
    }
    // 4.7.75：系统暗色切换过渡定制——跟随系统明暗时给 420ms 更柔渐变，
    // 手动换主题/纯黑仍 300ms（RomiTokens.Motion.EmphasizedMs）。
    val transitionHolder = remember { ThemeTransitionHolder(isDark, appTheme) }
    if (transitionHolder.isDark != isDark) {
        transitionHolder.isDark = isDark
        transitionHolder.durationMs = RomiTokens.Motion.SystemDarkMs
    } else if (transitionHolder.appTheme != appTheme) {
        transitionHolder.appTheme = appTheme
        transitionHolder.durationMs = RomiTokens.Motion.EmphasizedMs
    }
    // 4.7.73：主题/纯黑切换时 300ms 颜色过渡，避免整屏瞬间跳色。
    val colorScheme = animateRomiColorScheme(targetColorScheme, transitionHolder.durationMs)
    // 岚漫规范 v1 §5：全局轻雾玫瑰按压反馈，替代 Foundation/Material 默认灰 ripple。
    val pressColor = colorScheme.primary.copy(alpha = RomiTokens.PressAlpha)
    val indication = remember(pressColor) { RosePressIndication(pressColor) }
    val rippleConfiguration = remember(pressColor) { RippleConfiguration(color = pressColor) }
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.standard(),
        // Fork V4: inject modern shape + type scale (stock M3 defaults felt dated).
        shapes = AppShapes,
        typography = AppTypography,
    ) {
        CompositionLocalProvider(
            LocalIndication provides indication,
            LocalRippleConfiguration provides rippleConfiguration,
        ) {
            content()
        }
    }
}

private class ThemeTransitionHolder(
    var isDark: Boolean,
    var appTheme: AppTheme,
    var durationMs: Int = RomiTokens.Motion.EmphasizedMs,
)

@Composable
private fun animateRomiColorScheme(target: ColorScheme, durationMs: Int): ColorScheme {
    val spec = tween<Color>(durationMillis = durationMs)
    val primary by animateColorAsState(target.primary, spec, label = "theme_primary")
    val onPrimary by animateColorAsState(target.onPrimary, spec, label = "theme_onPrimary")
    val primaryContainer by animateColorAsState(target.primaryContainer, spec, label = "theme_primaryContainer")
    val onPrimaryContainer by animateColorAsState(target.onPrimaryContainer, spec, label = "theme_onPrimaryContainer")
    val inversePrimary by animateColorAsState(target.inversePrimary, spec, label = "theme_inversePrimary")
    val secondary by animateColorAsState(target.secondary, spec, label = "theme_secondary")
    val onSecondary by animateColorAsState(target.onSecondary, spec, label = "theme_onSecondary")
    val secondaryContainer by animateColorAsState(target.secondaryContainer, spec, label = "theme_secondaryContainer")
    val onSecondaryContainer by animateColorAsState(target.onSecondaryContainer, spec, label = "theme_onSecondaryContainer")
    val tertiary by animateColorAsState(target.tertiary, spec, label = "theme_tertiary")
    val onTertiary by animateColorAsState(target.onTertiary, spec, label = "theme_onTertiary")
    val tertiaryContainer by animateColorAsState(target.tertiaryContainer, spec, label = "theme_tertiaryContainer")
    val onTertiaryContainer by animateColorAsState(target.onTertiaryContainer, spec, label = "theme_onTertiaryContainer")
    val background by animateColorAsState(target.background, spec, label = "theme_background")
    val onBackground by animateColorAsState(target.onBackground, spec, label = "theme_onBackground")
    val surface by animateColorAsState(target.surface, spec, label = "theme_surface")
    val onSurface by animateColorAsState(target.onSurface, spec, label = "theme_onSurface")
    val surfaceVariant by animateColorAsState(target.surfaceVariant, spec, label = "theme_surfaceVariant")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, spec, label = "theme_onSurfaceVariant")
    val surfaceTint by animateColorAsState(target.surfaceTint, spec, label = "theme_surfaceTint")
    val inverseSurface by animateColorAsState(target.inverseSurface, spec, label = "theme_inverseSurface")
    val inverseOnSurface by animateColorAsState(target.inverseOnSurface, spec, label = "theme_inverseOnSurface")
    val error by animateColorAsState(target.error, spec, label = "theme_error")
    val onError by animateColorAsState(target.onError, spec, label = "theme_onError")
    val errorContainer by animateColorAsState(target.errorContainer, spec, label = "theme_errorContainer")
    val onErrorContainer by animateColorAsState(target.onErrorContainer, spec, label = "theme_onErrorContainer")
    val outline by animateColorAsState(target.outline, spec, label = "theme_outline")
    val outlineVariant by animateColorAsState(target.outlineVariant, spec, label = "theme_outlineVariant")
    val scrim by animateColorAsState(target.scrim, spec, label = "theme_scrim")
    val surfaceBright by animateColorAsState(target.surfaceBright, spec, label = "theme_surfaceBright")
    val surfaceContainer by animateColorAsState(target.surfaceContainer, spec, label = "theme_surfaceContainer")
    val surfaceContainerHigh by animateColorAsState(target.surfaceContainerHigh, spec, label = "theme_surfaceContainerHigh")
    val surfaceContainerHighest by animateColorAsState(target.surfaceContainerHighest, spec, label = "theme_surfaceContainerHighest")
    val surfaceContainerLow by animateColorAsState(target.surfaceContainerLow, spec, label = "theme_surfaceContainerLow")
    val surfaceContainerLowest by animateColorAsState(target.surfaceContainerLowest, spec, label = "theme_surfaceContainerLowest")
    val surfaceDim by animateColorAsState(target.surfaceDim, spec, label = "theme_surfaceDim")
    return target.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        inversePrimary = inversePrimary,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = onTertiary,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        surfaceTint = surfaceTint,
        inverseSurface = inverseSurface,
        inverseOnSurface = inverseOnSurface,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer,
        outline = outline,
        outlineVariant = outlineVariant,
        scrim = scrim,
        surfaceBright = surfaceBright,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceDim = surfaceDim,
    )
}

private fun getThemeColorScheme(
    context: Context,
    appTheme: AppTheme,
    isDark: Boolean,
    isAmoled: Boolean,
): ColorScheme {
    val colorScheme = if (appTheme == AppTheme.MONET) {
        MonetColorScheme(context)
    } else {
        colorSchemes.getOrDefault(appTheme, TachiyomiColorScheme)
    }
    return colorScheme.getColorScheme(
        isDark = isDark,
        isAmoled = isAmoled,
        overrideDarkSurfaceContainers = appTheme != AppTheme.MONET,
    )
}

// 旧紫/蓝紫/热粉主题（LAVENDER / CATPPUCCIN / MIDNIGHT_DUSK / NORD /
// TAKO / TOKYONIGHT）已退役，不再映射色板，残留旧值一律回落默认雾玫瑰。
private val colorSchemes: Map<AppTheme, BaseColorScheme> = mapOf(
    AppTheme.DEFAULT to TachiyomiColorScheme,
    AppTheme.GREEN_APPLE to GreenAppleColorScheme,
    AppTheme.STRAWBERRY_DAIQUIRI to StrawberryColorScheme,
    AppTheme.TEALTURQUOISE to TealTurqoiseColorScheme,
    AppTheme.TIDAL_WAVE to TidalWaveColorScheme,
    AppTheme.YINYANG to YinYangColorScheme,
    AppTheme.YOTSUBA to YotsubaColorScheme,
    AppTheme.MONOCHROME to MonochromeColorScheme,
)
