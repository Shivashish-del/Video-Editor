package com.framevideoeditor

import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.UnstableApi

private val catalogPacks = linkedMapOf(
    "uToneA" to listOf(FinishEffect.BrightnessContrast, FinishEffect.BumpMap, FinishEffect.ColorBalance, FinishEffect.ColorTemperature),
    "uToneB" to listOf(FinishEffect.ColorTune, FinishEffect.Colorize, FinishEffect.ExposureGamma, FinishEffect.FourColorGradient),
    "uToneC" to listOf(FinishEffect.GradientMap, FinishEffect.GradientOverlay, FinishEffect.HighlightsShadows, FinishEffect.HotColor),
    "uToneD" to listOf(FinishEffect.Invert, FinishEffect.PaletteMap, FinishEffect.ReplaceColor, FinishEffect.SaturationVibrance),
    "uToneE" to listOf(FinishEffect.SolidColor, FinishEffect.SpectralMap, FinishEffect.DarkGlow, FinishEffect.LightGlow),
    "uShadowPack" to listOf(FinishEffect.LongShadow, FinishEffect.RadialShadow, FinishEffect.Rays, FinishEffect.SoftGlow),
    "uEdgeA" to listOf(FinishEffect.CmykHalftoneDots, FinishEffect.ContourGradient, FinishEffect.ContourLines, FinishEffect.EdgeGlow),
    "uEdgeB" to listOf(FinishEffect.ElectricEdges, FinishEffect.FindEdges, FinishEffect.GlowScan, FinishEffect.HalftoneLines),
    "uEdgeC" to listOf(FinishEffect.InnerGlow, FinishEffect.RoughenEdges, FinishEffect.SmoothBevel, FinishEffect.SmoothEdges),
    "uBlurA" to listOf(FinishEffect.BoxBlur, FinishEffect.ChromaticZoomBlur, FinishEffect.InnerBlur, FinishEffect.LensBlur),
    "uBlurB" to listOf(FinishEffect.LinearStreaks, FinishEffect.MaskBlur, FinishEffect.MotionBlur, FinishEffect.SpinStreaks),
    "uBlurC" to listOf(FinishEffect.StreakStrips, FinishEffect.UnsharpMask, FinishEffect.WarpBlur, FinishEffect.ZoomStreaks),
    "uWarpA" to listOf(FinishEffect.SphereReorient, FinishEffect.SphereViewer, FinishEffect.Bend, FinishEffect.Curl),
    "uWarpB" to listOf(FinishEffect.DisplacementMap, FinishEffect.FractalWarp, FinishEffect.Glass, FinishEffect.HexagonTileRotate),
    "uWarpC" to listOf(FinishEffect.HexagonTileShift, FinishEffect.HexagonTiling, FinishEffect.InnerPinchBulge, FinishEffect.MirrorDistortion),
    "uWarpD" to listOf(FinishEffect.OminoGlass, FinishEffect.PinchBulge, FinishEffect.Pixelate, FinishEffect.PolarCoordinates)
)

internal val catalogVideoEffects = catalogPacks.values.flatten().toSet()
internal fun usesEffectCatalog(look: VideoLook, curves: EditCurves): Boolean =
    look.strengths.keys.any { it in catalogVideoEffects } || curves.keys.any { it.effect in catalogVideoEffects }

internal val catalogDrawingEffects = setOf(FinishEffect.DrawingProgress, FinishEffect.StrokeColor, FinishEffect.StrokeTaper)

@UnstableApi
internal fun GlProgram.bindCatalogEffects(strengths: Map<FinishEffect, Float>) {
    catalogPacks.forEach { (name, effects) ->
        setFloatsUniform(name, FloatArray(4) { strengths[effects[it]] ?: 0f })
    }
}

internal fun String.withEffectCatalog(): String =
    replace("// CATALOG_UNIFORMS", catalogPacks.keys.joinToString("\n") { "uniform vec4 $it;" })
        .replace("// CATALOG_FUNCTIONS", CATALOG_FUNCTIONS)
        .replace("// CATALOG_WARP", "uv = catalogWarp(uv, shortSide / uSize);")
        .replace("// CATALOG_FINISH", "color = catalogFinish(color, uv, frameScale);")

internal const val CATALOG_FUNCTIONS = """
const float catalogPi = 3.14159265;

bool enabledPack(vec4 strengths) {
    return any(greaterThan(strengths, vec4(0.0)));
}

vec2 rotatePoint(vec2 point, float angle) {
    float c = cos(angle);
    float s = sin(angle);
    return vec2(c * point.x - s * point.y, s * point.x + c * point.y);
}

vec2 wrappedMirror(vec2 uv) {
    return 1.0 - abs(mod(uv, 2.0) - 1.0);
}

vec2 sphereUv(vec3 v) {
    return vec2(fract(atan(v.z, v.x) / (2.0 * catalogPi) + 0.5),
        asin(clamp(v.y, -1.0, 1.0)) / catalogPi + 0.5);
}

float catalogHash(vec2 p) {
    p = fract(p * vec2(0.1031, 0.1147));
    p += dot(p, p.yx + 19.19);
    return fract(p.x * p.y);
}

float catalogNoise(vec2 p) {
    vec2 cell = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(catalogHash(cell), catalogHash(cell + vec2(1.0, 0.0)), f.x),
        mix(catalogHash(cell + vec2(0.0, 1.0)), catalogHash(cell + 1.0), f.x), f.y);
}

vec2 hexCenter(vec2 point) {
    // Nearest center across a rectangular and a half-offset hex lattice.
    vec2 spacing = vec2(1.0, 1.73205);
    vec2 latticeA = (floor(point / spacing) + 0.5) * spacing;
    vec2 latticeB = floor(point / spacing + 0.5) * spacing;
    return distance(point, latticeA) < distance(point, latticeB) ? latticeA : latticeB;
}

vec2 catalogWarp(vec2 uv, vec2 scale) {
    if (uWarpA.x > 0.0) {
        float lon = (uv.x - 0.5) * 2.0 * catalogPi + uWarpA.x * catalogPi;
        float lat = (uv.y - 0.5) * catalogPi;
        vec3 ray = vec3(cos(lon) * cos(lat), sin(lat), sin(lon) * cos(lat));
        ray.xy = rotatePoint(ray.xy, 0.65 * uWarpA.x);
        uv = sphereUv(ray);
    }
    if (uWarpA.y > 0.0) {
        vec2 plane = (uv - 0.5) / scale;
        vec3 ray = normalize(vec3(0.68, plane.y, plane.x));
        uv = mix(uv, sphereUv(ray), uWarpA.y);
    }
    if (uWarpA.z > 0.0) uv.y += 0.28 * uWarpA.z * sin(uv.x * catalogPi);
    if (uWarpA.w > 0.0) {
        float fold = smoothstep(0.24, 1.0, uv.x) * uWarpA.w;
        vec2 curl = rotatePoint((uv - vec2(0.25, 0.50)) / scale, 2.5 * fold);
        uv = vec2(0.25, 0.50) + curl * scale;
    }
    if (uWarpB.x > 0.0) {
        float lumA = dot(texture2D(uFrame, uv).rgb, uLuma);
        float lumB = dot(texture2D(uFrame, uv + 0.019 * scale).rgb, uLuma);
        uv += (vec2(lumA, lumB) - 0.5) * 0.21 * scale * uWarpB.x;
    }
    if (uWarpB.y > 0.0) {
        vec2 at = uv / scale * 7.0 + vec2(uTime * 0.45, -uTime * 0.28);
        vec2 wave = vec2(catalogNoise(at), catalogNoise(at + 13.7)) +
            0.36 * vec2(catalogNoise(at * 3.1), catalogNoise(at * 3.1 + 9.1));
        uv += (wave - 0.68) * 0.21 * scale * uWarpB.y;
    }
    if (uWarpB.z > 0.0) {
        vec2 glass = vec2(sin(uv.y * 93.0 + uv.x * 21.0), cos(uv.x * 82.0 - uv.y * 23.0));
        uv += glass * 0.033 * scale * uWarpB.z;
    }
    if (max(uWarpB.w, max(uWarpC.x, uWarpC.y)) > 0.0) {
        vec2 cells = (uv - 0.5) / scale * 8.0;
        vec2 center = hexCenter(cells);
        vec2 local = cells - center;
        float seed = catalogHash(center + 7.0);
        vec2 turned = rotatePoint(local, (seed - 0.5) * 4.4 * uWarpB.w);
        vec2 shift = vec2(seed - 0.5, catalogHash(center + 14.0) - 0.5) * 0.24 * uWarpC.x;
        uv = 0.5 + (center + turned) * scale / 8.0 + shift * scale;
        uv = mix(uv, local * vec2(0.85, 0.51) + 0.5, uWarpC.y);
    }
    if (uWarpC.z > 0.0) {
        vec2 point = (uv - 0.5) / scale;
        float core = 1.0 - smoothstep(0.0, 0.28, length(point));
        uv -= point * core * 0.95 * scale * uWarpC.z;
    }
    if (uWarpC.w > 0.0) uv.x = mix(uv.x, min(uv.x, 1.0 - uv.x), uWarpC.w);
    if (enabledPack(uWarpD) || uEdgeC.y > 0.0) {
        vec2 point = (uv - 0.5) / scale;
        float radius = length(point);
        if (uWarpD.x > 0.0) {
            float lens = 1.0 - smoothstep(0.31, 0.42, radius);
            uv += point * (0.46 * lens * uWarpD.x) * scale;
        }
        if (uWarpD.y > 0.0) uv -= point * (0.87 * (1.0 - smoothstep(0.0, 0.72, radius)) * uWarpD.y) * scale;
        if (uWarpD.z > 0.0) {
            vec2 blocks = vec2(max(10.0, 83.0 - 68.0 * uWarpD.z)) / scale;
            vec2 snapped = (floor(uv * blocks) + 0.5) / blocks;
            uv = mix(uv, snapped, uWarpD.z * (1.0 - smoothstep(0.38, 0.54, radius)));
        }
        if (uWarpD.w > 0.0 && radius > 0.0001) {
            float angle = atan(point.y, point.x);
            uv = mix(uv, vec2(fract(angle / (2.0 * catalogPi) + 0.5), min(radius * 1.6, 1.0)), uWarpD.w);
        }
        if (uEdgeC.y > 0.0) {
            vec2 noise = vec2(catalogHash(floor(uv * uSize / 2.0)), catalogHash(floor(uv * uSize / 2.0) + 8.7)) - 0.5;
            vec2 edgeStep = scale * 0.004;
            float detail = abs(dot(texture2D(uFrame, uv + edgeStep).rgb - texture2D(uFrame, uv - edgeStep).rgb, uLuma));
            uv += noise * scale * (0.045 * uEdgeC.y * smoothstep(0.015, 0.16, detail));
        }
    }
    return uv;
}

vec4 catalogBox(vec2 uv, vec2 stepSize, vec4 middle) {
    vec4 sum = middle;
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            if (x != 0 || y != 0) sum += texture2D(uFrame, uv + vec2(float(x), float(y)) * stepSize);
        }
    }
    return sum / 9.0;
}

vec4 catalogDisc(vec2 uv, vec2 spread, vec4 middle) {
    vec4 sum = middle;
    for (int i = 0; i < 8; i++) {
        float angle = float(i) * 0.78539816;
        sum += texture2D(uFrame, uv + vec2(cos(angle), sin(angle)) * spread);
    }
    return sum / 9.0;
}

vec3 luminousTrail(vec2 uv, vec2 delta) {
    vec3 light = vec3(0.0);
    for (int i = 1; i <= 6; i++) light += highlights(uv + delta * (float(i) / 6.0));
    return light / 6.0;
}

vec4 catalogBlur(vec4 color, vec2 uv, vec2 scale) {
    if (uBlurA.x > 0.0) color = mix(color, catalogBox(uv, 0.032 * scale * uBlurA.x, color), uBlurA.x);
    if (uBlurA.y > 0.0) {
        vec2 direction = (0.5 - uv) * uBlurA.y * 0.74;
        vec3 streak = vec3(0.0);
        for (int i = 0; i < 7; i++) {
            vec2 offset = direction * (float(i) / 6.0);
            streak += vec3(texture2D(uFrame, uv + 1.2 * offset).r,
                texture2D(uFrame, uv + 0.85 * offset).g, texture2D(uFrame, uv + 0.5 * offset).b);
        }
        color.rgb = mix(color.rgb, streak / 7.0, uBlurA.y);
    }
    if (max(uBlurA.z, uBlurB.y) > 0.0) {
        float radius = length((vTexCoord - 0.5) / scale);
        float inside = max(uBlurA.z * (1.0 - smoothstep(0.1, 0.58, radius)),
            uBlurB.y * (1.0 - smoothstep(0.24, 0.34, radius)));
        color = mix(color, catalogDisc(uv, 0.052 * scale * inside, color), inside);
    }
    if (uBlurA.w > 0.0) color = mix(color, catalogDisc(uv, 0.043 * scale * uBlurA.w, color), uBlurA.w);
    if (uBlurB.x > 0.0) color.rgb += luminousTrail(uv, vec2(-0.28, 0.08) * scale) * uBlurB.x * 0.78;
    if (uBlurB.z > 0.0) {
        vec4 smear = color * 7.0;
        for (int i = 1; i <= 6; i++) smear += texture2D(uFrame, uv - vec2(0.034, 0.013) *
            scale * float(i) * uBlurB.z) * (7.0 - float(i));
        color = mix(color, smear / 28.0, uBlurB.z);
    }
    if (uBlurB.w > 0.0) {
        vec2 point = (uv - 0.5) / scale;
        vec3 light = vec3(0.0);
        for (int i = 1; i <= 6; i++) light += highlights(0.5 + rotatePoint(point, 0.11 * float(i)) * scale);
        color.rgb += light * (0.14 * uBlurB.w);
    }
    if (uBlurC.x > 0.0) {
        float band = sin(floor(vTexCoord.y * 24.0) * 11.0);
        vec4 trail = directionalBlur(uv, vec2(0.038 * band, 0.0) * scale * uBlurC.x);
        color = mix(color, trail, uBlurC.x * abs(band));
    }
    if (uBlurC.y > 0.0) {
        vec3 soft = catalogDisc(uv, 0.009 * scale, color).rgb;
        color.rgb = max(color.rgb + (color.rgb - soft) * 1.8 * uBlurC.y, 0.0);
    }
    if (uBlurC.z > 0.0) {
        vec4 curve = vec4(0.0);
        for (int i = -3; i <= 3; i++) {
            float t = float(i) / 3.0;
            vec2 offset = vec2(t * 0.1, t * t * sin(uv.x * 17.0) * 0.11) * scale * uBlurC.z;
            curve += texture2D(uFrame, uv + offset);
        }
        color = mix(color, curve / 7.0, uBlurC.z);
    }
    if (uBlurC.w > 0.0) color.rgb += luminousTrail(uv, (0.5 - uv) * 0.76) * uBlurC.w * 0.95;
    return color;
}

vec3 catalogColor(vec3 color, vec2 uv, vec2 scale) {
    if (uToneA.x > 0.0) color = max((color - 0.42) * (1.0 + 0.65 * uToneA.x) + 0.42 + 0.18 * uToneA.x, 0.0);
    if (uToneA.y > 0.0) {
        vec2 d = 0.006 * scale;
        float slope = dot(texture2D(uFrame, uv + d).rgb - texture2D(uFrame, uv - d).rgb, uLuma);
        color *= clamp(1.0 + slope * 3.5 * uToneA.y, 0.35, 1.9);
    }
    if (uToneA.z > 0.0) {
        float tone = clamp(dot(color, uLuma), 0.0, 1.0);
        color += mix(vec3(-0.07, 0.06, 0.17), vec3(0.15, 0.06, -0.09), tone) * uToneA.z;
    }
    if (uToneA.w > 0.0) color *= mix(vec3(1.0), vec3(1.29, 1.03, 0.64), uToneA.w);
    if (uToneB.x > 0.0) {
        float tone = dot(color, uLuma);
        vec3 tuned = mix(vec3(tone), color, 1.45) * vec3(1.16, 0.98, 0.85);
        color = mix(color, tuned, uToneB.x);
    }
    if (uToneB.y > 0.0) color = mix(color, dot(color, uLuma) * vec3(0.17, 1.13, 1.50), uToneB.y);
    if (uToneB.z > 0.0) color = pow(max(color, 0.0) * exp2(1.65 * uToneB.z), vec3(1.0 - 0.54 * uToneB.z));
    if (uToneB.w > 0.0) {
        vec3 lower = mix(vec3(0.12, 0.14, 0.64), vec3(0.13, 0.82, 0.55), vTexCoord.x);
        vec3 upper = mix(vec3(0.82, 0.21, 0.51), vec3(1.0, 0.79, 0.21), vTexCoord.x);
        color = mix(color, mix(lower, upper, vTexCoord.y), uToneB.w);
    }
    if (uToneC.x > 0.0) {
        float tone = clamp(dot(color, uLuma), 0.0, 1.0);
        vec3 mapped = mix(vec3(0.09, 0.025, 0.27), vec3(0.14, 0.75, 0.67), smoothstep(0.0, 0.57, tone));
        mapped = mix(mapped, vec3(1.0, 0.91, 0.43), smoothstep(0.52, 1.0, tone));
        color = mix(color, mapped, uToneC.x);
    }
    if (uToneC.y > 0.0) {
        float gradient = smoothstep(0.10, 0.9, vTexCoord.x * 0.72 + vTexCoord.y * 0.28);
        color = mix(color, color * 0.5 + vec3(0.52, 0.10, 0.74), gradient * uToneC.y);
    }
    if (uToneC.z > 0.0) {
        float tone = clamp(dot(color, uLuma), 0.0, 1.0);
        float lift = 0.17 * (1.0 - smoothstep(0.05, 0.48, tone)) - 0.2 * smoothstep(0.49, 1.0, tone);
        color += lift * uToneC.z;
    }
    if (uToneC.w > 0.0) {
        float heat = smoothstep(0.1, 0.78, dot(color, uLuma));
        color += vec3(0.54, 0.19, -0.14) * heat * uToneC.w;
    }
    if (uToneD.x > 0.0) color = mix(color, 1.0 - clamp(color, 0.0, 1.0), uToneD.x);
    if (uToneD.y > 0.0) {
        float tone = dot(color, uLuma);
        vec3 palette = mix(vec3(0.10, 0.05, 0.22), vec3(0.16, 0.30, 0.78), step(0.23, tone));
        palette = mix(palette, vec3(0.85, 0.30, 0.55), step(0.48, tone));
        palette = mix(palette, vec3(1.0, 0.88, 0.57), step(0.73, tone));
        color = mix(color, palette, uToneD.y);
    }
    if (uToneD.z > 0.0) {
        float green = smoothstep(0.005, 0.22, color.g - max(color.r, color.b));
        vec3 replacement = dot(color, uLuma) * vec3(1.48, 0.48, 1.83);
        color = mix(color, replacement, green * uToneD.z);
    }
    if (uToneD.w > 0.0) {
        float tone = dot(color, uLuma);
        float spread = max(color.r, max(color.g, color.b)) - min(color.r, min(color.g, color.b));
        color = mix(vec3(tone), color, 1.0 + (1.36 - clamp(spread, 0.0, 1.0)) * uToneD.w);
    }
    if (uToneE.x > 0.0) color = mix(color, vec3(0.05, 0.62, 0.93), uToneE.x);
    if (uToneE.y > 0.0) {
        float tone = clamp(dot(color, uLuma), 0.0, 1.0);
        vec3 spectrum = 0.5 + 0.49 * cos(2.0 * catalogPi * (tone + vec3(0.0, 0.67, 0.33)));
        color = mix(color, spectrum, uToneE.y);
    }
    return max(color, 0.0);
}

vec3 catalogLighting(vec3 color, vec2 uv, vec2 scale) {
    if (max(uToneE.z, max(uToneE.w, uShadowPack.w)) > 0.0) {
        vec3 halo = catalogDisc(uv, 0.033 * scale, vec4(color, 1.0)).rgb;
        float tone = dot(halo, uLuma);
        color *= 1.0 - uToneE.z * 0.64 * (1.0 - smoothstep(0.06, 0.64, tone));
        color += halo * vec3(0.92, 0.65, 0.36) * (smoothstep(0.40, 0.91, tone) * uToneE.w);
        color = mix(color, 1.0 - (1.0 - color) * (1.0 - 0.62 * halo), uShadowPack.w * 0.64);
    }
    if (max(uShadowPack.x, uShadowPack.y) > 0.0) {
        float receiver = 1.0 - smoothstep(0.26, 0.76, dot(color, uLuma));
        float shadow = 0.0;
        for (int i = 1; i <= 6; i++) {
            float t = float(i) / 6.0;
            if (uShadowPack.x > 0.0) {
                float caster = dot(texture2D(uFrame, uv - vec2(0.22, -0.16) * scale * t).rgb, uLuma);
                shadow = max(shadow, smoothstep(0.35, 0.78, caster) * uShadowPack.x);
            }
            if (uShadowPack.y > 0.0) {
                float caster = dot(texture2D(uFrame, mix(uv, vec2(0.5), t * 0.85)).rgb, uLuma);
                shadow = max(shadow, smoothstep(0.28, 0.75, caster) * uShadowPack.y);
            }
        }
        color *= 1.0 - max(0.18 * max(uShadowPack.x, uShadowPack.y), 0.76 * receiver * shadow);
    }
    if (uShadowPack.z > 0.0) {
        vec2 focal = vec2(0.56, 0.62);
        color += luminousTrail(uv, (focal - uv) * 0.9) * (1.33 * uShadowPack.z);
    }
    return color;
}

float printDot(vec2 point, float angle, float ink) {
    vec2 dotCenter = fract(rotatePoint(point, angle)) - 0.5;
    return 1.0 - smoothstep(0.12 + 0.42 * ink, 0.20 + 0.42 * ink, length(dotCenter));
}

vec3 catalogEdges(vec3 color, vec2 uv, vec2 scale) {
    float tone = clamp(dot(color, uLuma), 0.0, 1.0);
    if (uEdgeA.x > 0.0) {
        vec2 point = vTexCoord / scale * 104.0;
        vec3 ink = clamp(1.0 - color, 0.0, 1.0);
        float black = min(ink.r, min(ink.g, ink.b));
        vec3 cmy = vec3(printDot(point, 0.26, ink.r), printDot(point, 1.31, ink.g), printDot(point, 0.0, ink.b));
        vec3 printed = (1.0 - cmy * 0.9) * (1.0 - printDot(point, 0.78, black) * black);
        color = mix(color, printed, uEdgeA.x);
    }
    if (max(uEdgeA.y, uEdgeA.z) > 0.0) {
        float bands = fract(tone * 13.0);
        float contour = 1.0 - smoothstep(0.02, 0.16, min(bands, 1.0 - bands));
        vec3 colorLine = 0.50 + 0.49 * cos(2.0 * catalogPi * (tone + vec3(0.0, 0.65, 0.32)));
        color = mix(color, mix(color * 0.7, colorLine, contour), uEdgeA.y);
        color = mix(color, mix(vec3(0.96, 0.93, 0.86), vec3(0.11, 0.07, 0.31), contour), uEdgeA.z);
    }
    if (max(uEdgeA.w, max(max(uEdgeB.x, uEdgeB.y), max(uEdgeB.z, max(uEdgeC.x, max(uEdgeC.z, uEdgeC.w))))) > 0.0) {
        vec2 delta = scale * 0.0065;
        vec3 west = texture2D(uFrame, uv - vec2(delta.x, 0.0)).rgb;
        vec3 east = texture2D(uFrame, uv + vec2(delta.x, 0.0)).rgb;
        vec3 north = texture2D(uFrame, uv + vec2(0.0, delta.y)).rgb;
        vec3 south = texture2D(uFrame, uv - vec2(0.0, delta.y)).rgb;
        vec2 normal = vec2(dot(east - west, uLuma), dot(north - south, uLuma));
        float edge = smoothstep(0.012, 0.25, length(normal));
        color = mix(color, color + edge * vec3(0.51, 0.68, 0.90), uEdgeA.w);
        float electric = smoothstep(0.15, 0.89, catalogNoise(vTexCoord / scale * 91.0 + uTime * 5.5));
        color += uEdgeB.x * edge * (0.25 + 1.1 * electric) * vec3(0.74, 0.92, 1.0);
        color = mix(color, vec3(0.97 - 0.9 * edge), uEdgeB.y);
        float band = 1.0 - smoothstep(0.01, 0.21, abs(vTexCoord.y - fract(uTime * 0.4)));
        color = mix(color, color * 0.55 + vec3(0.08, 0.37, 0.96) * (0.22 + edge * band), uEdgeB.z);
        float inside = smoothstep(0.18, 0.83, tone) * edge;
        color += vec3(0.67, 0.85, 1.0) * (inside * uEdgeC.x);
        color = mix(color, clamp(color * (1.0 + 2.1 * (normal.x + normal.y)) + edge * 0.06, 0.0, 1.0), uEdgeC.z);
        color = mix(color, (west + east + north + south) * 0.25, uEdgeC.w * edge);
    }
    if (uEdgeB.w > 0.0) {
        float phase = fract((vTexCoord.x / scale.x + vTexCoord.y / scale.y) * 90.0);
        float ink = 1.0 - smoothstep(1.0 - tone, 1.08 - tone, phase);
        color = mix(color, mix(vec3(0.08, 0.12, 0.23), vec3(0.98, 0.92, 0.82), 1.0 - ink), uEdgeB.w);
    }
    return max(color, 0.0);
}

vec4 catalogFinish(vec4 color, vec2 uv, vec2 scale) {
    if (enabledPack(uBlurA) || enabledPack(uBlurB) || enabledPack(uBlurC)) color = catalogBlur(color, uv, scale);
    if (enabledPack(uToneA) || enabledPack(uToneB) || enabledPack(uToneC) || enabledPack(uToneD) || enabledPack(uToneE)) {
        color.rgb = catalogColor(color.rgb, uv, scale);
    }
    if (max(uToneE.z, uToneE.w) > 0.0 || enabledPack(uShadowPack)) color.rgb = catalogLighting(color.rgb, uv, scale);
    if (enabledPack(uEdgeA) || enabledPack(uEdgeB) || enabledPack(uEdgeC)) color.rgb = catalogEdges(color.rgb, uv, scale);
    return color;
}
"""
