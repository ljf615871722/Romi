package eu.kanade.presentation.more.settings.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import eu.kanade.tachiyomi.ui.home.glassTopBar
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowBack
import mihon.icons.materialsymbols.rounded.Search
import tachiyomi.presentation.core.util.secondaryItemAlpha

/**
 * 岚漫 V4.1：设置页大标题头部。
 *
 * 保留原有结构：返回按钮 + 大标题 + 搜索入口。
 * 视觉改为品牌规范：26sp Bold 标题、16dp 圆角平铺卡 + 淡描边、无投影、
 * 主色强调搜索图标，颜色全部取自 MaterialTheme.colorScheme。
 */
@Composable
fun BiliPaiSettingsHeader(
    title: String,
    navigateUp: () -> Unit,
    onSearchClick: () -> Unit,
    searchPlaceholder: String,
    modifier: Modifier = Modifier,
    // Fork V4.7: optional glass header. When provided, the header blurs the
    // settings list scrolling underneath it (same glassTopBar recipe as AppBar);
    // null keeps the V4.1 opaque surfaceContainerLow header.
    hazeState: HazeState? = null,
) {
    // Fork: 顶栏整块铺实色（surfaceContainerLow），和 V4.1 的 AppBar 同款。
    // 之前头部完全透明，列表上滑时会从标题和搜索框后面透出来，
    // 看着像搜索框和菜单重叠。实色盖住后滑上去的内容就看不见了。
    // V4.7：有 hazeState 时改走玻璃（模糊 + 表面 tint + 可读性遮罩），
    // 同样盖得住上滑内容；无 state 时保持实色不变。
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (hazeState != null) {
                    Modifier.glassTopBar(hazeState, tint = MaterialTheme.colorScheme.surfaceContainerLow)
                } else {
                    Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)
                },
            )
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(top = 16.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    // 岚漫 V4.1：去掉投影，改用平铺圆角卡 + 淡描边
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(12.dp),
                    )
                    .clickable(onClick = navigateUp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MaterialSymbols.AutoMirroredRounded.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = title,
                modifier = Modifier.padding(start = 16.dp),
                // 岚漫 V4.1：标题 26sp Bold
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Row(
            modifier = Modifier
                .padding(top = 16.dp)
                .fillMaxWidth()
                .height(48.dp)
                // 岚漫 V4.1：16dp 圆角搜索卡 + 淡描边，替代原先的胶囊 + 高底
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(16.dp),
                )
                .clickable(onClick = onSearchClick)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = MaterialSymbols.Rounded.Search,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                // 岚漫 V4.1：搜索图标用品牌主色
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = searchPlaceholder,
                // 岚漫 V4.1：占位文案用 bodyLarge 15sp
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.secondaryItemAlpha(),
            )
        }
    }
}
