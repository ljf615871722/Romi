package eu.kanade.tachiyomi.ui.stats

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.FengmanSecondaryPage
import eu.kanade.presentation.more.stats.StatsScreenContent
import eu.kanade.presentation.more.stats.StatsScreenState
import mihon.core.navigation.LocalNavigator
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen

@Composable
fun StatsScreen() {
    val navigator = LocalNavigator.current

    val viewModel = metroViewModel<StatsViewModel>()
    val state by viewModel.state.collectAsState()

    // 枫漫设计系统 v2：二级页壳层统一处理玻璃顶栏 + Haze 采样源。
    FengmanSecondaryPage(
        titleRes = MR.strings.label_stats,
        onNavigateUp = navigator::pop,
    ) { paddingValues ->
        if (state is StatsScreenState.Loading) {
            LoadingScreen()
            return@FengmanSecondaryPage
        }

        StatsScreenContent(
            state = state as StatsScreenState.Success,
            paddingValues = paddingValues,
        )
    }
}
