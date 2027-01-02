package com.framevideoeditor

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import kotlin.math.abs

/** Cap buffering per decoder. Media3's default video target is larger than the editor's whole preview budget. */
@UnstableApi
internal fun previewBuffers(audioOnly: Boolean = false, overlay: Boolean = false): DefaultLoadControl =
    DefaultLoadControl.Builder()
        .setBufferDurationsMs(1_500, if (audioOnly) 6_000 else 4_000, 250, 500)
        .setTargetBufferBytes((if (audioOnly) 2 else if (overlay) 6 else 20) * 1024 * 1024)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()

// Detached tracks may reuse the source decoder only while exactly aligned.
// Moving, splitting, trimming, looping or retiming immediately breaks that equivalence.
internal fun AudioTrackItem.aligned(clip: Clip, at: Long): Boolean =
    clip.audioDetached && sourceClipId == clip.id && uri == clip.uri && !loop &&
        start == at && from == clip.startMs && until == clip.endMs &&
        clip.speed == 1f && clip.speedPoints.all { it.speed == 1f }

/** Only correct persistent, audible divergence. Never seek repeatedly while the decoder is catching up. */
internal class DriftGuard {
    private var since = -1L
    private var lastSeek = -1L
    fun needsSeek(deltaMs: Long, now: Long): Boolean {
        if (abs(deltaMs) < 90) {
            since = -1L
            return false
        }
        if (since < 0) since = now
        if ((abs(deltaMs) < 350 && now - since < 160) || (lastSeek >= 0 && now - lastSeek < 750)) return false
        since = -1L
        lastSeek = now
        return true
    }
}

internal fun Clip.canQueuePreview(): Boolean =
    startMs == 0L && endMs > 0 &&
        speed == 1f && speedPoints.isEmpty() && transform == VideoTransform() &&
        !followsNull && camera == null && (look == null || look == VideoLook()) && curves.isEmpty() &&
        !chroma.enabled && !backgroundRemoval.enabled && !mask.enabled && shapes.none { it.blend != LayerBlend.Normal }

/** Evaluate only the last valid sample when Media3 has reached a queued cut. */
internal fun inlineSample(localMs: Long, lengthMs: Long) =
    localMs.coerceIn(0L,(lengthMs - 1L).coerceAtLeast(0L))
