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
import kotlin.math.roundToInt

internal data class TemporalFinish(val hold: Float = 0f, val echo: Float = 0f)

internal fun VideoLook.temporalFinish(curves: EditCurves, timeMs: Long) = TemporalFinish(
    curves.value(EditChannel.TimeQuantization, timeMs, value(EditChannel.TimeQuantization)),
    curves.value(EditChannel.EchoKeyframes, timeMs, value(EditChannel.EchoKeyframes))
)

internal class HoldFrameClock {
    private var untilUs: Long? = null
    private var lastUs: Long? = null

    fun reset() {
        untilUs = null
        lastUs = null
    }

    fun capture(frameUs: Long, amount: Float): Boolean {
        val prior = lastUs
        if (prior != null && (frameUs < prior || frameUs - prior > 450_000L)) reset()
        lastUs = frameUs
        if (amount <= 0f) {
            untilUs = null
            return false
        }
        if (untilUs?.let { frameUs < it } == true) return false
        val fps = (24f - 21f * amount.coerceIn(0f, 1f)).roundToInt().coerceAtLeast(3)
        val period = 1_000_000L / fps
        untilUs = (frameUs / period + 1) * period
        return true
    }
}

private const val TEMPORAL_FRAGMENT_SHADER = """
precision mediump float;
uniform sampler2D uCurrent;
uniform sampler2D uRecent;
uniform sampler2D uOlder;
uniform vec2 uWeights;
varying vec2 vTexCoord;
void main() {
    vec4 current = texture2D(uCurrent, vTexCoord);
    vec4 recent = texture2D(uRecent, vTexCoord);
    vec4 older = texture2D(uOlder, vTexCoord);
    gl_FragColor = current * (1.0 - uWeights.x - uWeights.y) + recent * uWeights.x + older * uWeights.y;
}
"""

@UnstableApi
internal class TemporalCatalogEffect : GlEffect {
    @Volatile var finishAt: (Long) -> TemporalFinish = { TemporalFinish() }

    @Volatile var clockAt: (Long) -> Long = { it }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): BaseGlShaderProgram = Program(useHdr)

    private class RenderTarget(val texture: Int, val framebuffer: Int)

    private inner class Program(private val hdr: Boolean) : BaseGlShaderProgram(hdr, 1) {
        private val program = GlProgram(FRAME_VERTEX_SHADER, TEMPORAL_FRAGMENT_SHADER).apply {
            setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), 4)
        }
        private var width = 1
        private var height = 1
        private var proxyWidth = 1
        private var proxyHeight = 1
        private var held: RenderTarget? = null
        private val history = arrayOfNulls<RenderTarget>(3)
        private val historyTimes = LongArray(3) { Long.MIN_VALUE }
        private val outputFbo = IntArray(1)
        private val clock = HoldFrameClock()
        private var lastFrameUs: Long? = null
        private var nextHistory = 0

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            releaseTargets()
            resetHistory()
            width = inputWidth
            height = inputHeight
            val ratio = minOf(1f, 768f / maxOf(width, height))
            proxyWidth = (width * ratio).roundToInt().coerceAtLeast(1)
            proxyHeight = (height * ratio).roundToInt().coerceAtLeast(1)
            return Size(width, height)
        }

        override fun flush() {
            resetHistory()
            super.flush()
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val strength = finishAt(presentationTimeUs)
            val time = clockAt(presentationTimeUs)
            val prior = lastFrameUs
            if (prior != null && (time < prior || time - prior > 450_000L)) resetHistory()
            lastFrameUs = time
            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, outputFbo, 0)
            val blendEnabled = GLES20.glIsEnabled(GLES20.GL_BLEND)
            try {
                GLES20.glDisable(GLES20.GL_BLEND)
                val capture = clock.capture(time, strength.hold)
                val current = if (strength.hold > 0f) {
                    val holdTarget = held ?: target(width, height).also { held = it }
                    if (capture) copy(inputTexId, holdTarget, width, height)
                    holdTarget.texture
                } else inputTexId
                if (strength.echo <= 0f) historyTimes.fill(Long.MIN_VALUE)
                val ages = if (strength.echo > 0f) historyTimes.indices.filter {
                    historyTimes[it] != Long.MIN_VALUE && time - historyTimes[it] in 1L..360_000L
                }.sortedByDescending { historyTimes[it] } else emptyList()
                val recent = ages.firstOrNull()
                val older = ages.lastOrNull()?.takeIf { it != recent }
                GlUtil.focusFramebufferUsingCurrentContext(outputFbo[0], width, height)
                draw(current, recent?.let { history[it]?.texture } ?: current,
                    older?.let { history[it]?.texture } ?: current,
                    if (recent == null) 0f else strength.echo * .36f, if (older == null) 0f else strength.echo * .19f)
                val newest = historyTimes.max()
                if (strength.echo > 0f && (newest == Long.MIN_VALUE || time - newest >= 90_000)) {
                    val slot = nextHistory
                    val entry = history[slot] ?: target(proxyWidth, proxyHeight).also { history[slot] = it }
                    copy(current, entry, proxyWidth, proxyHeight)
                    historyTimes[slot] = time
                    nextHistory = (slot + 1) % history.size
                }
                GlUtil.checkGlError()
            } catch (error: Exception) {
                throw VideoFrameProcessingException(error, presentationTimeUs)
            } finally {
                GlUtil.focusFramebufferUsingCurrentContext(outputFbo[0], width, height)
                if (blendEnabled) GLES20.glEnable(GLES20.GL_BLEND)
            }
        }

        private fun target(width: Int, height: Int): RenderTarget {
            val texture = GlUtil.createTexture(width, height, hdr)
            return try {
                RenderTarget(texture, GlUtil.createFboForTexture(texture))
            } catch (error: Exception) {
                GlUtil.deleteTexture(texture)
                throw error
            }
        }

        private fun copy(input: Int, target: RenderTarget, width: Int, height: Int) {
            GlUtil.focusFramebufferUsingCurrentContext(target.framebuffer, width, height)
            draw(input, input, input, 0f, 0f)
        }

        private fun draw(input: Int, recent: Int, older: Int, recentWeight: Float, olderWeight: Float) {
            program.use()
            program.setSamplerTexIdUniform("uCurrent", input, 0)
            program.setSamplerTexIdUniform("uRecent", recent, 1)
            program.setSamplerTexIdUniform("uOlder", older, 2)
            program.setFloatsUniform("uWeights", floatArrayOf(recentWeight, olderWeight))
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        private fun resetHistory() {
            historyTimes.fill(Long.MIN_VALUE)
            nextHistory = 0
            lastFrameUs = null
            clock.reset()
        }

        private fun releaseTargets() {
            (listOfNotNull(held) + history.filterNotNull()).forEach {
                GlUtil.deleteFbo(it.framebuffer)
                GlUtil.deleteTexture(it.texture)
            }
            held = null
            history.fill(null)
        }

        override fun release() {
            try {
                releaseTargets()
                program.delete()
            } finally {
                super.release()
            }
        }
    }
}
