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

internal enum class VideoFilter(val label: String, val shaderIndex: Int) {
    None("None", 0), BlackAndWhite("B&W", 1), Sepia("Sepia", 2), Negative("Negative", 3);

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
    val filter: VideoFilter = VideoFilter.None
)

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
uniform float uBlur;
uniform float uVignette;
uniform vec3 uAdjust;
uniform int uFilter;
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
    if (uFilter == 1) {
        color.rgb = vec3(dot(color.rgb, uLuma));
    } else if (uFilter == 2) {
        vec3 rgb = color.rgb;
        color.rgb = vec3(dot(rgb, vec3(0.393, 0.769, 0.189)),
                         dot(rgb, vec3(0.349, 0.686, 0.168)),
                         dot(rgb, vec3(0.272, 0.534, 0.131)));
    } else if (uFilter == 3) {
        color.rgb = max(vec3(0.0), 1.0 - color.rgb);
    }
    if (uVignette > 0.0) {
        float distanceFromCenter = length((vTexCoord - 0.5) * 1.4142);
        color.rgb *= 1.0 - 0.9 * uVignette * smoothstep(0.28, 1.0, distanceFromCenter);
    }
    gl_FragColor = color;
}
"""

// The player updates one immutable look across threads. Export gets its own snapshot.
@UnstableApi
internal class FinishEffects(initialLook: VideoLook = VideoLook()) : GlEffect {
    @Volatile var look = initialLook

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
            val current = look
            val values = current.strengths
            try {
                program.use()
                program.setSamplerTexIdUniform("uFrame", inputTexId, 0)
                program.setFloatUniform("uGlow", values[FinishEffect.Glow] ?: 0f)
                program.setFloatUniform("uShadows", values[FinishEffect.Shadows] ?: 0f)
                program.setFloatUniform("uRgbSplit", values[FinishEffect.RgbSplit] ?: 0f)
                program.setFloatUniform("uMosaic", values[FinishEffect.Mosaic] ?: 0f)
                program.setFloatUniform("uBlur", current.blur)
                program.setFloatUniform("uVignette", current.vignette)
                program.setFloatsUniform("uAdjust", floatArrayOf(current.brightness * 0.5f, current.contrast, current.saturation))
                program.setIntUniform("uFilter", current.filter.shaderIndex)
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
