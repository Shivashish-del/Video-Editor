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

internal enum class FinishEffect(val label: String, val description: String) {
    Blur("Blur", "Soften the video."),
    Vignette("Vignette", "Darken the edges."),
    Glow("Glow", "Spread light from bright areas."),
    Shadows("Deep Shadows", "Darken lowlights while keeping highlights bright."),
    RgbSplit("RGB Split", "Separate red and blue along edges."),
    Mosaic("Mosaic", "Group pixels into square blocks.")
}

private const val FRAME_VERTEX_SHADER = """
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
uniform vec3 uLuma;
varying vec2 vTexCoord;

vec3 highlights(vec2 uv) {
    vec3 color = texture2D(uFrame, uv).rgb;
    return color * smoothstep(0.35, 0.85, dot(color, uLuma));
}

void main() {
    vec2 uv = vTexCoord;
    float shortSide = min(uSize.x, uSize.y);
    if (uMosaic > 0.0) {
        float cell = max(1.0, shortSide * uMosaic * 0.065);
        uv = (floor(uv * uSize / cell) + 0.5) * cell / uSize;
    }
    vec4 color = texture2D(uFrame, uv);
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
    gl_FragColor = color;
}
"""

// The player updates a single immutable map across threads. Export gets its own snapshot.
@UnstableApi
internal class FinishEffects(initialStrengths: Map<FinishEffect, Float> = emptyMap()) : GlEffect {
    @Volatile var strengths = initialStrengths

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): BaseGlShaderProgram = try {
        FinishShader(useHdr)
    } catch (error: GlUtil.GlException) {
        throw VideoFrameProcessingException(error)
    }

    private inner class FinishShader(useHdr: Boolean) : BaseGlShaderProgram(useHdr, 1) {
        private val program = GlProgram(FRAME_VERTEX_SHADER, FINISH_FRAGMENT_SHADER).apply {
            setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), 4)
            setFloatsUniform(
                "uLuma",
                if (useHdr) floatArrayOf(0.2627f, 0.6780f, 0.0593f)
                else floatArrayOf(0.2126f, 0.7152f, 0.0722f)
            )
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            program.setFloatsUniform("uSize", floatArrayOf(inputWidth.toFloat(), inputHeight.toFloat()))
            return Size(inputWidth, inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val values = strengths
            try {
                program.use()
                program.setSamplerTexIdUniform("uFrame", inputTexId, 0)
                program.setFloatUniform("uGlow", values[FinishEffect.Glow] ?: 0f)
                program.setFloatUniform("uShadows", values[FinishEffect.Shadows] ?: 0f)
                program.setFloatUniform("uRgbSplit", values[FinishEffect.RgbSplit] ?: 0f)
                program.setFloatUniform("uMosaic", values[FinishEffect.Mosaic] ?: 0f)
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GlUtil.checkGlError()
            } catch (error: GlUtil.GlException) {
                throw VideoFrameProcessingException(error, presentationTimeUs)
            }
        }

        override fun release() {
            try {
                program.delete()
            } catch (error: GlUtil.GlException) {
                throw VideoFrameProcessingException(error)
            } finally {
                super.release()
            }
        }
    }
}
