package eu.kanade.presentation.more

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import eu.kanade.presentation.components.FengmanDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.manga.components.MarkdownRender
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import eu.kanade.tachiyomi.ui.more.NewUpdateScreenModel
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.OpenInNew
import mihon.icons.materialsymbols.rounded.UpdateDisabled
import mihon.icons.materialsymbols.rounded.Verified
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun NewUpdateScreen(
    versionName: String,
    changelogInfo: String,
    stage: NewUpdateScreenModel.Stage,
    downloadProgress: () -> Int,
    onOpenInBrowser: () -> Unit,
    onAcceptUpdate: () -> Unit,
    onRejectUpdate: () -> Unit,
    onSkipUpdate: () -> Unit,
) {
    var showSkipDialog by remember { mutableStateOf(false) }
    if (showSkipDialog) {
        val dismiss = { showSkipDialog = false }
        FengmanDialog(
            onDismissRequest = dismiss,
            title = { Text(text = stringResource(MR.strings.update_check_skip_title, versionName)) },
            text = { Text(text = stringResource(MR.strings.update_check_skip_message)) },
            dismissButton = {
                TextButton(onClick = dismiss) {
                    Text(text = stringResource(MR.strings.action_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        dismiss()
                        onSkipUpdate()
                    },
                ) {
                    Text(text = stringResource(MR.strings.action_ok))
                }
            },
        )
    }

    Scaffold(
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(
                        horizontal = MaterialTheme.padding.large,
                        vertical = MaterialTheme.padding.medium,
                    ),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(
                    MaterialTheme.padding.small,
                ),
            ) {
                Button(
                    onClick = onAcceptUpdate,
                    enabled = stage != NewUpdateScreenModel.Stage.Downloading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = when (stage) {
                            NewUpdateScreenModel.Stage.Available -> stringResource(MR.strings.update_check_confirm)
                            NewUpdateScreenModel.Stage.Downloading -> stringResource(
                                MR.strings.downloading_with_progress,
                                downloadProgress(),
                            )
                            NewUpdateScreenModel.Stage.Downloaded -> stringResource(MR.strings.action_install)
                            NewUpdateScreenModel.Stage.Failed -> stringResource(MR.strings.action_retry)
                        },
                    )
                }
                OutlinedButton(
                    onClick = onRejectUpdate,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(MR.strings.action_not_now))
                }
                TextButton(
                    onClick = { showSkipDialog = true },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.UpdateDisabled,
                        contentDescription = stringResource(MR.strings.update_check_skip),
                    )
                    Spacer(modifier = Modifier.width(MaterialTheme.padding.extraSmall))
                    Text(text = stringResource(MR.strings.update_check_skip))
                }
            }
        },
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(contentPadding),
        ) {
            // 枫漫品牌化头图：渐变背景 + 圆形勾选徽标。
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
                    .padding(
                        horizontal = MaterialTheme.padding.large,
                        vertical = MaterialTheme.padding.extraLarge,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.size(72.dp),
                ) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Verified,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(20.dp),
                    )
                }
                Spacer(modifier = Modifier.height(MaterialTheme.padding.medium))
                Text(
                    text = stringResource(MR.strings.update_check_notification_update_available),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(MaterialTheme.padding.extraSmall))
                Text(
                    text = versionName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MaterialTheme.padding.large, vertical = MaterialTheme.padding.medium),
            ) {
                MarkdownRender(
                    content = changelogInfo,
                    flavour = remember { GFMFlavourDescriptor() },
                )

                TextButton(
                    onClick = onOpenInBrowser,
                    modifier = Modifier.padding(top = MaterialTheme.padding.small),
                ) {
                    Text(text = stringResource(MR.strings.update_check_open))
                    Spacer(modifier = Modifier.width(MaterialTheme.padding.extraSmall))
                    Icon(imageVector = MaterialSymbols.AutoMirroredRounded.OpenInNew, contentDescription = null)
                }
            }
        }
    }
}

@PreviewLightDark
@Composable
private fun NewUpdateScreenPreview() {
    TachiyomiPreviewTheme {
        NewUpdateScreen(
            versionName = "v0.99.9",
            changelogInfo = """
                ## Yay
                Foobar

                ### More info
                - Hello
                - World
            """.trimIndent(),
            stage = NewUpdateScreenModel.Stage.Available,
            downloadProgress = { 0 },
            onOpenInBrowser = {},
            onAcceptUpdate = {},
            onRejectUpdate = {},
            onSkipUpdate = {},
        )
    }
}
