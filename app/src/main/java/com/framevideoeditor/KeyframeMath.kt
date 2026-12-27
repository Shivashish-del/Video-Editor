package com.framevideoeditor

import java.util.concurrent.atomic.AtomicLong

private val effectKeyframeIds = AtomicLong(0L)

internal data class EffectKeyframe(
    val progress: Float,
    val x: Float,
    val y: Float,
    val scale: Float,
    val rotation: Float,
    val id: Long = effectKeyframeIds.incrementAndGet()
)

internal fun keyframeProgressFromTimelineMs(positionMs: Long, clipStartMs: Long, clipEndMs: Long): Float =
    ((positionMs - clipStartMs).toFloat() / (clipEndMs - clipStartMs).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)

internal fun keyframeProgressFromPresentationTimeUs(presentationTimeUs: Long, sourceDurationUs: Long): Float =
    (presentationTimeUs.toFloat() / sourceDurationUs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)

internal fun moveEffectKeyframe(points: List<EffectKeyframe>, id: Long, progress: Float, scale: Float): List<EffectKeyframe> {
    val index = points.indexOfFirst { it.id == id }
    if (index < 0) return points
    return points.toMutableList().also { keys ->
        keys[index] = keys[index].copy(progress = progress.coerceIn(0f, 1f), scale = scale.coerceIn(0.2f, 2.5f))
    }.sortedBy { it.progress }
}
