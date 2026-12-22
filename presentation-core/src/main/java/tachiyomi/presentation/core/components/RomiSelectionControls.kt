package tachiyomi.presentation.core.components

import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

private const val DisabledContentAlpha = 0.38f
private const val DisabledContainerAlpha = 0.12f

/**
 * 岚漫统一开关：选中态用雾玫瑰主色，外观与交互、无障碍语义沿用 Material3。
 *
 * [onCheckedChange] 为 null 时仅展示状态，由可点击的父容器负责交互。
 */
@Composable
fun RomiSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = scheme.onPrimary,
            checkedTrackColor = scheme.primary,
            checkedBorderColor = scheme.primary,
            uncheckedThumbColor = scheme.outline,
            uncheckedTrackColor = scheme.surfaceVariant,
            uncheckedBorderColor = scheme.outline,
            disabledCheckedThumbColor = scheme.onSurface.copy(alpha = DisabledContentAlpha),
            disabledCheckedTrackColor = scheme.onSurface.copy(alpha = DisabledContainerAlpha),
            disabledCheckedBorderColor = scheme.outlineVariant.copy(alpha = DisabledContainerAlpha),
            disabledUncheckedThumbColor = scheme.onSurface.copy(alpha = DisabledContentAlpha),
            disabledUncheckedTrackColor = scheme.surfaceVariant.copy(alpha = DisabledContainerAlpha),
            disabledUncheckedBorderColor = scheme.outlineVariant.copy(alpha = DisabledContainerAlpha),
        ),
    )
}

/**
 * 岚漫统一复选框：选中填充用雾玫瑰主色，外观与交互、无障碍语义沿用 Material3。
 *
 * [onCheckedChange] 为 null 时仅展示状态，由可点击的父容器负责交互。
 */
@Composable
fun RomiCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Checkbox(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = CheckboxDefaults.colors(
            checkedColor = scheme.primary,
            uncheckedColor = scheme.outline,
            checkmarkColor = scheme.onPrimary,
            disabledCheckedColor = scheme.onSurface.copy(alpha = DisabledContentAlpha),
            disabledUncheckedColor = scheme.outline.copy(alpha = DisabledContentAlpha),
        ),
    )
}

/**
 * 岚漫统一单选框：选中圆环用雾玫瑰主色，外观与交互、无障碍语义沿用 Material3。
 *
 * [onClick] 为 null 时仅展示状态，由可选择的父容器负责交互。
 */
@Composable
fun RomiRadioButton(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    RadioButton(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = RadioButtonDefaults.colors(
            selectedColor = scheme.primary,
            unselectedColor = scheme.outline,
            disabledSelectedColor = scheme.onSurface.copy(alpha = DisabledContentAlpha),
            disabledUnselectedColor = scheme.outline.copy(alpha = DisabledContentAlpha),
        ),
    )
}
