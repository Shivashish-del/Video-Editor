package com.framevideoeditor

import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.UnstableApi

private val visibilityA = listOf(FinishEffect.Blink, FinishEffect.BlockDissolve, FinishEffect.Dissolve, FinishEffect.FadeInOut)
private val visibilityB = listOf(FinishEffect.Feather, FinishEffect.Flicker, FinishEffect.PulseOpacity)
private val otherA = listOf(FinishEffect.ChannelRemapHsv, FinishEffect.ChannelRemapRgb, FinishEffect.CopyBackground, FinishEffect.FillBehind)
private val otherB = listOf(FinishEffect.MagnifyBackground)
internal val temporalEffects = setOf(FinishEffect.EchoKeyframes, FinishEffect.TimeQuantization)
internal val outputEffects = (visibilityA + visibilityB + otherA + otherB).toSet()

internal fun Iterable<FinishEffect>.outputCatalogGroups(): Set<EffectCategory> =
    filter { it in outputEffects }.mapTo(mutableSetOf()) { it.category }

internal fun outputCatalogGroups(look: VideoLook, curves: EditCurves): Set<EffectCategory> =
    (look.strengths.keys + curves.keys.mapNotNull { it.effect }).outputCatalogGroups()

internal fun usesTemporalEffects(look: VideoLook, curves: EditCurves): Boolean =
    look.strengths.keys.any { it in temporalEffects } || curves.keys.any { it.effect in temporalEffects }

@UnstableApi
internal fun GlProgram.bindOutputCatalog(groups: Set<EffectCategory>, look: VideoLook, seconds: Float, duration: Float) {
    fun bind(name: String, effects: List<FinishEffect>) {
        setFloatsUniform(name, FloatArray(4) { index -> effects.getOrNull(index)?.let { look.strengths[it] } ?: 0f })
    }
    if (EffectCategory.Visibility in groups) {
        bind("uVisibilityA", visibilityA)
        bind("uVisibilityB", visibilityB)
        setFloatUniform("uOutputTime", seconds)
        setFloatUniform("uOutputDuration", duration)
    }
    if (EffectCategory.Other in groups) {
        bind("uChannelBackground", otherA)
        setFloatUniform("uMagnify", look.strengths[otherB.single()] ?: 0f)
    }
}

internal fun String.withOutputCatalog(groups: Set<EffectCategory>): String {
    if (groups.isEmpty()) return this
    val visibility = EffectCategory.Visibility in groups
    val other = EffectCategory.Other in groups
    val declarations = buildList {
        if (visibility) add("uniform vec4 uVisibilityA; uniform vec4 uVisibilityB; uniform float uOutputTime; uniform float uOutputDuration;")
        if (other) add("uniform vec4 uChannelBackground; uniform float uMagnify;")
    }
    val functions = buildList {
        if (visibility) add(VISIBILITY_SHADER)
        if (other) add(OTHER_SHADER)
    }
    val application = buildList {
        if (other) add("color = applyOther(color, uv, frameScale);")
        if (visibility) add("color *= visibilityAt(vTexCoord, frameScale);")
    }
    return replace("// OUTPUT_UNIFORMS", declarations.joinToString("\n"))
        .replace("// OUTPUT_FUNCTIONS", functions.joinToString("\n"))
        .replace("// OUTPUT_APPLY", application.joinToString("\n"))
}

internal const val VISIBILITY_SHADER = """
float visibilityHash(vec2 p) {
    p = fract(p * vec2(.1031,.1163));
    p += dot(p,p.yx+19.19);
    return fract(p.x*p.y);
}
float visibilityAt(vec2 uv, vec2 frameScale) {
    float level = 1.0;
    if (uVisibilityA.x > 0.0) level *= mix(1.0, step(.5,fract(uOutputTime*1.25)), uVisibilityA.x);
    if (uVisibilityA.y > 0.0) {
        float blocks = visibilityHash(floor(uv / frameScale * 18.0)+.19);
        level *= smoothstep(uVisibilityA.y-.035,uVisibilityA.y+.035,blocks);
    }
    if (uVisibilityA.z > 0.0) {
        float grains = visibilityHash(floor(uv * min(uSize, vec2(1900.0)))+.83);
        level *= smoothstep(uVisibilityA.z-.021,uVisibilityA.z+.021,grains);
    }
    if (uVisibilityA.w > 0.0) {
        float ramp = max(.01,min(.85,max(uOutputDuration,.01)*.25));
        float edge = min(uOutputTime,uOutputDuration-uOutputTime);
        level *= mix(1.0,smoothstep(0.0,ramp,edge),uVisibilityA.w);
    }
    if (uVisibilityB.x > 0.0) {
        vec2 edge = min(uv,1.0-uv) / frameScale;
        level *= smoothstep(0.0,.36*uVisibilityB.x,min(edge.x,edge.y));
    }
    if (uVisibilityB.y > 0.0) {
        float sampleIndex = floor(uOutputTime*2.0);
        float modulation = .35 + .65 * visibilityHash(vec2(sampleIndex, 38.2));
        level *= mix(1.0,modulation,uVisibilityB.y);
    }
    if (uVisibilityB.z > 0.0) {
        level *= 1.0 - uVisibilityB.z * (.5+.5*cos(6.283185*uOutputTime*.92));
    }
    return level;
}
"""

internal const val OTHER_SHADER = """
vec3 presetHsv(vec3 color) {
    float low = min(color.r,min(color.g,color.b));
    float high = max(color.r,max(color.g,color.b));
    float spread = high-low;
    float saturation = spread/max(high,.0001);
    float hue = color.r >= high ? (color.g-color.b)/max(spread,.0001) :
        (color.g >= high ? 2.0+(color.b-color.r)/max(spread,.0001) : 4.0+(color.r-color.g)/max(spread,.0001));
    hue = fract(hue/6.0+.28+.36*saturation);
    vec3 rotated = clamp(abs(fract(hue+vec3(0.0,0.666667,0.333333))*6.0-3.0)-1.0,0.0,1.0);
    return high * mix(vec3(1.0),rotated,min(1.0,saturation*.48+high*.56));
}
vec4 applyOther(vec4 color, vec2 uv, vec2 scale) {
    if (uChannelBackground.x > 0.0) {
        vec3 straight = color.rgb / max(color.a,.001);
        color.rgb = mix(color.rgb,presetHsv(straight)*color.a,uChannelBackground.x);
    }
    if (uChannelBackground.y > 0.0) color.rgb = mix(color.rgb,color.gbr,uChannelBackground.y);
    if (uChannelBackground.z > 0.0) {
        vec4 source = texture2D(uFrame,uv) * uChannelBackground.z * (1.0-color.a);
        color += source;
    }
    if (uChannelBackground.w > 0.0) {
        vec4 background = gaussianBlur(vTexCoord, .055*scale) * vec4(.63,.63,.72,1.0);
        vec2 insetUv = .5 + (vTexCoord-.5) / .67;
        vec4 inset = texture2D(uFrame,clamp(insetUv,0.0,1.0));
        vec2 boundary = min(insetUv,1.0-insetUv);
        inset *= smoothstep(-.006,.006,min(boundary.x,boundary.y));
        vec4 framed = inset+background*(1.0-inset.a);
        color = mix(color,framed,uChannelBackground.w);
    }
    if (uMagnify > 0.0) {
        vec2 focus = vec2(.54,.48);
        vec2 direction = vTexCoord-focus;
        float radius = length(direction/scale);
        vec4 lens = texture2D(uFrame, focus+direction/(1.0+1.7*uMagnify));
        float rim = 1.0-smoothstep(.006,.016,abs(radius-.26));
        color = mix(color,lens,(1.0-smoothstep(.245,.27,radius))*uMagnify);
        color.rgb += vec3(.41,.63,.78)*rim*.7*uMagnify*color.a;
    }
    return color;
}
"""
