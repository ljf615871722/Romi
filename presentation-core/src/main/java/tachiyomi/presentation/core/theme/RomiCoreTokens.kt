package tachiyomi.presentation.core.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * 岚漫设计系统在 presentation-core 模块的只读子集：仅放底层组件
 * 需要的间距 / 形状 / 描边，供 app 模块的 RomiTokens 委托，避免
 * presentation-core 反向依赖 app。
 */
object RomiCoreTokens {
    object Spacing {
        val ExtraSmall = 4.dp
        val Small = 8.dp
        val Medium = 12.dp
        val Large = 16.dp
        val ExtraLarge = 24.dp
        val Huge = 32.dp
    }

    object Radius {
        val Label = 8.dp
        val Input = 12.dp
        val Cover = 12.dp
        val Card = 16.dp
        val Dialog = 28.dp

        val CardShape = RoundedCornerShape(Card)
        val CoverShape = RoundedCornerShape(Cover)
        val DialogShape = RoundedCornerShape(Dialog)
        val PillShape = RoundedCornerShape(percent = 50)
        val CircleShape: Shape = androidx.compose.foundation.shape.CircleShape
    }

    object Border {
        val Hairline = 0.5.dp
        val Thin = 1.dp
        const val OutlineAlpha = 0.5f
    }

    /** 动效三档（与 app 模块 RomiTokens.Motion 同值）。 */
    object Motion {
        const val InstantMs = 120
        const val StandardMs = 200
        const val EmphasizedMs = 300
        const val LoadingCycleMs = 1440
    }

    /** 品牌色底层副本，仅供 presentation-core 组件使用，避免硬编码色值。 */
    object Brand {
        val PureWhite = Color(0xFFFFFFFF)
        val MistRose = Color(0xFFEFA9AB)
        val MistPink = Color(0xFFF7DEDC)
    }
}
