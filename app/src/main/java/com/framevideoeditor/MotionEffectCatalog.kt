package com.framevideoeditor

import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.UnstableApi

private data class ShaderPack(val name: String, val category: EffectCategory, val effects: List<FinishEffect>)

private val motionPacks = listOf(
    ShaderPack("uPatternA", EffectCategory.Procedural, listOf(FinishEffect.ContourStrips, FinishEffect.Dots, FinishEffect.EnergyBeam, FinishEffect.FractalRidges)),
    ShaderPack("uPatternB", EffectCategory.Procedural, listOf(FinishEffect.Grid, FinishEffect.Grunge, FinishEffect.HexagonArray, FinishEffect.Iridescence)),
    ShaderPack("uPatternC", EffectCategory.Procedural, listOf(FinishEffect.LensFlare, FinishEffect.Lightning, FinishEffect.Noise, FinishEffect.OminoDiffusion)),
    ShaderPack("uPatternD", EffectCategory.Procedural, listOf(FinishEffect.RadialRays, FinishEffect.Ribbon, FinishEffect.SimpleStarfield, FinishEffect.Star)),
    ShaderPack("uPatternE", EffectCategory.Procedural, listOf(FinishEffect.Starfield, FinishEffect.Stripes, FinishEffect.Turbulence, FinishEffect.VoronoiCells)),
    ShaderPack("uMoveA", EffectCategory.Motion, listOf(FinishEffect.AutoShake, FinishEffect.MoveAlongPath, FinishEffect.Offset, FinishEffect.Oscillate)),
    ShaderPack("uMoveB", EffectCategory.Motion, listOf(FinishEffect.PulseSize, FinishEffect.RandomDisplacement, FinishEffect.RandomJitter, FinishEffect.RasterTransform)),
    ShaderPack("uMoveC", EffectCategory.Motion, listOf(FinishEffect.ScaleAssist, FinishEffect.Spin, FinishEffect.StretchAxis, FinishEffect.Swing)),
    ShaderPack("uRepeatA", EffectCategory.Repeat, listOf(FinishEffect.GridRepeat, FinishEffect.LinearRepeat, FinishEffect.RadialRepeat, FinishEffect.Repeat)),
    ShaderPack("uRepeatB", EffectCategory.Repeat, listOf(FinishEffect.RepeatAlongPath, FinishEffect.ScatterField, FinishEffect.ScatterRepeat)),
    ShaderPack("uMatteA", EffectCategory.Matte, listOf(FinishEffect.AdvancedChromaKey, FinishEffect.ChromaKeyFx, FinishEffect.KeySpillCleaner, FinishEffect.LumaKey)),
    ShaderPack("uMatteB", EffectCategory.Matte, listOf(FinishEffect.LumaStamper, FinishEffect.MatteChoker, FinishEffect.MatteFringe, FinishEffect.RadialWipe)),
    ShaderPack("uMatteC", EffectCategory.Matte, listOf(FinishEffect.SolidMatte, FinishEffect.Wipe))
)

internal val modelEffects = listOf(
    FinishEffect.ModelBox, FinishEffect.ModelCube, FinishEffect.ModelCylinder,
    FinishEffect.ModelEllipsoid, FinishEffect.FlipLayer, FinishEffect.ModelHeart,
    FinishEffect.ModelHexagonalPrism, FinishEffect.ModelHollowBox, FinishEffect.ModelOctahedron,
    FinishEffect.PageCurl, FinishEffect.ModelPyramid, FinishEffect.RasterExtrude,
    FinishEffect.ModelRing, FinishEffect.Spherize, FinishEffect.StarPolyhedron, FinishEffect.StarPrism,
    FinishEffect.ThreeAxisCross, FinishEffect.ModelTorus, FinishEffect.Tunnel
)
internal val motionCatalogEffects = (motionPacks.flatMap { it.effects } + modelEffects).toSet()
internal fun Iterable<FinishEffect>.motionCatalogGroups(): Set<EffectCategory> =
    filter { it in motionCatalogEffects }.mapTo(mutableSetOf()) { it.category }

internal fun motionCatalogGroups(look: VideoLook, curves: EditCurves): Set<EffectCategory> =
    (look.strengths.keys + curves.keys.mapNotNull { it.effect }).motionCatalogGroups()

internal fun activeModel(strengths: Map<FinishEffect, Float>): Pair<Int, Float> {
    var mode = -1
    var amount = 0f
    modelEffects.forEachIndexed { index, effect ->
        val strength = strengths[effect] ?: 0f
        if (strength >= amount && strength > 0f) {
            mode = index
            amount = strength
        }
    }
    return mode to amount
}

@UnstableApi
internal fun GlProgram.bindMotionCatalog(groups: Set<EffectCategory>, strengths: Map<FinishEffect, Float>, seconds: Float) {
    motionPacks.filter { it.category in groups }.forEach { pack ->
        setFloatsUniform(pack.name, FloatArray(4) { index ->
            pack.effects.getOrNull(index)?.let { strengths[it] } ?: 0f
        })
    }
    if (EffectCategory.Model in groups) {
        val (mode, amount) = activeModel(strengths)
        setFloatsUniform("uModel", floatArrayOf(mode.toFloat(), amount))
    }
    if (groups.any { it != EffectCategory.Matte }) setFloatUniform("uEffectClock", seconds)
}

internal fun String.withMotionCatalog(groups: Set<EffectCategory>): String {
    if (groups.isEmpty()) return this
    val uniforms = buildList {
        if (groups.any { it != EffectCategory.Matte }) add("uniform float uEffectClock;")
        if (EffectCategory.Model in groups) add("uniform vec2 uModel;")
        motionPacks.filter { it.category in groups }.forEach { add("uniform vec4 ${it.name};") }
    }
    val functions = buildList {
        if (groups.any { it != EffectCategory.Matte }) add(MOTION_COMMON)
        if (EffectCategory.Motion in groups) add(MOTION_TRANSFORM)
        if (EffectCategory.Procedural in groups) add(MOTION_PROCEDURAL)
        if (EffectCategory.Repeat in groups) add(MOTION_REPEAT)
        if (EffectCategory.Model in groups) add(MODEL_SHADER)
        if (EffectCategory.Matte in groups) add(MATTE_SHADER)
    }
    val sampling = buildList {
        if (EffectCategory.Motion in groups) add("color *= motionFrameMask(uv);")
        if (EffectCategory.Repeat in groups) add("color = repeatEffects(color, uv, shortSide / uSize);")
        if (EffectCategory.Model in groups) add("if (uModel.y > 0.0) color = renderModel(color, uv, shortSide / uSize);")
    }
    return replace("// MOTION_UNIFORMS", uniforms.joinToString("\n"))
        .replace("// MOTION_FUNCTIONS", functions.joinToString("\n"))
        .replace("// MOTION_WARP", if (EffectCategory.Motion in groups) "uv = moveClipUv(uv, shortSide / uSize);" else "")
        .replace("// MOTION_SAMPLE", sampling.joinToString("\n"))
        .replace("// MOTION_FINISH", if (EffectCategory.Procedural in groups) "color.rgb = proceduralEffects(color.rgb, uv, frameScale);" else "")
        .replace("// MOTION_MATTE", if (EffectCategory.Matte in groups) "color = motionMatte(color, uv, shortSide);" else "")
}

internal const val MOTION_COMMON = """
const float motionPi = 3.14159265;

float motionHash(vec2 p) {
    p = fract(p * vec2(0.1031, 0.1030));
    p += dot(p, p.yx + 19.19);
    return fract(p.x * p.y);
}
vec2 motionRandom(vec2 p) {
    return vec2(motionHash(p), motionHash(p + vec2(17.1, 29.3)));
}
vec2 motionRotate(vec2 p, float a) {
    float c = cos(a);
    float s = sin(a);
    return vec2(p.x * c - p.y * s, p.x * s + p.y * c);
}
float motionNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(motionHash(i), motionHash(i + vec2(1.0, 0.0)), f.x),
        mix(motionHash(i + vec2(0.0, 1.0)), motionHash(i + 1.0), f.x), f.y);
}
float motionCloud(vec2 p) {
    return (0.56 * motionNoise(p) + 0.28 * motionNoise(p * 2.14) + 0.16 * motionNoise(p * 4.61));
}
float motionLine(float distance, float width) {
    return 1.0 - smoothstep(width * 0.48, width, abs(distance));
}
float motionInside(vec2 uv) {
    vec2 edges = min(uv, 1.0 - uv);
    return smoothstep(-0.002, 0.002, min(edges.x, edges.y));
}
"""

internal const val MOTION_TRANSFORM = """
vec2 moveClipUv(vec2 uv, vec2 scale) {
    float t = uEffectClock;
    if (uMoveA.x > 0.0) {
        vec2 shake = vec2(sin(t * 27.0) + 0.51 * sin(t * 57.0), sin(t * 31.0) - 0.42 * cos(t * 47.0));
        uv -= 0.034 * uMoveA.x * scale * shake;
        uv = 0.5 + motionRotate((uv - 0.5) / scale, 0.12 * uMoveA.x * sin(t * 19.0)) * scale;
    }
    if (uMoveA.y > 0.0) uv -= vec2(0.23 * cos(t * 2.1), 0.16 * sin(t * 4.2)) * scale * uMoveA.y;
    if (uMoveA.z > 0.0) uv = fract(uv + vec2(0.32, -0.14) * uMoveA.z);
    if (uMoveA.w > 0.0) uv -= vec2(sin(t * 4.0), 0.27 * cos(t * 4.0)) * 0.19 * uMoveA.w * scale;
    if (uMoveB.x > 0.0) uv = 0.5 + (uv - 0.5) / (1.0 + 0.32 * sin(t * 4.6) * uMoveB.x);
    if (uMoveB.y > 0.0) uv += (motionRandom(vec2(floor(t * 3.4), 28.0)) - 0.5) * 0.58 * scale * uMoveB.y;
    if (uMoveB.z > 0.0) uv += (motionRandom(vec2(floor(t * 22.0), 61.0)) - 0.5) * 0.17 * scale * uMoveB.z;
    if (uMoveB.w > 0.0) {
        vec2 raster = motionRotate((uv - 0.5) / scale, -0.74 * uMoveB.w) * scale;
        vec2 lattice = max(vec2(1.0), uSize / (1.0 + 8.0 * uMoveB.w));
        uv = (floor((0.5 + raster / (1.0 + 0.38 * uMoveB.w)) * lattice) + 0.5) / lattice;
    }
    if (uMoveC.x > 0.0) uv = 0.5 + (uv - 0.5) / (1.0 + (0.2 + 0.14 * cos(t * 3.0)) * uMoveC.x);
    if (uMoveC.y > 0.0) uv = 0.5 + motionRotate((uv - 0.5) / scale, t * 4.8 * uMoveC.y) * scale;
    if (uMoveC.z > 0.0) {
        vec2 point = motionRotate((uv - 0.5) / scale, 0.68);
        point /= vec2(1.0 + 1.9 * uMoveC.z, max(0.45, 1.0 - 0.43 * uMoveC.z));
        uv = 0.5 + motionRotate(point, -0.68) * scale;
    }
    if (uMoveC.w > 0.0) {
        vec2 pivot = vec2(0.5, 0.92);
        uv = pivot + motionRotate((uv - pivot) / scale, 0.82 * sin(t * 2.8) * uMoveC.w) * scale;
    }
    return uv;
}

float motionFrameMask(vec2 uv) {
    return (any(greaterThan(max(max(uMoveA,uMoveB),uMoveC),vec4(0.0)))) ? motionInside(uv) : 1.0;
}
"""

internal const val MOTION_PROCEDURAL = """
float proceduralStars(vec2 point, float density, float drift) {
    vec2 p = point * density + vec2(uEffectClock * drift, -uEffectClock * drift * .31);
    vec2 tile = floor(p);
    vec2 center = 0.2 + 0.6 * motionRandom(tile);
    float seed = motionHash(tile + 3.2);
    return step(0.77, seed) * motionLine(length(fract(p) - center), 0.04 + 0.11 * seed);
}
float proceduralBurst(vec2 p, float lengthScale) {
    float distance = length(p);
    if (distance < 0.001) return 1.0;
    float angle = atan(p.y, p.x);
    float rays = pow(abs(cos(angle * 4.0)), 22.0);
    return exp(-distance * 21.0 / lengthScale) + rays * exp(-distance * 8.0 / lengthScale) * 0.75;
}

vec3 proceduralEffects(vec3 color, vec2 uv, vec2 scale) {
    if (!any(greaterThan(max(max(uPatternA,uPatternB),max(max(uPatternC,uPatternD),uPatternE)),vec4(0.0)))) return color;
    vec2 p = (vTexCoord - 0.5) / scale;
    float t = uEffectClock;
    if (uPatternA.x > 0.0) {
        float ridges = abs(sin(p.y * 69.0 + 3.8 * exp(-9.0 * dot(p,p)) + t * 1.1));
        color = mix(color, mix(vec3(0.025, 0.15, 0.40), vec3(0.28, 0.70, 1.0), pow(ridges, 2.2)), uPatternA.x);
    }
    if (uPatternA.y > 0.0) {
        vec2 cell = p * 14.0;
        vec2 random = motionRandom(floor(cell));
        float dotAlpha = motionLine(length(fract(cell) - (0.21 + 0.58 * random)), 0.075 + .18 * random.y);
        color = mix(color, mix(vec3(.24,.63,1.0), vec3(1.0,.82,.42), random.x), uPatternA.y * dotAlpha);
    }
    if (uPatternA.z > 0.0) {
        float beamA = motionLine(p.y - 0.9 * p.x, .09);
        float beamB = motionLine(p.y + 1.15 * p.x, .10);
        float core = max(motionLine(p.y - .9 * p.x,.022), motionLine(p.y + 1.15 * p.x,.022));
        color += (beamA * vec3(.08,.65,1.0) + beamB * vec3(.62,.20,1.0) + core * .62) * uPatternA.z;
    }
    if (uPatternA.w > 0.0) {
        float ridge = 1.0 - abs(2.0 * motionCloud(p * 9.0 + t * .21) - 1.0);
        color = mix(color, vec3(pow(ridge, 3.15)) * vec3(.66,.83,1.0), uPatternA.w);
    }
    if (uPatternB.x > 0.0) {
        vec2 d = abs(fract((p + 0.015) * 12.0 + 0.5) - 0.5);
        float grid = max(motionLine(d.x,.095), motionLine(d.y,.095));
        color = mix(color, vec3(.65,.91,1.0), grid * uPatternB.x);
    }
    if (uPatternB.y > 0.0) {
        float blotch = motionCloud(p * 15.0) * 0.78 + motionHash(floor(p * 145.0)) * .22;
        color = mix(color, color * (0.34 + blotch) + (blotch - 0.42) * vec3(.21,.13,.09), uPatternB.y);
    }
    if (uPatternB.z > 0.0) {
        vec2 point = p * 10.0;
        vec2 spacing = vec2(1.0,1.73205);
        vec2 a = (floor(point / spacing) + .5) * spacing;
        vec2 b = floor(point / spacing + .5) * spacing;
        vec2 nearest = distance(point,a) < distance(point,b) ? a : b;
        float ink = motionHash(nearest);
        color = mix(color, mix(vec3(.06,.19,.70), vec3(.63,.95,1.0), ink), uPatternB.z);
    }
    if (uPatternB.w > 0.0) {
        float sheen = motionCloud(p * 5.0 + vec2(.31*t,-.12*t));
        vec3 pearl = 0.62 + .37 * cos(2.0 * motionPi * (sheen + vec3(0.0,.31,.66)));
        color = mix(color, color * .34 + pearl * .73, uPatternB.w);
    }
    if (uPatternC.x > 0.0) {
        vec2 focal = vec2(-.23,-.13) + .023 * vec2(sin(t),cos(t * .89));
        vec3 flare = proceduralBurst(p - focal, 2.6) * vec3(.60,.87,1.0);
        for (int i = 1; i <= 4; i++) {
            float index = float(i);
            float ghost = motionLine(length(p + focal * index * .45), .11 - index * .014);
            flare += ghost * vec3(.10,.24,.35) * (1.0 - .11 * index);
        }
        color += flare * uPatternC.x;
    }
    if (uPatternC.y > 0.0) {
        float x = p.x;
        float jump = motionNoise(vec2(x * 44.0, floor(t * 11.0))) - 0.5;
        float bolt = motionLine(p.y + .68*x - .18*jump, .035);
        float branch = motionLine(p.y + .33*x - .20*jump - .04, .024) * step(0.0, x);
        color += vec3(.27,.62,1.0) * (1.30 * bolt + .48 * branch) * uPatternC.y;
    }
    if (uPatternC.z > 0.0) {
        float noise = motionHash(floor(vTexCoord * uSize) + floor(t * 17.0));
        color += (noise - 0.5) * .64 * uPatternC.z;
    }
    if (uPatternC.w > 0.0) {
        vec2 drift = vec2(motionCloud(p * 8.0 + t *.6), motionCloud(p * 8.0 - t *.42 + 6.0)) - .5;
        vec3 smear = texture2D(uFrame, uv + drift * .34 * scale).rgb;
        color = mix(color, mix(color, smear, .83), uPatternC.w);
    }
    if (uPatternD.x > 0.0) {
        float angle = length(p) > 0.001 ? atan(p.y,p.x) : 0.0;
        float ray = smoothstep(-0.08, .08, sin(angle * 10.0 + t * .7));
        color = mix(color, mix(vec3(.04,.29,.82), vec3(.90,.98,1.0), ray), uPatternD.x);
    }
    if (uPatternD.y > 0.0) {
        float a = motionLine(p.y - sin(p.x * 4.6 + t) * .16, .11);
        float b = motionLine(p.y + sin(p.x * 5.3 - t * .8) * .16 + .09, .075);
        color += (a * vec3(.43,.10,.87) + b * vec3(.03,.45,.91)) * uPatternD.y;
    }
    if (uPatternD.z > 0.0) color += vec3(proceduralStars(p, 22.0, .67)) * uPatternD.z;
    if (uPatternD.w > 0.0) color += vec3(.60,.86,1.0) * proceduralBurst(p - vec2(.04,-.02), 3.0) * 2.0 * uPatternD.w;
    if (uPatternE.x > 0.0) {
        float depth = proceduralStars(p, 14.0, 1.3) + .62 * proceduralStars(p, 31.0,.37)
            + .32 * proceduralStars(p, 57.0,.095);
        color += (vec3(.54,.72,1.0) * depth + motionCloud(p*4.0) * vec3(.038,.088,.19)) * uPatternE.x;
    }
    if (uPatternE.y > 0.0) {
        float stripe = smoothstep(.44,.53,fract((p.x + p.y) * 8.0 + .21));
        color = mix(color, mix(vec3(.05,.36,.89), vec3(.94,.97,1.0), stripe), uPatternE.y);
    }
    if (uPatternE.z > 0.0) {
        float clouds = motionCloud(p*6.5 + vec2(t*.22, t*-.15));
        color = mix(color, vec3(clouds) * vec3(.80,.93,1.0), uPatternE.z);
    }
    if (uPatternE.w > 0.0) {
        vec2 cells = p * 8.0;
        vec2 tile = floor(cells);
        float best = 10.0;
        float ink = 0.0;
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                vec2 id = tile + vec2(float(x),float(y));
                vec2 delta = id + motionRandom(id) - cells;
                float distance = dot(delta,delta);
                if (distance < best) {
                    best = distance;
                    ink = motionHash(id + 16.0);
                }
            }
        }
        color = mix(color, vec3(.13 + .82*ink), uPatternE.w);
    }
    return max(color, 0.0);
}
"""

internal const val MOTION_REPEAT = """
vec4 stampClip(vec2 point, vec2 center, float width, vec2 scale) {
    vec2 sampleAt = 0.5 + (point - center) * scale / width;
    return texture2D(uFrame, clamp(sampleAt, 0.0, 1.0)) * motionInside(sampleAt);
}
vec4 stampOver(vec4 underlying, vec4 next) {
    return next + underlying * (1.0 - next.a);
}
vec4 repeatEffects(vec4 frame, vec2 uv, vec2 scale) {
    vec2 point = (uv - 0.5) / scale;
    if (uRepeatA.x > 0.0) frame = mix(frame, texture2D(uFrame, fract(uv * 4.0)), uRepeatA.x);
    if (uRepeatA.y > 0.0) {
        vec4 row = vec4(0.0);
        for (int i = -2; i <= 2; i++) row = stampOver(row, stampClip(point, vec2(0.16,-0.16) * float(i), 0.19, scale));
        frame = mix(frame, row, uRepeatA.y);
    }
    if (uRepeatA.z > 0.0) {
        vec4 ring = vec4(0.0);
        for (int i = 0; i < 8; i++) {
            vec2 center = motionRotate(vec2(0.32,0.0), float(i)*motionPi/4.0);
            ring = stampOver(ring, stampClip(point, center, .16, scale));
        }
        frame = mix(frame, ring, uRepeatA.z);
    }
    if (uRepeatA.w > 0.0) {
        vec2 cell = uv * vec2(3.0,4.0);
        cell.x += mod(floor(cell.y), 2.0) * 0.5;
        vec4 band = texture2D(uFrame, fract(cell));
        band.rgb *= 1.0 - 0.13 * mod(floor(cell.x) + floor(cell.y), 3.0);
        frame = mix(frame, band, uRepeatA.w);
    }
    if (uRepeatB.x > 0.0) {
        vec4 path = vec4(0.0);
        for (int i = 0; i < 12; i++) {
            float phase = float(i)*2.0*motionPi/12.0;
            float wave = sin(phase);
            vec2 center = 0.019 * vec2(16.0*wave*wave*wave,
                13.0*cos(phase)-5.0*cos(2.0*phase)-2.0*cos(3.0*phase)-cos(4.0*phase));
            path = stampOver(path, stampClip(point, center, .125, scale));
        }
        frame = mix(frame, path, uRepeatB.x);
    }
    if (uRepeatB.y > 0.0) {
        vec2 cell = floor(uv * 5.0);
        vec2 offset = (motionRandom(cell) - 0.5) * 0.32;
        vec2 sampleAt = (fract(uv * 5.0) - 0.5 - offset) * 1.9 + 0.5;
        vec4 scatter = texture2D(uFrame, clamp(sampleAt,0.0,1.0)) * motionInside(sampleAt);
        frame = mix(frame, scatter, uRepeatB.y);
    }
    if (uRepeatB.z > 0.0) {
        vec4 scatter = vec4(0.0);
        for (int i = 0; i < 9; i++) {
            vec2 seed = vec2(float(i)+1.0,91.0);
            vec2 center = (motionRandom(seed)-0.5) * 0.84 + 0.025 * sin(seed + uEffectClock);
            scatter = stampOver(scatter, stampClip(point,center, .12 + .13 * motionHash(seed),scale));
        }
        frame = mix(frame, scatter, uRepeatB.z);
    }
    return frame;
}
"""
