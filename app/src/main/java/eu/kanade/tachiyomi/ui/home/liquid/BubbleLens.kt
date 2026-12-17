/*
 * 底栏指示器玻璃气泡：静止常驻微弱折射 + 边缘 7-tap 光谱色散。
 *
 * 思路与着色器来自仓内 LiquidLens.kt（compose-miuix-ui/miuix 的
 * LiquidLens，Apache-2.0，经 BiliPai 移植），改成 Kyant backdrop 2.0.2
 * 的 BackdropEffectScope（runtimeShaderEffect）接线，直接挂在现有
 * 指示器 drawBackdrop 的 effects 链上，不换采样管线、不新增采样源。
 *
 * 与 miuix 原版差异：
 * - 坐标/offset/圆角约定沿用 Kyant 的 lens（LensKt）：size 为元素尺寸、
 *   offset = -(padding, padding)，cornerRadii 顺序 tl,tr,br,bl；
 * - 色散范围用圆角矩形 SDF 的「距形状边缘距离」(-sd) 画一圈全周边缘带，
 *   不再只取上下带（dock 横向外溢带那套是给整条 dock 用的，单颗胶囊
 *   要四边都有一圈彩虹）；
 * - 强度 = chromaticAberration * 边缘权重，中心完全不分色，只采样
 *   refractedCoord 原值，保证内容层文字保持清晰（重影根治不回退）。
 */
package eu.kanade.tachiyomi.ui.home.liquid

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.effects.runtimeShaderEffect

/**
 * @param refractionHeight 折射区高度（距边缘向内多少像素参与弯折）
 * @param refractionAmount 折射位移量（像素，越大越“凸”）
 * @param chromaticAberration 边缘色散强度；0 则退化为普通折射（走同一 shader 权重为 0）
 */
fun BackdropEffectScope.bubbleLens(
    refractionHeight: Float,
    refractionAmount: Float,
    chromaticAberration: Float = 0f,
) {
    if (refractionHeight <= 0f || refractionAmount <= 0f) return
    val width = size.width
    val height = size.height
    if (width <= 0f || height <= 0f) return
    val effectiveHeight = refractionHeight.coerceAtMost(minOf(width, height) * 0.5f)
    if (effectiveHeight <= 0f) return

    // 与 Kyant lens 一致：给内容采样留出折射位移所需的 padding。
    if (padding < refractionAmount) padding = refractionAmount
    val pad = padding
    val radii = shape.cornerRadii(size, layoutDirection, this) ?: return

    runtimeShaderEffect(
        key = "FengmanBubbleLens",
        shaderString = BUBBLE_LENS_SHADER,
        uniformShaderName = "content",
    ) {
        setFloatUniform("size", width, height)
        setFloatUniform("offset", -pad, -pad)
        setFloatUniform("cornerRadii", radii)
        setFloatUniform("refractionHeight", effectiveHeight)
        // Kyant 的折射位移方向约定为负值（同内置 lens）。
        setFloatUniform("refractionAmount", -refractionAmount)
        setFloatUniform("chromaticAberration", chromaticAberration)
        // 色散只落在边缘一圈：带宽容纳整个折射区，中心权重为 0。
        setFloatUniform("chromaticEdgeBand", effectiveHeight)
    }
}

private fun Shape.cornerRadii(
    size: Size,
    layoutDirection: LayoutDirection,
    density: Density,
): FloatArray? {
    val outline = createOutline(size, layoutDirection, density)
    if (outline !is Outline.Rounded) return null
    val rr = outline.roundRect
    val maxRadius = size.minDimension / 2f
    return floatArrayOf(
        rr.topLeftCornerRadius.x.coerceIn(0f, maxRadius),
        rr.topRightCornerRadius.x.coerceIn(0f, maxRadius),
        rr.bottomRightCornerRadius.x.coerceIn(0f, maxRadius),
        rr.bottomLeftCornerRadius.x.coerceIn(0f, maxRadius),
    )
}

private const val BUBBLE_LENS_SHADER = """
uniform shader content;

uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float chromaticAberration;
uniform float chromaticEdgeBand;

float radiusAt(float2 coord, float4 radii) {
    if (coord.x >= 0.0) {
        if (coord.y <= 0.0) return radii.y;
        else return radii.z;
    } else {
        if (coord.y <= 0.0) return radii.x;
        else return radii.w;
    }
}

float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}

float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x > 0.0 || cornerCoord.y > 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float blend = smoothstep(-1.0, 1.0, cornerCoord.x - cornerCoord.y);
        return sign(coord) * normalize(float2(blend, 1.0 - blend));
    }
}

float2 refractionGradient(float2 coord, float2 halfSize, float radius) {
    float2 grad = gradSdRoundedRect(coord, halfSize, radius);
    float gradLength = length(grad);
    // 中心及轮廓连接点的零梯度保持原位采样，不能归一化为无效坐标。
    if (gradLength == 0.0) return float2(0.0);
    return grad / gradLength;
}

float circleMap(float x) {
    return 1.0 - sqrt(1.0 - x * x);
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(centeredCoord, cornerRadii);

    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) {
        return content.eval(coord);
    }
    sd = min(sd, 0.0);

    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = refractionGradient(centeredCoord, halfSize, gradRadius);

    float2 refractedCoord = coord + d * grad;

    // 只在最外一圈色散：edgeDistance 为距形状边缘的像素距离，
    // 从边缘向内到 chromaticEdgeBand 平滑淡出（避免折射带与中心交界处出现硬边）。
    float edgeDistance = -sd;
    float dispersionWeight = 1.0 - smoothstep(0.0, chromaticEdgeBand, edgeDistance);
    if (chromaticAberration <= 0.0 || dispersionWeight <= 0.0) {
        return content.eval(refractedCoord);
    }

    float dispersionIntensity = chromaticAberration * dispersionWeight;
    float2 dispersedCoord = d * grad * dispersionIntensity;

    half4 color = half4(0.0);

    half4 red = content.eval(refractedCoord + dispersedCoord);
    color.r += red.r / 3.5;
    color.a += red.a / 7.0;

    half4 orange = content.eval(refractedCoord + dispersedCoord * (2.0 / 3.0));
    color.r += orange.r / 3.5;
    color.g += orange.g / 7.0;
    color.a += orange.a / 7.0;

    half4 yellow = content.eval(refractedCoord + dispersedCoord * (1.0 / 3.0));
    color.r += yellow.r / 3.5;
    color.g += yellow.g / 3.5;
    color.a += yellow.a / 7.0;

    half4 green = content.eval(refractedCoord);
    color.g += green.g / 3.5;
    color.a += green.a / 7.0;

    half4 cyan = content.eval(refractedCoord - dispersedCoord * (1.0 / 3.0));
    color.g += cyan.g / 3.5;
    color.b += cyan.b / 3.0;
    color.a += cyan.a / 7.0;

    half4 blue = content.eval(refractedCoord - dispersedCoord * (2.0 / 3.0));
    color.b += blue.b / 3.0;
    color.a += blue.a / 7.0;

    half4 purple = content.eval(refractedCoord - dispersedCoord);
    color.r += purple.r / 7.0;
    color.b += purple.b / 3.0;
    color.a += purple.a / 7.0;

    return color;
}
"""
