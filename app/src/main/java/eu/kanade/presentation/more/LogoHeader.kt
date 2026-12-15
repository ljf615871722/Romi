package eu.kanade.presentation.more

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.FengmanTokens
import eu.kanade.tachiyomi.R

/**
 * 枫漫品牌头：渐变圆标 + 「枫漫 FENGMAN」品牌行 + 一句 slogan，
 * 替代原 Mihon 的 ic_mihon + HorizontalDivider。
 * 公开签名保持不变，调用方零改动。
 */
@Composable
fun LogoHeader(
    iconPadding: PaddingValues = PaddingValues(),
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.colorScheme.background,
                    ),
                ),
            )
            .padding(top = 24.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Fork: 圆标换成 v3 折角 F（开屏同款矢量），深浅两套底色都适配。
        // F 本身是米白，只在深底上才看得清：浅色用品牌近黑 #14131A（和启动图标一致），
        // 深色用 surfaceVariant；再描一圈 outlineVariant，免得深色下圆盘融进背景。
        // 深浅按当前配色的 background 亮度判断，跟 App 的主题设置走，不跟系统。
        val isLight = MaterialTheme.colorScheme.background.luminance() > 0.5f
        Box(
            modifier = Modifier
                .padding(iconPadding)
                .size(64.dp)
                .clip(CircleShape)
                .background(
                    if (isLight) {
                        FengmanTokens.BrandInk
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                )
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_fengman_splash),
                contentDescription = null,
                // 不传 tint，保留矢量自带的米白 F + 紫蓝折角。
                tint = Color.Unspecified,
                modifier = Modifier.size(56.dp),
            )
        }
        Text(
            text = "枫漫  FENGMAN",
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            text = "喜欢的漫画，从这里开始。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
