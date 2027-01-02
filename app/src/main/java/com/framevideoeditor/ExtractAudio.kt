package com.framevideoeditor

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.SpeedChangingAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*

@UnstableApi
internal suspend fun extractClipAudio(context: Context, clip: Clip, index: Int, at: Long): AudioTrackItem {
    val directory = File(context.filesDir,"extracted-audio")
    val output = File(directory, "${UUID.randomUUID()}.m4a")
    val source = withContext(Dispatchers.IO) {
        check(directory.isDirectory || directory.mkdirs()) { "Unable to create audio folder." }
        runCatching { context.readAudioTrack(clip.uri) }.getOrNull()
            ?: error("No readable audio track in this clip.")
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
        done.await()
        val track = withContext(Dispatchers.IO) { context.readAudioTrack(Uri.fromFile(output)) }
        return track.copy(sourceClipId=clip.id, name="Clip ${index+1} · ${source.name}", start=at, until=minOf(track.duration, (clock.durationUs/1000).coerceAtLeast(1)))
    } catch (failure: Throwable) {
        runCatching { transformer.cancel() }
        output.delete()
        throw failure
    }
}
