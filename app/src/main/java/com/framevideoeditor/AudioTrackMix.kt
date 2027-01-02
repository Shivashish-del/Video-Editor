package com.framevideoeditor

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
internal fun AudioTrackPreview(tracks: List<AudioTrackItem>, time: Long, total: Long,
    playing: Boolean, master: Float) {
    val context = LocalContext.current
    for (item in tracks) {
        if (item.muted || time < item.start - 400 || time >= item.end(total)) continue
        key(item.id, item.uri) {
            val audio = remember { ExoPlayer.Builder(context).build().apply {
                PlaybackProbe.attach(this, "mix")
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO,true).build()
                setMediaItem(MediaItem.fromUri(item.uri))
                prepare()
            } }
            DisposableEffect(audio) { onDispose { audio.release() } }
            val latest by rememberUpdatedState(time)
            val current by rememberUpdatedState(item)
            val level by rememberUpdatedState(master)
            LaunchedEffect(audio, playing, total, item.start, item.from, item.loop) {
                audio.pause()
                audio.repeatMode = if (item.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                var first = true
                while (true) {
                    val local = latest - item.start
                    val target = if (item.loop && audio.duration > 0) local.coerceAtLeast(0) % audio.duration
                        else item.from + local.coerceAtLeast(0)
                    if (PlaybackProbe.enabled && audio.isPlaying) PlaybackProbe.mark("mix drift ${audio.currentPosition-target}")
                    if (first || abs(audio.currentPosition - target) > (if (playing) 100L else 0L)) {
                        audio.seekTo(target)
                        first = false
                    }
                    audio.volume = level * current.level(local, total)
                    audio.playWhenReady = playing && local >= 0 && latest < current.end(total)
                    delay(if (playing) 25L else 90L)
                }
            }
        }
    }
}

@UnstableApi
internal fun AudioTrackItem.sequence(totalUs: Long, master: (Long) -> Float): EditedMediaItemSequence? {
    val offsetUs = start * 1000
    if (muted || offsetUs >= totalUs) return null
    val remaining = totalUs - offsetUs
    val playUs = if (loop) remaining else minOf(length * 1000, remaining)
    if (playUs < 1000) return null
    val media = MediaItem.Builder().setUri(uri)
    if (!loop) media.setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
        .setStartPositionMs(from).setEndPositionMs(from + playUs / 1000).build())
    val envelope = AudioAutomation(if (loop) null else playUs) { local ->
        master(start + local) * level(local, totalUs / 1000)
    }
    val item = EditedMediaItem.Builder(media.build()).setRemoveVideo(true)
        .setEffects(Effects(listOf(envelope), emptyList())).build()
    val sequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
    if (offsetUs > 0) sequence.addGap(offsetUs)
    sequence.addItem(item)
    return sequence.setIsLooping(loop).build()
}
