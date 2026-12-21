package eu.kanade.presentation.library.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.category.visualName
import eu.kanade.presentation.theme.RomiTokens
import tachiyomi.domain.category.model.Category
import tachiyomi.presentation.core.components.material.TabText

@Composable
internal fun LibraryTabs(
    categories: List<Category>,
    pagerState: PagerState,
    getItemCountForCategory: (Category) -> Int?,
    onTabItemClick: (Int) -> Unit,
    // Fork (personal use, V2): Boss has dozens of categories and finding one
    // by swiping the tab row sideways takes forever. This opens the
    // "全部分组" jump dialog instead.
    onShowAllCategories: () -> Unit,
) {
    val currentPageIndex = pagerState.currentPage.coerceAtMost(categories.lastIndex)
    val listState = rememberLazyListState()

    // Keep the selected tab in view as the pager page changes (replaces the
    // auto-scroll that PrimaryScrollableTabRow used to provide for free).
    LaunchedEffect(currentPageIndex) {
        if (currentPageIndex in 0 until categories.size) {
            listState.animateScrollToItem(currentPageIndex)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Fork V3.6: PrimaryScrollableTabRow composed and measured EVERY tab on
        // each scroll, which janks badly with dozens of author-named categories.
        // A LazyRow only composes visible tabs, so swiping the strip stays smooth
        // even with a large number of groups. Visuals (label, count badge,
        // selected colour + underline indicator) are kept identical.
        LazyRow(
            state = listState,
            modifier = Modifier.weight(1f),
        ) {
            itemsIndexed(categories) { index, category ->
                val selected = currentPageIndex == index
                val contentColor = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
                Column(
                    modifier = Modifier
                        .clickable(
                            interactionSource = null,
                            indication = null,
                        ) { onTabItemClick(index) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CompositionLocalProvider(LocalContentColor provides contentColor) {
                        TabText(
                            text = category.visualName,
                            badgeCount = getItemCountForCategory(category),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.Transparent
                                },
                            ),
                    )
                }
            }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .defaultMinSize(
                    minWidth = RomiTokens.Sizing.TouchTargetMin,
                    minHeight = RomiTokens.Sizing.TouchTargetMin,
                )
                .clip(RomiTokens.Radius.PillShape)
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClick = onShowAllCategories,
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                text = "全部分组",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
