package eu.kanade.presentation.more.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.RomiTokens
import soup.compose.material.motion.animation.materialSharedAxisX
import soup.compose.material.motion.animation.rememberSlideDistance
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

private data class OnboardingUiStep(
    val name: String,
    val step: OnboardingStep,
)

/**
 * 岚漫 V4.1 设置向导。
 *
 * 保留原版四步逻辑（OnboardingScreen.kt:27-90），仅替换外层呈现：
 * - 去掉 InfoScreen 的「图标 + 标题 + 说明」老式布局
 * - 加 WelcomeHero 品牌化页头 + StepProgress 进度条
 * - 内容装进 surfaceContainerLow / shapes.large 的卡片
 * - 底部「上一步 / 下一步 / 开始使用」按钮栏
 */
@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    onRestoreBackup: () -> Unit,
) {
    val slideDistance = rememberSlideDistance()

    var currentStep by rememberSaveable { mutableIntStateOf(0) }
    val steps = remember {
        listOf(
            OnboardingUiStep("外观", ThemeStep()),
            OnboardingUiStep("存储位置", StorageStep()),
            OnboardingUiStep("权限设置", PermissionStep()),
            OnboardingUiStep("准备好了", GuidesStep(onRestoreBackup = onRestoreBackup)),
        )
    }
    val isLastStep = currentStep == steps.lastIndex
    val current = steps[currentStep]

    BackHandler(enabled = currentStep != 0) {
        currentStep--
    }

    Scaffold(
        bottomBar = {
            Column(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (currentStep > 0) {
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = { currentStep-- },
                        ) {
                            Text("上一步")
                        }
                        Spacer(Modifier.width(12.dp))
                    }
                    Button(
                        modifier = Modifier.weight(1f),
                        enabled = current.step.isComplete,
                        onClick = {
                            if (isLastStep) {
                                onComplete()
                            } else {
                                currentStep++
                            }
                        },
                    ) {
                        Text(
                            stringResource(
                                if (isLastStep) {
                                    MR.strings.onboarding_action_finish
                                } else {
                                    MR.strings.onboarding_action_next
                                },
                            ),
                        )
                    }
                }
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(paddingValues),
        ) {
            WelcomeHero(currentStep = currentStep, totalSteps = steps.size)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            ) {
                Text(
                    text = "第 ${currentStep + 1} / ${steps.size} 步 · ${current.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(MaterialTheme.padding.small))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RomiTokens.Radius.CardShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(vertical = 8.dp),
                ) {
                    AnimatedContent(
                        targetState = currentStep,
                        transitionSpec = {
                            materialSharedAxisX(
                                forward = targetState > initialState,
                                slideDistance = slideDistance,
                            )
                        },
                        label = "stepContent",
                    ) { index ->
                        steps[index].step.Content()
                    }
                }
            }
        }
    }
}
