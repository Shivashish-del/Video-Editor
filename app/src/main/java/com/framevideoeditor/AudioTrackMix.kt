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

@UnstableApi
@Composable
internal fun AudioTrackPreview(tracks: List<AudioTrackItem>, time: Long, total: Long,
    playing: Boolean, master: Float, scrubbing: Boolean, clock: () -> Long) {
    val context = LocalContext.current
    // Freeze the set of prepared tracks during a gesture. Never seek every crossed lane.
    var lastStable by remember { mutableLongStateOf(time) }
    if (!scrubbing && !playing) SideEffect { lastStable = time }
    val anchor = if (scrubbing) lastStable else time
    val readClock by rememberUpdatedState(clock)
    for (item in tracks) {
        if (item.muted || anchor < item.start - 600 || anchor >= item.end(total)) continue
        key(item.id, item.uri) {
            val audio = remember { ExoPlayer.Builder(context).setLoadControl(previewBuffers(audioOnly=true)).build().apply {
                PlaybackProbe.attach(this, "mix")
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO,true).build()
                setMediaItem(MediaItem.fromUri(item.uri),item.from)
                prepare()
            } }
            DisposableEffect(audio) { onDispose { audio.release() } }
            val current by rememberUpdatedState(item)
            val level by rememberUpdatedState(master)
            LaunchedEffect(audio, playing, scrubbing, total, item.start, item.from, item.loop) {
                audio.pause()
                audio.repeatMode = if (item.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                if (scrubbing || !playing) return@LaunchedEffect
                val guard = DriftGuard()
                while (true) {
                    val now = readClock()
                    val local = now - item.start
                    val target = if (item.loop && audio.duration > 0) local.coerceAtLeast(0) % audio.duration
                        else item.from + local.coerceAtLeast(0)
                    val delta = audio.currentPosition - target
                    if (PlaybackProbe.enabled && audio.isPlaying) PlaybackProbe.mark("mix drift $delta")
                    val active = local >= 0 && now < current.end(total)
                    if (active && ((!audio.playWhenReady && abs(delta) > 20) ||
                            (audio.isPlaying && guard.needsSeek(delta, android.os.SystemClock.elapsedRealtime())))) {
                        audio.seekTo(target)
                    }
                    val gain = level * current.level(local, total)
                    if (audio.volume != gain) audio.volume = gain
                    if (audio.playWhenReady != active) audio.playWhenReady = active
                    delay(if (active) 25L else (-local).coerceIn(10L,50L))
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
