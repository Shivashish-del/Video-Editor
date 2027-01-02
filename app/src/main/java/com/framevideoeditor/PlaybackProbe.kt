package com.framevideoeditor

import android.os.SystemClock
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime

/** Opt in on a test device with adb shell setprop log.tag.PulsePerf DEBUG.
 * No filenames, media data or project identifiers leave the player. */
@UnstableApi
internal object PlaybackProbe {
    private const val TAG = "PulsePerf"
    val enabled = Log.isLoggable(TAG, Log.DEBUG)
    fun mark(event: String) {
        if (enabled) Log.d(TAG, "${SystemClock.elapsedRealtime()} $event")
    }

    fun attach(player: ExoPlayer, stream: String) {
        if (!enabled) return
        mark("$stream init")
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onPlaybackStateChanged(t: EventTime, state: Int) = mark("$stream state $state")
            override fun onIsPlayingChanged(t: EventTime, playing: Boolean) = mark("$stream playing $playing")
            override fun onAudioUnderrun(t: EventTime, bytes: Int, ms: Long, elapsed: Long) =
                mark("$stream underrun $elapsed")
            override fun onDroppedVideoFrames(t: EventTime, count: Int, elapsed: Long) =
                mark("$stream dropped $count")
            override fun onPositionDiscontinuity(t: EventTime, old: Player.PositionInfo,
                new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) mark("$stream seek")
            }
            override fun onVideoDecoderInitialized(t: EventTime, decoder: String, ts: Long, ms: Long) =
                mark("$stream videoDecoder $ms")
            override fun onAudioDecoderInitialized(t: EventTime, decoder: String, ts: Long, ms: Long) =
                mark("$stream audioDecoder $ms")
        })
    }
}
