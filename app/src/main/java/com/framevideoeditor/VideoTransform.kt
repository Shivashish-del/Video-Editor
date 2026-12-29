package com.framevideoeditor

import android.graphics.Matrix
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal data class VideoTransform(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val mirrored: Boolean = false,
    val positionX: Float = 0f,
    val positionY: Float = 0f,
    val positionZ: Float = 0f,
    val scale: Float = 1f
) {
    fun corners(aspect: Float): FloatArray {
        val halfWidth = maxOf(1f, aspect)
        val halfHeight = maxOf(1f, 1f / aspect)
        val distance = 3f * maxOf(halfWidth, halfHeight)
        val depthOffset = distance * 0.35f * positionZ
        val xAngle = x * PI / 180
        val yAngle = y * PI / 180
        val zAngle = z * PI / 180
        val result = FloatArray(8)
        for (i in 0..3) {
            val h = frameCorners[i * 2] * halfWidth * if (mirrored) -1f else 1f
            val v = frameCorners[i * 2 + 1] * halfHeight
            val afterX = v * cos(xAngle)
            val depthX = v * sin(xAngle)
            val afterY = h * cos(yAngle) + depthX * sin(yAngle)
            val depth = -h * sin(yAngle) + depthX * cos(yAngle)
            val perspective = scale * distance / (distance - depth - depthOffset)
            result[i * 2] = ((afterY * cos(zAngle) - afterX * sin(zAngle)) * perspective / halfWidth).toFloat() + 2f * positionX
            result[i * 2 + 1] = ((afterY * sin(zAngle) + afterX * cos(zAngle)) * perspective / halfHeight).toFloat() + 2f * positionY
        }
        return result
    }
}

private val frameCorners = floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f)

@UnstableApi
internal class VideoTransformEffect(initial: VideoTransform = VideoTransform()) : MatrixTransformation {
    @Volatile var transformAt: (Long) -> VideoTransform = { initial }
    @Volatile var parentAt: (Long) -> VideoTransform = { VideoTransform() }
    private var aspect = 1f
    private var cached: VideoTransform? = null
    private var cachedParent: VideoTransform? = null
    private val matrix = Matrix()
    private val parentMatrix = Matrix()

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        aspect = inputWidth.toFloat() / inputHeight
        cached = null
        return Size(inputWidth, inputHeight)
    }

    override fun getMatrix(presentationTimeUs: Long): Matrix {
        val settings = transformAt(presentationTimeUs)
        val parent = parentAt(presentationTimeUs)
        if (settings != cached || parent != cachedParent) {
            matrix.reset()
            if (settings != VideoTransform()) {
                matrix.setPolyToPoly(frameCorners, 0, settings.corners(aspect), 0, 4)
            }
            if (parent != VideoTransform()) {
                parentMatrix.reset()
                parentMatrix.setPolyToPoly(frameCorners, 0, parent.corners(aspect), 0, 4)
                matrix.postConcat(parentMatrix)
            }
            cached = settings
            cachedParent = parent
        }
        return matrix
    }
}
