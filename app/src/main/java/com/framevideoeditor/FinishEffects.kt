package com.framevideoeditor

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect

internal enum class FinishEffect(val label: String, val description: String, val isBlur: Boolean = false) {
    Blur("Blur", "Soften the video.", isBlur = true),
    Vignette("Vignette", "Darken the edges."),
    Glow("Glow", "Spread light from bright areas."),
    Shadows("Deep Shadows", "Darken lowlights while keeping highlights bright."),
    RgbSplit("RGB Split", "Separate red and blue along edges."),
    Mosaic("Mosaic", "Group pixels into square blocks."),
    Grain("Film grain", "Add film texture."),
    Posterize("Posterize", "Reduce colors to flat bands."),
    Glitch("Glitch", "Shift horizontal bands."),
    Neon("Neon edges", "Light up high-contrast edges."),
    Scanlines("Scanlines", "Add a retro screen texture."),
    Matte("Matte fade", "Lift shadows with a faded finish."),
    Sharpen("Sharpen", "Bring out fine edges."),
    Halftone("Halftone", "Turn tones into printed dots."),
    Thermal("Thermal", "Map brightness to heat colors."),
    LightLeak("Light Leak", "Add a warm flare along the edge."),
    Duotone("Duotone", "Blend cool shadows with peach highlights."),
    Fisheye("Fisheye", "Bow the image around the center."),
    InkOutline("Ink Outline", "Trace high-contrast edges in dark ink."),
    WaveDistortion("Wave Distortion", "Ripple the frame in moving bands."),
    PrismMirror("Prism Mirror", "Fold the image across two mirror axes."),
    PixelStretch("Pixel Stretch", "Pull bands of color sideways."),
    GaussianBlur("Gaussian Blur", "Soften detail evenly with Gaussian-weighted blur.", isBlur = true),
    DirectionalBlur("Directional Blur", "Smear detail along a diagonal.", isBlur = true),
    ZoomBlur("Zoom Blur", "Stretch detail outward from the center.", isBlur = true),
    SpinBlur("Spin Blur", "Smear detail in an arc around the center.", isBlur = true),
    TurbulentDisplace("Turbulent Displace", "Bend the frame with moving waves."),
    TiltShift("Tilt Shift", "Keep a horizontal band in focus and soften the rest.", isBlur = true),
    Kaleidoscope("Kaleidoscope", "Reflect the frame into six repeating wedges."),
    Dither("Dither", "Create patterned color steps.")
}

internal enum class VideoFilter(
    val label: String, val red: FloatArray, val green: FloatArray, val blue: FloatArray
) {
    None("Original", floatArrayOf(1f, 0f, 0f, 0f), floatArrayOf(0f, 1f, 0f, 0f), floatArrayOf(0f, 0f, 1f, 0f)),
    Amber("Amber", floatArrayOf(1.12f, 0f, 0f, .035f), floatArrayOf(0f, 1.02f, 0f, .015f), floatArrayOf(0f, 0f, .82f, 0f)),
    Frost("Frost", floatArrayOf(.89f, 0f, 0f, .01f), floatArrayOf(0f, 1.02f, 0f, .015f), floatArrayOf(0f, 0f, 1.14f, .025f)),
    Punch("Punch", floatArrayOf(1.25f, -.12f, -.03f, -.04f), floatArrayOf(-.04f, 1.18f, -.04f, -.04f), floatArrayOf(-.04f, -.13f, 1.27f, -.04f)),
    SoftFilm("Soft Film", floatArrayOf(.85f, .08f, .02f, .055f), floatArrayOf(.06f, .82f, .02f, .045f), floatArrayOf(.06f, .09f, .77f, .04f)),
    BlackAndWhite("B&W", floatArrayOf(.213f, .715f, .072f, 0f), floatArrayOf(.213f, .715f, .072f, 0f), floatArrayOf(.213f, .715f, .072f, 0f)),
    Sepia("Sepia", floatArrayOf(.393f, .769f, .189f, 0f), floatArrayOf(.349f, .686f, .168f, 0f), floatArrayOf(.272f, .534f, .131f, 0f)),
    Negative("Negative", floatArrayOf(-1f, 0f, 0f, 1f), floatArrayOf(0f, -1f, 0f, 1f), floatArrayOf(0f, 0f, -1f, 1f));

    companion object {
        fun fromLabel(label: String) = entries.firstOrNull { it.label == label } ?: None
    }
}

internal data class VideoLook(
    val strengths: Map<FinishEffect, Float> = emptyMap(),
    val blur: Float = 0f,
    val vignette: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val filter: VideoFilter = VideoFilter.None,
    val adjustments: Map<EditChannel, Float> = emptyMap()
) {
    fun withoutEffects() = copy(strengths = emptyMap(), blur = 0f, vignette = 0f)
}

internal const val FRAME_VERTEX_SHADER = """
attribute vec4 aFramePosition;
varying vec2 vTexCoord;
void main() {
    gl_Position = aFramePosition;
    vTexCoord = aFramePosition.xy * 0.5 + 0.5;
}
"""

private const val FINISH_FRAGMENT_SHADER = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uFrame;
uniform vec2 uSize;
uniform float uGlow;
uniform float uShadows;
uniform float uRgbSplit;
uniform float uMosaic;
uniform float uBlur;
uniform float uVignette;
uniform vec3 uExtraEffects;
uniform vec3 uStyle;
uniform vec3 uDetail;
uniform vec4 uCreative;
uniform vec4 uWarp;
uniform vec4 uBlurs;
uniform vec3 uStylized;
uniform float uTime;
uniform vec3 uKeyColor;
uniform vec3 uKeySettings;
uniform sampler2D uBackdrop;
uniform float uBackdropAspect;
uniform sampler2D uPersonMask;
uniform vec2 uRemoval;
uniform vec3 uMaskStyle;
uniform vec4 uMaskPose;
uniform vec3 uAdjust;
uniform vec4 uGrade;
uniform vec4 uTonal;
uniform float uVibrance;
uniform vec4 uFilterR;
uniform vec4 uFilterG;
uniform vec4 uFilterB;
uniform vec3 uLuma;
varying vec2 vTexCoord;

vec3 highlights(vec2 uv) {
    vec3 color = texture2D(uFrame, uv).rgb;
    return color * smoothstep(0.35, 0.85, dot(color, uLuma));
}

// The product of two normalized one-dimensional Gaussian kernels.
float gaussianWeight(float tap) {
    if (tap == 0.0) return 0.402620;
    if (tap == 1.0) return 0.244201;
    return 0.054489;
}

vec4 gaussianBlur(vec2 uv, vec2 spacing) {
    vec4 result = vec4(0.0);
    for (int y = -2; y <= 2; y++) {
        for (int x = -2; x <= 2; x++) {
            vec2 tap = vec2(float(x), float(y));
            float weight = gaussianWeight(abs(tap.x)) * gaussianWeight(abs(tap.y));
            result += texture2D(uFrame, uv + tap * spacing) * weight;
        }
    }
    return result;
}

vec4 directionalBlur(vec2 uv, vec2 stride) {
    vec4 result = vec4(0.0);
    for (int i = -4; i <= 4; i++) {
        float tap = float(i);
        result += texture2D(uFrame, uv + stride * tap) * (5.0 - abs(tap));
    }
    return result / 25.0;
}

vec4 zoomBlur(vec2 uv, float amount) {
    vec2 direction = (vec2(0.5) - uv) * amount;
    vec4 result = vec4(0.0);
    for (int i = 0; i <= 8; i++) {
        result += texture2D(uFrame, uv + direction * (float(i) / 8.0));
    }
    return result / 9.0;
}

vec4 spinBlur(vec2 uv, float amount) {
    vec2 offset = (uv - 0.5) * uSize;
    vec4 result = vec4(0.0);
    for (int i = -4; i <= 4; i++) {
        float tap = float(i);
        float angle = amount * tap;
        float c = cos(angle);
        float s = sin(angle);
        vec2 rotated = vec2(c * offset.x - s * offset.y, s * offset.x + c * offset.y);
        result += texture2D(uFrame, 0.5 + rotated / uSize) * (5.0 - abs(tap));
    }
    return result / 25.0;
}

float ditherCell(vec2 cell) {
    return 2.0 * cell.x + 3.0 * cell.y - 4.0 * cell.x * cell.y;
}

void main() {
    vec2 uv = vTexCoord;
    float shortSide = min(uSize.x, uSize.y);
    if (uExtraEffects.z > 0.0) {
        float band = floor(uv.y * 28.0);
        float phase = fract(sin(band * 9.7 + floor(uTime * 8.0)) * 613.9);
        uv.x += (phase - 0.5) * uExtraEffects.z * 0.18 * step(0.77, phase);
    }
    if (uWarp.x > 0.0) {
        uv.x += sin(uv.y * 35.0 + uTime * 4.0) * 0.09 * uWarp.x * (4.0 * uv.x * (1.0 - uv.x));
    }
    if (uWarp.y > 0.0) {
        uv = mix(uv, 0.5 + abs(uv - 0.5), uWarp.y);
    }
    if (uWarp.z > 0.0) {
        float band = floor(uv.y * 28.0);
        float reach = 0.4 + 0.1 * sin(band * 8.9);
        uv.x = mix(uv.x, min(uv.x, reach), uWarp.z);
    }
    if (uWarp.w > 0.0) {
        vec2 wiggle = vec2(
            sin(uv.y * 19.0 + sin(uv.x * 13.0 + uTime * 1.7) * 1.6),
            cos(uv.x * 17.0 + sin(uv.y * 11.0 - uTime * 1.2) * 1.4)
        );
        uv += wiggle * (0.075 * uWarp.w * shortSide) / uSize;
    }
    if (uStylized.y > 0.0) {
        vec2 offset = (uv - 0.5) * uSize;
        float radius = length(offset);
        if (radius > 0.001) {
            const float wedge = 1.04719755;
            float angle = atan(offset.y, offset.x);
            float folded = abs(mod(angle + 0.5 * wedge, wedge) - 0.5 * wedge);
            vec2 wedgeUv = 0.5 + vec2(cos(folded), sin(folded)) * radius / uSize;
            uv = mix(uv, wedgeUv, uStylized.y);
        }
    }
    if (uMosaic > 0.0) {
        float cell = max(1.0, shortSide * uMosaic * 0.065);
        uv = (floor(uv * uSize / cell) + 0.5) * cell / uSize;
    }
    if (uCreative.z > 0.0) {
        vec2 point = (uv - 0.5) * 2.0;
        float radius = min(1.0, dot(point, point) * 0.5);
        uv = 0.5 + 0.5 * point * (1.0 - 0.65 * uCreative.z * (1.0 - radius));
    }
    vec4 color = texture2D(uFrame, uv);
    if (uBlur > 0.0) {
        vec2 stepSize = shortSide / uSize * (0.001 + 0.017 * uBlur);
        vec2 x = vec2(stepSize.x, 0.0);
        vec2 y = vec2(0.0, stepSize.y);
        color = (4.0 * color
            + 2.0 * (texture2D(uFrame, uv + x) + texture2D(uFrame, uv - x)
                   + texture2D(uFrame, uv + y) + texture2D(uFrame, uv - y))
            + texture2D(uFrame, uv + x + y) + texture2D(uFrame, uv + x - y)
            + texture2D(uFrame, uv - x + y) + texture2D(uFrame, uv - x - y)) / 16.0;
    }
    vec2 frameScale = shortSide / uSize;
    if (uBlurs.x > 0.0) {
        color = mix(color, gaussianBlur(uv, frameScale * (0.018 * uBlurs.x)), uBlurs.x);
    }
    if (uBlurs.y > 0.0) {
        color = mix(color, directionalBlur(uv, frameScale * vec2(0.022, 0.012) * uBlurs.y), uBlurs.y);
    }
    if (uBlurs.z > 0.0) color = mix(color, zoomBlur(uv, 0.55 * uBlurs.z), uBlurs.z);
    if (uBlurs.w > 0.0) color = mix(color, spinBlur(uv, 0.17 * uBlurs.w), uBlurs.w);
    if (uStylized.x > 0.0) {
        float defocus = smoothstep(0.12, 0.43, abs(vTexCoord.y - 0.5)) * uStylized.x;
        if (defocus > 0.0) color = mix(color, gaussianBlur(uv, frameScale * (0.027 * defocus)), defocus);
    }
    if (uRgbSplit > 0.0) {
        vec2 shift = vec2(shortSide / uSize.x * uRgbSplit * 0.032, 0.0);
        color.r = texture2D(uFrame, uv + shift).r;
        color.b = texture2D(uFrame, uv - shift).b;
    }
    if (uShadows > 0.0) {
        float shadow = 1.0 - smoothstep(0.0, 0.65, dot(color.rgb, uLuma));
        color.rgb *= 1.0 - 0.85 * uShadows * shadow;
    }
    if (uGlow > 0.0) {
        vec2 radius = shortSide / uSize * mix(0.004, 0.025, uGlow);
        vec3 bloom = highlights(uv + vec2(radius.x, 0.0))
                   + highlights(uv - vec2(radius.x, 0.0))
                   + highlights(uv + vec2(0.0, radius.y))
                   + highlights(uv - vec2(0.0, radius.y))
                   + highlights(uv + radius * 0.7071)
                   + highlights(uv - radius * 0.7071)
                   + highlights(uv + vec2(radius.x, -radius.y) * 0.7071)
                   + highlights(uv + vec2(-radius.x, radius.y) * 0.7071);
        color.rgb += bloom * (0.10 * uGlow);
    }
    color.rgb = mix(vec3(dot(color.rgb, uLuma)), color.rgb, uAdjust.z);
    color.rgb = max(vec3(0.0), (color.rgb - 0.5) * uAdjust.y + 0.5 + uAdjust.x);
    color.rgb *= exp2(uGrade.x * 1.5) * vec3(1.0 + 0.23 * uGrade.y, 1.0, 1.0 - 0.25 * uGrade.y);
    float tone = dot(color.rgb, uLuma);
    float grade = 0.23 * uGrade.z * smoothstep(0.30, 1.0, tone)
        + 0.20 * uGrade.w * (1.0 - smoothstep(0.0, 0.55, tone));
    color.rgb = max(vec3(0.0), color.rgb + grade);
    color.rgb *= vec3(1.0 + 0.12 * uTonal.x, 1.0 - 0.22 * uTonal.x, 1.0 + 0.12 * uTonal.x);
    tone = dot(color.rgb, uLuma);
    float midtone = clamp(tone, 0.0, 1.0);
    float endpoints = 0.22 * uTonal.z * smoothstep(0.65, 1.0, tone)
        + 0.15 * uTonal.w * (1.0 - smoothstep(0.0, 0.25, tone));
    color.rgb = max(vec3(0.0), color.rgb + 0.18 * uTonal.y * (4.0 * midtone * (1.0 - midtone)) + endpoints);
    float luma = dot(color.rgb, uLuma);
    float highest = max(max(color.r, color.g), color.b);
    float lowest = min(min(color.r, color.g), color.b);
    float chroma = (highest - lowest) / max(highest, 0.001);
    float vibrance = uVibrance * (1.0 - clamp(chroma, 0.0, 1.0)) * 1.15;
    color.rgb = max(vec3(0.0), mix(vec3(luma), color.rgb, max(0.0, 1.0 + vibrance)));
    vec4 rgb = vec4(color.rgb, 1.0);
    color.rgb = max(vec3(0.0), vec3(dot(rgb, uFilterR), dot(rgb, uFilterG), dot(rgb, uFilterB)));
    if (uVignette > 0.0) {
        float distanceFromCenter = length((vTexCoord - 0.5) * 1.4142);
        color.rgb *= 1.0 - 0.9 * uVignette * smoothstep(0.28, 1.0, distanceFromCenter);
    }
    if (uExtraEffects.y > 0.0) {
        float bands = mix(24.0, 3.0, uExtraEffects.y);
        color.rgb = mix(color.rgb, floor(color.rgb * bands + 0.5) / bands, uExtraEffects.y);
    }
    if (uStylized.z > 0.0) {
        float cellSize = max(1.0, shortSide / 240.0);
        vec2 cell = mod(floor(vTexCoord * uSize / cellSize), 4.0);
        float threshold = (4.0 * ditherCell(mod(cell, 2.0)) + ditherCell(floor(cell * 0.5)) + 0.5) / 16.0;
        float levels = mix(10.0, 3.0, uStylized.z);
        vec3 dithered = floor(clamp(color.rgb, 0.0, 1.0) * levels + threshold) / levels;
        color.rgb = mix(color.rgb, dithered, uStylized.z);
    }
    if (uExtraEffects.x > 0.0) {
        vec2 pixel = mod(floor(vTexCoord * uSize), 256.0);
        float noise = fract(sin(dot(pixel, vec2(12.9898, 78.233)) + uTime) * 4095.3) - 0.5;
        color.rgb = max(vec3(0.0), color.rgb + noise * uExtraEffects.x * 0.20);
    }
    if (uStyle.x > 0.0) {
        vec2 radius = vec2(0.0025) * shortSide / uSize;
        float edgeX = dot(texture2D(uFrame, uv + vec2(radius.x, 0.0)).rgb
            - texture2D(uFrame, uv - vec2(radius.x, 0.0)).rgb, uLuma);
        float edgeY = dot(texture2D(uFrame, uv + vec2(0.0, radius.y)).rgb
            - texture2D(uFrame, uv - vec2(0.0, radius.y)).rgb, uLuma);
        color.rgb = color.rgb * (1.0 - 0.45 * uStyle.x) + vec3(0.18, 0.9, 1.0)
            * uStyle.x * smoothstep(0.02, 0.36, length(vec2(edgeX, edgeY)));
    }
    if (uStyle.y > 0.0) {
        color.rgb *= 1.0 - 0.55 * uStyle.y * smoothstep(0.62, 0.94, fract(vTexCoord.y * 160.0));
    }
    if (uStyle.z > 0.0) {
        color.rgb = mix(color.rgb, color.rgb * 0.68 + 0.12, uStyle.z);
    }
    if (uDetail.x > 0.0) {
        vec2 stepSize = 1.5 / uSize;
        vec3 center = texture2D(uFrame, uv).rgb;
        vec3 adjacent = (texture2D(uFrame, uv + vec2(stepSize.x, 0.0)).rgb
            + texture2D(uFrame, uv - vec2(stepSize.x, 0.0)).rgb
            + texture2D(uFrame, uv + vec2(0.0, stepSize.y)).rgb
            + texture2D(uFrame, uv - vec2(0.0, stepSize.y)).rgb) * 0.25;
        color.rgb = max(vec3(0.0), color.rgb + (center - adjacent) * uDetail.x * 2.0);
    }
    if (uDetail.y > 0.0) {
        float tone = clamp(dot(color.rgb, uLuma), 0.0, 1.0);
        vec2 cell = fract(vTexCoord * uSize / shortSide * 86.0) - 0.5;
        float radius = 0.08 + 0.54 * sqrt(1.0 - tone);
        float paper = smoothstep(radius - 0.04, radius + 0.04, length(cell));
        color.rgb = mix(color.rgb, mix(vec3(0.03, 0.035, 0.04), vec3(0.92, 0.91, 0.83), paper), uDetail.y);
    }
    if (uDetail.z > 0.0) {
        float heat = clamp(dot(color.rgb, uLuma), 0.0, 1.0);
        vec3 thermal = mix(vec3(0.02, 0.08, 0.35), vec3(0.95, 0.05, 0.16), smoothstep(0.0, 0.5, heat));
        thermal = mix(thermal, vec3(1.0, 0.95, 0.22), smoothstep(0.45, 1.0, heat));
        color.rgb = mix(color.rgb, thermal, uDetail.z);
    }
    if (uCreative.x > 0.0) {
        vec2 edge = (vTexCoord - vec2(-0.03, 0.66)) * vec2(1.5, 0.9);
        float flare = 1.0 - smoothstep(0.02, 0.72, length(edge));
        color.rgb += vec3(1.0, 0.33, 0.08) * (0.85 * flare * uCreative.x);
    }
    if (uCreative.y > 0.0) {
        float light = clamp(dot(color.rgb, uLuma), 0.0, 1.0);
        vec3 duotone = mix(vec3(0.01, 0.035, 0.13), vec3(1.0, 0.56, 0.28), light);
        color.rgb = mix(color.rgb, duotone, uCreative.y);
    }
    if (uCreative.w > 0.0) {
        vec2 stepSize = shortSide / uSize * 0.006;
        float gx = dot(texture2D(uFrame, uv + vec2(stepSize.x, 0.0)).rgb -
            texture2D(uFrame, uv - vec2(stepSize.x, 0.0)).rgb, uLuma);
        float gy = dot(texture2D(uFrame, uv + vec2(0.0, stepSize.y)).rgb -
            texture2D(uFrame, uv - vec2(0.0, stepSize.y)).rgb, uLuma);
        float edge = smoothstep(0.025, 0.19, length(vec2(gx, gy)));
        color.rgb = mix(color.rgb, vec3(0.012, 0.018, 0.026), uCreative.w * edge);
    }
    if (uKeySettings.x > 0.0 || uRemoval.x > 0.0) {
        float keep;
        if (uRemoval.x > 0.0) {
            float confidence = texture2D(uPersonMask, vec2(vTexCoord.x, 1.0 - vTexCoord.y)).r;
            float feather = mix(0.02, 0.45, uRemoval.y);
            keep = mix(1.0, smoothstep(0.5 - feather, 0.5 + feather, confidence), uRemoval.x);
        } else {
            vec3 source = max(vec3(0.0), texture2D(uFrame, vTexCoord).rgb);
            vec3 hue = source / max(dot(source, vec3(1.0)), 0.001);
            vec3 key = uKeyColor / dot(uKeyColor, vec3(1.0));
            float cutoff = mix(0.025, 0.54, uKeySettings.y);
            keep = smoothstep(cutoff, cutoff + mix(0.003, 0.25, uKeySettings.z), distance(hue, key));
        }
        vec3 backdrop = vec3(0.0);
        if (uBackdropAspect > 0.0) {
            float relative = (uSize.x / uSize.y) / uBackdropAspect;
            vec2 crop = vec2(min(1.0, relative), min(1.0, 1.0 / relative));
            vec2 bgUV = (vec2(vTexCoord.x, 1.0 - vTexCoord.y) - 0.5) * crop + 0.5;
            vec4 background = texture2D(uBackdrop, bgUV);
            backdrop = pow(background.rgb, vec3(2.2)) * background.a;
        }
        color = vec4(mix(backdrop, color.rgb, keep), 1.0);
    }
    if (uMaskStyle.x > 0.0) {
        vec2 fromCenter = (vTexCoord - 0.5 - 0.5 * uMaskPose.xy) * uSize / shortSide;
        float angle = radians(uMaskPose.w);
        float c = cos(angle);
        float s = sin(angle);
        vec2 point = vec2(c * fromCenter.x + s * fromCenter.y, -s * fromCenter.x + c * fromCenter.y);
        float distanceFromEdge;
        if (uMaskStyle.x < 1.5) {
            distanceFromEdge = length(point / vec2(1.2, 1.0));
        } else if (uMaskStyle.x < 2.5) {
            distanceFromEdge = max(abs(point.x) / 1.3, abs(point.y));
        } else {
            distanceFromEdge = abs(point.x) + abs(point.y);
        }
        float radius = 0.5 * uMaskPose.z;
        float feather = uMaskStyle.y * radius + 1.0 / shortSide;
        float inside = 1.0 - smoothstep(max(0.0, radius - feather), radius, distanceFromEdge);
        color.rgb *= mix(inside, 1.0 - inside, uMaskStyle.z);
    }
    gl_FragColor = color;
}
"""

// The player updates one immutable look across threads. Export gets its own snapshot.
@UnstableApi
internal class FinishEffects(initialLook: VideoLook = VideoLook(), private val previewMaskIntervalUs: Long = 0L) : GlEffect {
    @Volatile var lookAt: (Long) -> VideoLook = { initialLook }
    @Volatile var keyAt: (Long) -> ChromaKey = { ChromaKey() }
    @Volatile var removalAt: (Long) -> BackgroundRemoval = { BackgroundRemoval() }
    @Volatile var clipMaskAt: (Long) -> ClipMask = { ClipMask() }
    @Volatile var maskSource = ""

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): BaseGlShaderProgram = try {
        FinishShader(context, useHdr)
    } catch (error: GlUtil.GlException) {
        throw VideoFrameProcessingException(error)
    }

    private inner class FinishShader(context: Context, useHdr: Boolean) : BaseGlShaderProgram(useHdr, 1) {
        private val backdrop = BackdropTexture(context)
        private val personMask = PersonMask(previewMaskIntervalUs)
        private var inputWidth = 0
        private var inputHeight = 0
        private val program = GlProgram(FRAME_VERTEX_SHADER, FINISH_FRAGMENT_SHADER).apply {
            setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), 4)
            setFloatsUniform(
                "uLuma",
                if (useHdr) floatArrayOf(0.2627f, 0.6780f, 0.0593f)
                else floatArrayOf(0.2126f, 0.7152f, 0.0722f)
            )
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            this.inputWidth = inputWidth
            this.inputHeight = inputHeight
            personMask.invalidate()
            program.setFloatsUniform("uSize", floatArrayOf(inputWidth.toFloat(), inputHeight.toFloat()))
            return Size(inputWidth, inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val current = lookAt(presentationTimeUs)
            val values = current.strengths
            val key = keyAt(presentationTimeUs)
            val removal = removalAt(presentationTimeUs)
            val clipMask = clipMaskAt(presentationTimeUs)
            val removeAmount = if (removal.enabled) removal.amount else 0f
            try {
                val mask = if (removeAmount > 0f) personMask.texture(inputTexId, inputWidth, inputHeight, presentationTimeUs, maskSource)
                    else { personMask.invalidate(); inputTexId }
                backdrop.load(if (removal.enabled) removal.backdrop else if (key.enabled) key.backdrop else null)
                program.use()
                program.setSamplerTexIdUniform("uFrame", inputTexId, 0)
                program.setSamplerTexIdUniform("uBackdrop", if (backdrop.id != 0) backdrop.id else inputTexId, 1)
                program.setSamplerTexIdUniform("uPersonMask", mask, 2)
                program.setFloatsUniform("uRemoval", floatArrayOf(removeAmount, removal.feather))
                program.setFloatUniform("uBackdropAspect", if (backdrop.id != 0) backdrop.aspect else 0f)
                program.setFloatsUniform("uKeyColor", key.color.rgb)
                program.setFloatsUniform("uKeySettings", floatArrayOf(if (key.enabled) 1f else 0f, key.tolerance, key.softness))
                program.setFloatsUniform("uExtraEffects", floatArrayOf(values[FinishEffect.Grain] ?: 0f,
                    values[FinishEffect.Posterize] ?: 0f, values[FinishEffect.Glitch] ?: 0f))
                program.setFloatsUniform("uStyle", floatArrayOf(values[FinishEffect.Neon] ?: 0f,
                    values[FinishEffect.Scanlines] ?: 0f, values[FinishEffect.Matte] ?: 0f))
                program.setFloatsUniform("uDetail", floatArrayOf(values[FinishEffect.Sharpen] ?: 0f,
                    values[FinishEffect.Halftone] ?: 0f, values[FinishEffect.Thermal] ?: 0f))
                program.setFloatsUniform("uWarp", floatArrayOf(values[FinishEffect.WaveDistortion] ?: 0f,
                    values[FinishEffect.PrismMirror] ?: 0f, values[FinishEffect.PixelStretch] ?: 0f,
                    values[FinishEffect.TurbulentDisplace] ?: 0f))
                program.setFloatsUniform("uBlurs", floatArrayOf(values[FinishEffect.GaussianBlur] ?: 0f,
                    values[FinishEffect.DirectionalBlur] ?: 0f, values[FinishEffect.ZoomBlur] ?: 0f,
                    values[FinishEffect.SpinBlur] ?: 0f))
                program.setFloatsUniform("uStylized", floatArrayOf(values[FinishEffect.TiltShift] ?: 0f,
                    values[FinishEffect.Kaleidoscope] ?: 0f, values[FinishEffect.Dither] ?: 0f))
                program.setFloatsUniform("uCreative", floatArrayOf(values[FinishEffect.LightLeak] ?: 0f,
                    values[FinishEffect.Duotone] ?: 0f, values[FinishEffect.Fisheye] ?: 0f, values[FinishEffect.InkOutline] ?: 0f))
                program.setFloatsUniform("uMaskStyle", floatArrayOf(clipMask.shape.shaderId, clipMask.feather, if (clipMask.inverted) 1f else 0f))
                program.setFloatsUniform("uMaskPose", floatArrayOf(clipMask.x, clipMask.y, clipMask.size, clipMask.rotation))
                program.setFloatUniform("uTime", (presentationTimeUs % 20_000_000L) / 1_000_000f)
                program.setFloatUniform("uGlow", values[FinishEffect.Glow] ?: 0f)
                program.setFloatUniform("uShadows", values[FinishEffect.Shadows] ?: 0f)
                program.setFloatUniform("uRgbSplit", values[FinishEffect.RgbSplit] ?: 0f)
                program.setFloatUniform("uMosaic", values[FinishEffect.Mosaic] ?: 0f)
                program.setFloatUniform("uBlur", current.blur)
                program.setFloatUniform("uVignette", current.vignette)
                program.setFloatsUniform("uAdjust", floatArrayOf(current.brightness * 0.5f, current.contrast, current.saturation))
                program.setFloatsUniform("uGrade", floatArrayOf(current.value(EditChannel.Exposure), current.value(EditChannel.Warmth),
                    current.value(EditChannel.Highlights), current.value(EditChannel.ShadowLift)))
                program.setFloatsUniform("uTonal", floatArrayOf(current.value(EditChannel.Tint), current.value(EditChannel.Midtones),
                    current.value(EditChannel.Whites), current.value(EditChannel.Blacks)))
                program.setFloatUniform("uVibrance", current.value(EditChannel.Vibrance))
                program.setFloatsUniform("uFilterR", current.filter.red)
                program.setFloatsUniform("uFilterG", current.filter.green)
                program.setFloatsUniform("uFilterB", current.filter.blue)
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GlUtil.checkGlError()
            } catch (error: Exception) {
                throw VideoFrameProcessingException(error, presentationTimeUs)
            }
        }

        override fun release() {
            try {
                backdrop.release()
                personMask.release()
                program.delete()
            } catch (error: GlUtil.GlException) {
                throw VideoFrameProcessingException(error)
            } finally {
                super.release()
            }
        }
    }
}
