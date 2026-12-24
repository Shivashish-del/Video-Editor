package com.framevideoeditor

import android.graphics.Matrix
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import kotlin.math.cos
import kotlin.math.sin

internal data class CameraPose(val x: Float = 0f, val y: Float = 0f, val zoom: Float = 1f, val roll: Float = 0f) {
    fun value(channel: EditChannel): Float = when (channel) {
        EditChannel.CameraX -> x
        EditChannel.CameraY -> y
        EditChannel.CameraZoom -> zoom
        EditChannel.CameraRoll -> roll
        else -> channel.neutral
    }

    fun changed(channel: EditChannel, value: Float): CameraPose = when (channel) {
        EditChannel.CameraX -> copy(x = value)
        EditChannel.CameraY -> copy(y = value)
        EditChannel.CameraZoom -> copy(zoom = value)
        EditChannel.CameraRoll -> copy(roll = value)
        else -> this
    }

    fun at(curves: EditCurves, timeMs: Long) = CameraPose(
        curves.value(EditChannel.CameraX, timeMs, x), curves.value(EditChannel.CameraY, timeMs, y),
        curves.value(EditChannel.CameraZoom, timeMs, zoom), curves.value(EditChannel.CameraRoll, timeMs, roll)
    )

    fun project(u: Float, v: Float, aspect: Float): Pair<Float, Float> {
        val radians = -roll * (Math.PI / 180.0)
        val a = cos(radians).toFloat()
        val b = sin(radians).toFloat()
        val dx = (u - x) * aspect
        val dy = v - y
        return (dx * a - dy * b) * zoom / aspect to (dx * b + dy * a) * zoom
    }
}

@UnstableApi
internal class CameraObjectEffect : MatrixTransformation {
    @Volatile var poseAt: (Long) -> CameraPose = { CameraPose() }
    private var aspect = 1f
    private var last: CameraPose? = null
    private val source = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f)
    private val destination = FloatArray(6)
    private val matrix = Matrix()

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        aspect = inputWidth.toFloat() / inputHeight
        last = null
        return Size(inputWidth, inputHeight)
    }

    override fun getMatrix(presentationTimeUs: Long): Matrix {
        val pose = poseAt(presentationTimeUs)
        if (pose != last) {
            for (vertex in 0..2) {
                val offset = vertex * 2
                val (x, y) = pose.project(source[offset], source[offset + 1], aspect)
                destination[offset] = x
                destination[offset + 1] = y
            }
            matrix.setPolyToPoly(source, 0, destination, 0, 3)
            last = pose
        }
        return matrix
    }
}
