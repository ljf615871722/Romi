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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import eu.kanade.presentation.theme.RomiTokens
import eu.kanade.tachiyomi.ui.home.glassTopBar
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowBack
import mihon.icons.materialsymbols.rounded.Search
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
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
    val backDescription = stringResource(MR.strings.action_bar_up_description)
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
            .padding(horizontal = RomiTokens.Spacing.Large)
            .padding(top = RomiTokens.Spacing.Large, bottom = RomiTokens.Spacing.Small),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 4.7.71：返回点击区 40dp -> 48dp（触控下限），补齐 role/说明语义。
            Box(
                modifier = Modifier
                    .size(RomiTokens.Sizing.TopBarAction)
                    .clip(RomiTokens.Radius.PillShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(
                        width = RomiTokens.Border.Hairline,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = RomiTokens.Radius.PillShape,
                    )
                    .clickable(role = Role.Button, onClick = navigateUp)
                    .semantics {
                        contentDescription = backDescription
                        role = Role.Button
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MaterialSymbols.AutoMirroredRounded.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(RomiTokens.Sizing.IconMedium),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = title,
                modifier = Modifier.padding(start = RomiTokens.Spacing.Large),
                // 4.7.71：标题统一走 headlineSmall 字阶（28/34 Bold）
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Row(
            modifier = Modifier
                .padding(top = RomiTokens.Spacing.Large)
                .fillMaxWidth()
                .height(RomiTokens.Sizing.TopBarAction)
                // 4.7.71：圆角/描边/间距全部走 token
                .clip(RomiTokens.Radius.CardShape)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(
                    width = RomiTokens.Border.Hairline,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RomiTokens.Radius.CardShape,
                )
                .clickable(role = Role.Button, onClick = onSearchClick)
                .padding(horizontal = RomiTokens.Spacing.Large),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RomiTokens.Spacing.Medium),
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
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.secondaryItemAlpha(),
            )
        }
    }
}
