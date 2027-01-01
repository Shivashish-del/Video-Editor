package com.framevideoeditor

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognitionPart
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@RequiresApi(34)
internal suspend fun generateSubtitles(
    context: Context,
    clip: Clip,
    onProgress: (completed: Int, total: Int) -> Unit
): List<CaptionCue> {
    val sections = subtitleSections(clip.startMs, clip.endMs)
    check(SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
        "On-device speech recognition is unavailable on this phone."
    }
    val pcm = File.createTempFile("subtitles-", ".pcm", context.cacheDir)
    try {
        val words = mutableListOf<TimedWord>()
        var hasAudio = false
        onProgress(0, sections.size)
        for ((index, section) in sections.withIndex()) {
            val audioClip = clip.copy(startMs = section.audioStartMs, endMs = section.audioEndMs)
            val format = withTimeoutOrNull(45_000) { decodeSpeechAudio(context, audioClip, pcm) }
                ?: error("Audio decoding timed out in section ${index + 1} of ${sections.size}.")
            if (pcm.length() > 0) {
                hasAudio = true
                val parts = withTimeoutOrNull(90_000) {
                    try {
                        recognizeSpeech(context, pcm, format)
                    } catch (_: RecognizerBusy) {
                        delay(800)
                        recognizeSpeech(context, pcm, format)
                    }
                } ?: error("Speech recognition timed out in section ${index + 1} of ${sections.size}.")
                parts.mapNotNullTo(words) { part ->
                    val time = section.sourceTime(part.timestampMillis) ?: return@mapNotNullTo null
                    val text = (part.formattedText ?: part.rawText).trim()
                    if (text.isBlank()) null else TimedWord(time, text)
                }
            }
            onProgress(index + 1, sections.size)
        }
        check(hasAudio) { "This clip has no audio in the selected range." }
        return words.toCaptionCues(clip.endMs)
    } finally {
        pcm.delete()
    }
}

internal data class SpeechAudioFormat(val sampleRate: Int, val channels: Int)
private class RecognizerBusy : IllegalStateException("The device's speech recognizer is busy. Try again.")

internal suspend fun decodeSpeechAudio(context: Context, clip: Clip, target: File): SpeechAudioFormat =
    withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, clip.uri, null)
            val track = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("This clip has no audio track.")
            val inputFormat = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            val startUs = clip.startMs * 1_000
            val endUs = clip.endMs * 1_000
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            inputFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            val decoder = MediaCodec.createDecoderByType(requireNotNull(inputFormat.getString(MediaFormat.KEY_MIME)))
            try {
                decoder.configure(inputFormat, null, null, 0)
                decoder.start()
                var inputDone = false
                var outputDone = false
                var audioFormat: SpeechAudioFormat? = null
                var framesWritten = 0L
                val info = MediaCodec.BufferInfo()
                target.outputStream().buffered().use { stream ->
                    while (!outputDone) {
                        ensureActive()
                        if (!inputDone) {
                            val index = decoder.dequeueInputBuffer(5_000)
                            if (index >= 0) {
                                val input = requireNotNull(decoder.getInputBuffer(index))
                                val time = extractor.sampleTime
                                val size = if (time in 0 until endUs) extractor.readSampleData(input, 0) else -1
                                if (size < 0) {
                                    decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    decoder.queueInputBuffer(index, 0, size, time, 0)
                                    extractor.advance()
                                }
                            }
                        }
                        val index = decoder.dequeueOutputBuffer(info, 5_000)
                        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            val output = decoder.outputFormat
                            check(!output.containsKey(MediaFormat.KEY_PCM_ENCODING) || output.getInteger(MediaFormat.KEY_PCM_ENCODING) ==
                                AudioFormat.ENCODING_PCM_16BIT) { "This audio encoding is unsupported." }
                            val discovered = SpeechAudioFormat(
                                output.getInteger(MediaFormat.KEY_SAMPLE_RATE), output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            )
                            check(discovered.channels in 1..2 && (audioFormat == null || audioFormat == discovered)) {
                                "This audio channel layout is unsupported."
                            }
                            audioFormat = discovered
                        } else if (index >= 0) {
                            val format = audioFormat
                            if (info.size > 0 && format != null) {
                                val frameBytes = format.channels * 2
                                val frames = info.size / frameBytes
                                val from = ((startUs - info.presentationTimeUs) * format.sampleRate / 1_000_000)
                                    .coerceIn(0, frames.toLong()).toInt()
                                val to = ((endUs - info.presentationTimeUs) * format.sampleRate / 1_000_000)
                                    .coerceIn(from.toLong(), frames.toLong()).toInt()
                                if (to > from) {
                                    val offset = (info.presentationTimeUs - startUs) * format.sampleRate / 1_000_000 + from
                                    val gap = (offset - framesWritten).coerceAtLeast(0)
                                    if (gap > 0) stream.write(ByteArray((gap * frameBytes).toInt()))
                                    val bytes = ByteArray((to - from) * frameBytes)
                                    val output = requireNotNull(decoder.getOutputBuffer(index))
                                    output.position(info.offset + from * frameBytes)
                                    output.get(bytes)
                                    stream.write(bytes)
                                    framesWritten += gap + to - from
                                }
                            }
                            outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            decoder.releaseOutputBuffer(index, false)
                        }
                    }
                }
                audioFormat ?: error("Could not decode the clip's audio.")
            } finally {
                decoder.release()
            }
        } finally {
            extractor.release()
        }
    }

@RequiresApi(34)
private suspend fun recognizeSpeech(context: Context, pcm: File, format: SpeechAudioFormat): List<RecognitionPart> =
    withContext(Dispatchers.Main.immediate) {
        ParcelFileDescriptor.open(pcm, ParcelFileDescriptor.MODE_READ_ONLY).use { source ->
            val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            try {
                suspendCancellableCoroutine { continuation ->
                    val segments = mutableListOf<RecognitionPart>()
                    fun parts(bundle: Bundle): List<RecognitionPart> =
                        bundle.getParcelableArrayList(SpeechRecognizer.RECOGNITION_PARTS, RecognitionPart::class.java).orEmpty()
                    fun complete() {
                        if (continuation.isActive) continuation.resume(segments.toList())
                    }
                    recognizer.setRecognitionListener(object : RecognitionListener {
                        override fun onSegmentResults(segmentResults: Bundle) { segments.addAll(parts(segmentResults)) }
                        override fun onEndOfSegmentedSession() = complete()
                        override fun onResults(results: Bundle) {
                            if (segments.isEmpty()) segments.addAll(parts(results))
                            if (segments.isEmpty() && !results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).isNullOrEmpty()) {
                                if (continuation.isActive) continuation.resumeWithException(
                                    IllegalStateException("This recognizer did not return word timings for the clip.")
                                )
                            } else complete()
                        }
                        override fun onError(error: Int) {
                            if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) complete()
                            else if (continuation.isActive) {
                                val failure = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) RecognizerBusy()
                                else IllegalStateException("On-device recognition could not read this clip (code $error). Check your speech language settings.")
                                continuation.resumeWithException(failure)
                            }
                        }
                        override fun onReadyForSpeech(params: Bundle) = Unit
                        override fun onBeginningOfSpeech() = Unit
                        override fun onRmsChanged(rmsdB: Float) = Unit
                        override fun onBufferReceived(buffer: ByteArray) = Unit
                        override fun onEndOfSpeech() = Unit
                        override fun onPartialResults(partialResults: Bundle) = Unit
                        override fun onEvent(eventType: Int, params: Bundle) = Unit
                    })
                    recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, format.channels)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, format.sampleRate)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        putExtra(RecognizerIntent.EXTRA_REQUEST_WORD_TIMING, true)
                        putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
                    })
                }
            } finally {
                recognizer.destroy()
            }
        }
    }

internal data class TimedWord(val timeMs: Long, val text: String, val endMs: Long = timeMs + 400)

internal fun List<TimedWord>.toCaptionCues(clipEndMs: Long): List<CaptionCue> {
    val words = sortedBy { it.timeMs }
    val cues = mutableListOf<CaptionCue>()
    var index = 0
    while (index < words.size) {
        val start = words[index].timeMs
        val line = StringBuilder()
        var last = start
        while (index < words.size) {
            val word = words[index]
            val text = word.text
            if (line.isNotEmpty() && (word.timeMs - last > 650 ||
                    word.timeMs - start > 2_800 || line.length + text.length > 48)) break
            if (line.isNotEmpty()) line.append(' ')
            line.append(text)
            last = maxOf(word.endMs,word.timeMs)
            index++
        }
        val end = minOf(clipEndMs, maxOf(last + 120, start + 650), words.getOrNull(index)?.timeMs ?: Long.MAX_VALUE)
        if (end > start) cues += CaptionCue(UUID.randomUUID().toString(), line.toString(), start, end, automatic = true)
    }
    return cues
}
