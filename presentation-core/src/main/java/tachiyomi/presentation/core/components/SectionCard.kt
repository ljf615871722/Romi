package tachiyomi.presentation.core.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.icerock.moko.resources.StringResource
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * 岚漫风格分组卡：由原 Mihon 的 ElevatedCard 改为 surfaceContainerLow 平铺卡，
 * 采用 shapes.large 圆角 + 淡描边，去掉厚重投影，与设置/统计页的扁平风格一致。
 * 公开签名保持不变，调用方零改动。
 */
@Composable
fun LazyItemScope.SectionCard(
    titleRes: StringResource? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (titleRes != null) {
        Text(
            modifier = Modifier.padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.small,
            ),
            text = stringResource(titleRes),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleSmall,
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.small,
            ),
        shape = MaterialTheme.shapes.large,
        // Fork V4.7：磨砂卡片 — 表面改半透明（0.85），和书架封面卡片同款手绘磨砂，
        // 不用 Haze（卡片随内容滚动，每张卡跑模糊会成倍增加采样成本）。
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        ),
    ) {
        Column(
            // 顶部高光画在 Column 上（白 @ 0.10 向下淡出）：画在 Surface 自身的
            // modifier 上会被它自己的底色盖住；画在这里正好落在底色之上、内容之下。
            // clip 保住圆角，形状与描边不动。
            modifier = Modifier
                .padding(MaterialTheme.padding.medium)
                .clip(MaterialTheme.shapes.large)
                .drawBehind {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.10f),
                            0.35f to Color.Transparent,
                        ),
                    )
                },
        ) {
            content()
        }
    }
}
