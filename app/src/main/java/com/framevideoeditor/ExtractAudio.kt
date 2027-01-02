package com.framevideoeditor

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.SpeedChangingAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.*
import java.io.File
import kotlinx.coroutines.*

/** A lane may be edited during validation/rendering, but is never mixed or persisted until committed. */
internal fun Clip.canReferenceAudio() = speed == 1f && speedPoints.all { it.speed == 1f } &&
    curves[EditChannel.ClipVolume].isNullOrEmpty()

internal fun Clip.pendingAudio(index: Int, at: Long, sourceDuration: Long): AudioTrackItem {
    val direct = canReferenceAudio()
    val length = if (direct) maxOf(endMs,sourceDuration) else (timeMap().durationUs/1000).coerceAtLeast(1)
    return AudioTrackItem(uri,"Clip ${index+1} · Preparing audio",length,start=at,sourceClipId=id,
        from=if (direct) startMs else 0, until=if (direct) endMs else length, gain=if (direct) volume else 1f)
}

internal fun AudioTrackItem.completeWith(source: AudioTrackItem, index: Int): AudioTrackItem {
    val last = minOf(until,source.duration)
    check(last > from) { "No audio in this range." }
    return copy(uri=source.uri, name="Clip ${index+1} · ${source.name}", duration=source.duration,
        until=last, fadeIn=minOf(fadeIn,last-from), fadeOut=minOf(fadeOut,last-from))
}

// Only retimed audio or a baked volume curve needs an independent render.
@UnstableApi
internal suspend fun renderClipAudio(context: Context, clip: Clip, output: File,
    progress: (Int) -> Unit): AudioTrackItem {
    withContext(Dispatchers.IO) {
        val directory = requireNotNull(output.parentFile)
        check(directory.isDirectory || directory.mkdirs()) { "Unable to create audio folder." }
    }
    val clock = clip.timeMap()
    val media = MediaItem.Builder().setUri(clip.uri).setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(clip.startMs).setEndPositionMs(clip.endMs).build()
    ).build()
    val processors = buildList<androidx.media3.common.audio.AudioProcessor> {
        if (clip.speed != 1f || clip.speedPoints.any { it.speed != 1f }) add(SpeedChangingAudioProcessor(clock.speedProvider()))
        add(AudioAutomation(clock.durationUs) { ms ->
            clip.curves.value(EditChannel.ClipVolume, clip.startMs + clock.sourceAt(ms*1000)/1000, clip.volume)
        })
    }
    val item = EditedMediaItem.Builder(media).setRemoveVideo(true).setEffects(Effects(processors, emptyList())).build()
    val done = CompletableDeferred<Unit>()
    val transformer = Transformer.Builder(context).setAudioMimeType(MimeTypes.AUDIO_AAC)
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                done.complete(Unit)
            }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                done.completeExceptionally(IllegalStateException("Could not extract audio (${exportException.errorCodeName})."))
            }
        }).build()
    try {
        transformer.start(item, output.absolutePath)
        val status = ProgressHolder()
        while (!done.isCompleted) {
            if (transformer.getProgress(status) == Transformer.PROGRESS_STATE_AVAILABLE)
                progress(status.progress)
            withTimeoutOrNull(180) { done.await() }
        }
        done.await()
        return withContext(Dispatchers.IO) { context.readAudioTrack(Uri.fromFile(output)) }
    } catch (failure: Throwable) {
        runCatching { transformer.cancel() }
        throw failure
    }
}
