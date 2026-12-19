package eu.kanade.presentation.more.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.CollectionsBookmark
import tachiyomi.presentation.core.components.material.padding

/**
 * 岚漫 Romi 品牌化向导页头（V4.1）。
 *
 * 替代原版 InfoScreen 的「居中小图标 + 标题」，改为
 * 顶部雾玫瑰渐变 Hero + 品牌行 + 欢迎文案 + 四段进度条。
 *
 * 字体/圆角取 AppDesignTokens.kt:19-38 的 AppShapes/AppTypography：
 * headlineSmall = 26sp/32 Bold，bodyLarge = 15sp/21。
 */
@Composable
internal fun WelcomeHero(currentStep: Int, totalSteps: Int) {
    val scheme = MaterialTheme.colorScheme
    // 渐变由主题色派生，浅色/深色都能自然过渡；不写死 hex。
    val heroBrush = Brush.linearGradient(
        listOf(
            scheme.primaryContainer.copy(alpha = 0.45f),
            scheme.surfaceVariant,
            scheme.background,
        ),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(heroBrush)
            .padding(horizontal = 24.dp)
            .padding(top = 16.dp, bottom = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                modifier = Modifier.size(32.dp),
                shape = CircleShape,
                color = scheme.primary.copy(alpha = 0.12f),
                contentColor = scheme.primary,
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.CollectionsBookmark,
                    contentDescription = null,
                    modifier = Modifier.padding(6.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "岚漫 ROMI",
                style = MaterialTheme.typography.titleSmall,
                color = scheme.primary,
            )
        }

        Spacer(Modifier.height(20.dp))
        Text(
            text = "欢迎来到岚漫",
            style = MaterialTheme.typography.headlineSmall,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "把喜欢的漫画，收进你的小房间。",
            style = MaterialTheme.typography.bodyLarge,
            color = scheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(MaterialTheme.padding.medium))
        StepProgress(currentStep = currentStep, totalSteps = totalSteps)
    }
}
