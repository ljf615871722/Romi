package eu.kanade.presentation.more.settings

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.components.FengmanSecondaryPage

@Composable
fun PreferenceScaffold(
    titleRes: StringResource,
    actions: @Composable RowScope.() -> Unit = {},
    onBackPressed: (() -> Unit)? = null,
    itemsProvider: @Composable () -> List<Preference>,
) {
    // 枫漫设计系统 v2：设置子页统一走二级页壳层（玻璃顶栏 + Haze 采样源）。
    FengmanSecondaryPage(
        titleRes = titleRes,
        onNavigateUp = onBackPressed,
        actions = actions,
    ) { contentPadding ->
        PreferenceScreen(
            items = itemsProvider(),
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
        )
    }
}
