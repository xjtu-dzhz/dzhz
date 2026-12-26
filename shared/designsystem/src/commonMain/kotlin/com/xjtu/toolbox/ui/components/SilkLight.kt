package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.kyant.backdrop.RuntimeShader
import com.kyant.backdrop.asComposeShader
import com.xjtu.toolbox.nav.SystemMotion
import com.xjtu.toolbox.platform.Log

/** [SilkLight] 的颜色：[base] 是底，四团光在上面互相染；[sheen] 是折起处反光的强弱。 */
@Immutable
data class SilkColors(val base: Color, val a: Color, val b: Color, val c: Color, val d: Color, val sheen: Float)

object SilkPalettes {
    /** 清晨：浅底上的天蓝、杏、藕荷、青。 */
    val Dawn = SilkColors(Color(0xFFF1F4FF), Color(0xFF86B6FF), Color(0xFFFFD0B5), Color(0xFFD9BEFF), Color(0xFF9FE6EC), 0.16f)

    /** 入夜：同一组颜色沉下去。 */
    val Dusk = SilkColors(Color(0xFF070A16), Color(0xFF1F57D8), Color(0xFF8A3A5C), Color(0xFF43259A), Color(0xFF0C7480), 0.12f)
}

/**
 * 流光：几团柔和的光缓缓漂、互相染色，流动把它们弯成丝绸一样的褶，褶上有一线反光。
 * 给全屏、只见一次的时刻用（更新后第一次打开、学期手账开场），天天看的页面不要铺：它一直在动，会抢内容，也费电。
 *
 * @param bloom 从中心漫开到哪了，0 = 还是纯底色，1 = 铺满。绘制时读
 */
@Composable
fun SilkLight(colors: SilkColors, modifier: Modifier = Modifier, speed: Float = 1f, bloom: () -> Float = { 1f }) {
    val shader = remember {
        if (liquidShaderFrameRate == null) null
        else runCatching { RuntimeShader(SILK_AGSL) }.onFailure { Log.w("SilkLight", "着色器编译失败，退回渐变", it) }.getOrNull()
    }
    if (shader == null) {
        Box(modifier.fillMaxSize().drawBehind {
            drawRect(colors.base)
            drawRect(Brush.linearGradient(listOf(colors.a, colors.c, colors.b)), alpha = 0.7f * bloom().coerceIn(0f, 1f))
        })
        return
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val running = lifecycle.isAtLeast(Lifecycle.State.RESUMED) && LocalPageVisible.current.value && !LocalReducedEffects.current && SystemMotion.scale > 0f
    val seconds = remember { mutableFloatStateOf(0f) }
    if (running) LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            // 切回来的头一帧隔了很久：不跳
            seconds.floatValue += ((now - last) / 1e9f).coerceIn(0f, 0.1f) * SystemMotion.loopRate
            last = now
        }
    }
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                // 光本来就是糊的：按三分之一的分辨率算，再放大，全屏也跑得动
                .layout { measurable, constraints ->
                    val w = constraints.maxWidth
                    val h = constraints.maxHeight
                    val small = measurable.measure(Constraints.fixed(w / SHRINK + 1, h / SHRINK + 1))
                    layout(w, h) {
                        small.placeWithLayer(0, 0) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = SHRINK.toFloat()
                            scaleY = SHRINK.toFloat()
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                    }
                }
                .drawBehind {
                    shader.setFloatUniform("size", size.width, size.height)
                    shader.setFloatUniform("time", seconds.floatValue * speed)
                    shader.setFloatUniform("bloom", bloom().coerceIn(0f, 1f))
                    shader.setFloatUniform("sheen", colors.sheen)
                    shader.color("base", colors.base)
                    shader.color("ca", colors.a)
                    shader.color("cb", colors.b)
                    shader.color("cc", colors.c)
                    shader.color("cd", colors.d)
                    drawRect(ShaderBrush(shader.asComposeShader()))
                },
        )
    }
}

private fun RuntimeShader.color(name: String, color: Color) = setFloatUniform(name, color.red, color.green, color.blue)

private const val SHRINK = 3

/**
 * 四团光各走各的慢圈，互相染色（思路来自 HyperOS 的动态背景，参数和写法是自己的）；
 * 取色前先用噪声把坐标弯两道，和 [LiquidBackground] 同一套噪声，光团就成了流动的褶。
 */
internal const val SILK_AGSL = """
uniform float2 size;
uniform float time;
uniform float bloom;
uniform float sheen;
uniform float3 base;
uniform float3 ca;
uniform float3 cb;
uniform float3 cc;
uniform float3 cd;

$AGSL_GRADIENT_NOISE_FBM

float3 dye(float3 col, float3 light, float2 at, float2 p, float r) {
    return mix(col, light, smoothstep(r, 0.0, distance(p, at)));
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / size;
    float wide = size.x / size.y;
    float2 p = (uv - 0.5) * float2(max(wide, 0.55), 1.0);
    float t = time * 0.16;
    float2 q = float2(fbm(p * 1.5 + t), fbm(p * 1.5 + float2(3.1, 1.7) - t));
    float2 w = uv + 0.55 * q;
    float3 col = base;
    col = dye(col, ca, float2(0.78, 0.20) + 0.16 * float2(sin(t * 2.1), cos(t * 1.7)), w, 0.95);
    col = dye(col, cb, float2(0.82, 0.86) + 0.16 * float2(cos(t * 1.6), sin(t * 2.3)), w, 0.85);
    col = dye(col, cc, float2(0.18, 0.84) + 0.16 * float2(sin(t * 1.9 + 1.3), cos(t * 2.2)), w, 0.90);
    col = dye(col, cd, float2(0.20, 0.22) + 0.16 * float2(cos(t * 2.4 + 0.6), sin(t * 1.5)), w, 0.80);
    // 褶：一线柔和的反光，宽窄随流动变
    float f = fbm(p * 1.3 + 2.0 * q + 0.4 * t);
    col += sheen * smoothstep(0.16, 0.0, abs(f)) * (0.6 + 0.4 * uv.y);
    // 从中心漫开，边缘也跟着流动弯
    float reach = length((uv - float2(0.5, 0.46)) * float2(wide, 1.0)) + 0.18 * q.x;
    float open = 1.0 - smoothstep(bloom * 1.5 - 0.45, bloom * 1.5, reach);
    col = mix(base, col, open);
    // 一点点抖动，大片渐变不出台阶
    float n = fract(52.9829189 * fract(dot(fragCoord, float2(0.06711056, 0.00583715))));
    col += (n - 0.5) * (3.0 / 255.0);
    return half4(half3(clamp(col, 0.0, 1.0)), half(1.0));
}
"""
