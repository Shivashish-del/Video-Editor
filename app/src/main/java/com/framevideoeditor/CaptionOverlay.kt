package com.framevideoeditor

import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import androidx.media3.common.OverlaySettings
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.SpeedProviderUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextOverlay

@UnstableApi
internal fun Clip.captionOverlay(speed: SpeedProvider, clipOriginUs: Long = 0L): TextOverlay? {
    val cues = captions.visibleIn(startMs, endMs).map { cue ->
        val from = (cue.startMs.coerceAtLeast(startMs) - startMs) * 1000L
        val to = (cue.endMs.coerceAtMost(endMs) - startMs) * 1000L
        val text = SpannableString(cue.text.trim().chunked(32).joinToString("\n"))
        text.setSpan(ForegroundColorSpan(Color.WHITE), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(BackgroundColorSpan(0xCC000000.toInt()), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        TimedText(clipOriginUs + SpeedProviderUtil.getDurationAfterSpeedProviderApplied(speed, from),
            clipOriginUs + SpeedProviderUtil.getDurationAfterSpeedProviderApplied(speed, to), text)
    }
    if (cues.isEmpty()) return null
    val hidden = SpannableString(" ")
    val visibleSettings = StaticOverlaySettings.Builder()
        .setBackgroundFrameAnchor(0f, -0.86f).setOverlayFrameAnchor(0f, -1f).build()
    val hiddenSettings = StaticOverlaySettings.Builder().setAlphaScale(0f).build()
    return object : TextOverlay() {
        private fun active(timeUs: Long) = cues.firstOrNull { timeUs >= it.startUs && timeUs < it.endUs }
        override fun getText(presentationTimeUs: Long): SpannableString = active(presentationTimeUs)?.text ?: hidden
        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
            if (active(presentationTimeUs) == null) hiddenSettings else visibleSettings
    }
}

private data class TimedText(val startUs: Long, val endUs: Long, val text: SpannableString)
