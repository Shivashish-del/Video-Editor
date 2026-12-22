package com.framevideoeditor.domain

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import java.io.File

/** Compiles an installed, self-contained GLES 2 fragment shader for Media3 preview/export. */
@UnstableApi
class PackageShaderEffect(
    private val packageDirectory: File,
    private val parameters: Map<String, Float>
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return try {
            PackageShaderProgram(context, useHdr, File(packageDirectory, "shader.glsl").readText(), parameters)
        } catch (error: Exception) {
            throw VideoFrameProcessingException(error)
        }
    }
}

@UnstableApi
private class PackageShaderProgram(
    context: Context,
    useHdr: Boolean,
    fragmentShader: String,
    parameters: Map<String, Float>
) : BaseGlShaderProgram(useHdr, 1) {
    private val program = GlProgram(context, VERTEX_SHADER, fragmentShader)
    private val hasResolutionUniform = fragmentShader.contains("uTexelStep")
    private val hasTimeUniform = fragmentShader.contains("uniform float uTime")

    init {
        program.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        val identity = GlUtil.create4x4IdentityMatrix()
        program.setFloatsUniform("uTransformationMatrix", identity)
        program.setFloatsUniform("uTexTransformationMatrix", identity)
        parameters.forEach { (name, value) -> program.setFloatUniform(name, value) }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        if (hasResolutionUniform) program.setFloatsUniform("uTexelStep", floatArrayOf(1f / inputWidth, 1f / inputHeight))
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            program.use()
            if (hasTimeUniform) program.setFloatUniform("uTime", presentationTimeUs.coerceAtLeast(0L) / 1_000_000f)
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (error: GlUtil.GlException) {
            throw VideoFrameProcessingException(error, presentationTimeUs)
        }
    }

    override fun release() {
        try { program.delete() }
        catch (error: GlUtil.GlException) { throw VideoFrameProcessingException(error) }
        super.release()
    }

    companion object {
        private val VERTEX_SHADER = """
            #version 100
            attribute vec4 aFramePosition;
            uniform mat4 uTransformationMatrix;
            uniform mat4 uTexTransformationMatrix;
            varying vec2 vTexSamplingCoord;
            void main() {
              gl_Position = uTransformationMatrix * aFramePosition;
              vec4 p = vec4(aFramePosition.xy * 0.5 + 0.5, 0.0, 1.0);
              vTexSamplingCoord = (uTexTransformationMatrix * p).xy;
            }
        """.trimIndent()
    }
}
