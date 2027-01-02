package com.framevideoeditor

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs

internal class AudioWaveform(val stepUs: Long, val durationUs: Long, private val peaks: FloatArray) {
    fun peak(fromUs: Long, toUs: Long): Float {
        if (peaks.isEmpty() || toUs <= fromUs || fromUs >= durationUs || toUs <= 0L) return 0f
        val start = (fromUs.coerceAtLeast(0L) / stepUs).toInt()
        val end = ((toUs.coerceAtMost(durationUs) - 1L) / stepUs).coerceAtMost(peaks.lastIndex.toLong()).toInt()
        var maximum = 0f
        for (index in start..end) maximum = maxOf(maximum, peaks[index])
        return maximum
    }

    fun loopPeak(fromUs: Long, toUs: Long): Float {
        if (durationUs <= 0L || toUs <= fromUs) return 0f
        if (toUs - fromUs >= durationUs) return peak(0L, durationUs)
        val start = fromUs % durationUs
        val end = start + toUs - fromUs
        return maxOf(peak(start, end), if (end > durationUs) peak(0L, end - durationUs) else 0f)
    }
}

internal class WaveformAccumulator(durationUs: Long, private val capacity: Int = 60_000) {
    private var stepUs = maxOf(20_000L, durationUs / capacity + 1L)
    private val peaks = FloatArray(capacity)
    private var endUs = 0L

    fun add(timeUs: Long, sample: Float) {
        if (timeUs < 0) return
        while (timeUs / stepUs >= capacity) {
            val midpoint = (capacity + 1) / 2
            for (i in 0 until midpoint) peaks[i] = maxOf(peaks[2 * i], peaks.getOrElse(2 * i + 1) { 0f })
            peaks.fill(0f, midpoint)
            stepUs *= 2
        }
        val index = (timeUs / stepUs).toInt()
        if (sample.isFinite()) peaks[index] = maxOf(peaks[index], abs(sample).coerceAtMost(1f))
        endUs = maxOf(endUs, timeUs + 1)
    }

    fun finish(durationUs: Long): AudioWaveform {
        val duration = maxOf(durationUs, endUs)
        val used = (if (endUs == 0L) 0L else (endUs - 1) / stepUs + 1).toInt()
        return AudioWaveform(stepUs, duration, peaks.copyOf(used))
    }
}

private val waveformLock = Mutex()
private val waveformCache = LinkedHashMap<Uri, AudioWaveform>(16, .75f, true)

@Composable
internal fun rememberAudioWaveforms(uris: Set<Uri>, paused: Boolean = false): Map<Uri, AudioWaveform> {
    val context = LocalContext.current.applicationContext
    return produceState(emptyMap<Uri, AudioWaveform>(), uris, paused) {
        if (paused) return@produceState
        value = value.filterKeys { it in uris }
        // Do not evict and re-decode previously visible tracks on every lane change.
        val missing = uris.filterNot(value::containsKey)
        if (missing.isEmpty()) return@produceState
        kotlinx.coroutines.delay(120)
        missing.forEach { uri ->
            val waveform = withContext(Dispatchers.IO) {
                waveformLock.withLock {
                    waveformCache[uri] ?: decodeWaveform(context, uri)?.also {
                        waveformCache[uri] = it
                        if (waveformCache.size > 16) waveformCache.remove(waveformCache.keys.first())
                    }
                }
            }
            if (waveform != null) value = value + (uri to waveform)
        }
    }.value
}

internal suspend fun decodeWaveform(context: Context, uri: Uri): AudioWaveform? {
    val extractor = MediaExtractor()
    var decoder: MediaCodec? = null
    try {
        extractor.setDataSource(context, uri, null)
        val index = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return AudioWaveform(20_000, 0, FloatArray(0))
        val format = extractor.getTrackFormat(index)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
        val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        val accumulator = WaveformAccumulator(duration)
        extractor.selectTrack(index)
        val codec = MediaCodec.createDecoderByType(mime)
        decoder = codec
        codec.configure(format, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var inputEnded = false
        var outputEnded = false
        var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var encoding = AudioFormat.ENCODING_PCM_16BIT
        var lastProgress = android.os.SystemClock.elapsedRealtime()
        while (!outputEnded) {
            currentCoroutineContext().ensureActive()
            var advanced = false
            if (!inputEnded) {
                val input = codec.dequeueInputBuffer(5_000)
                if (input >= 0) {
                    val buffer = requireNotNull(codec.getInputBuffer(input))
                    val size = extractor.readSampleData(buffer, 0)
                    inputEnded = size < 0
                    codec.queueInputBuffer(input, 0, size.coerceAtLeast(0), extractor.sampleTime.coerceAtLeast(0),
                        if (inputEnded) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    if (!inputEnded) extractor.advance()
                    advanced = true
                }
            }
            when (val output = codec.dequeueOutputBuffer(info, 5_000)) {
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val pcm = codec.outputFormat
                    sampleRate = pcm.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = pcm.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    encoding = if (pcm.containsKey(MediaFormat.KEY_PCM_ENCODING)) pcm.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        else AudioFormat.ENCODING_PCM_16BIT
                    advanced = true
                }
                in 0..Int.MAX_VALUE -> {
                    try {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            codec.getOutputBuffer(output)?.let { buffer ->
                                buffer.limit(info.offset + info.size)
                                buffer.position(info.offset)
                                decodePcmPeaks(buffer, encoding, sampleRate, channels, info.presentationTimeUs, accumulator)
                            }
                        }
                        outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    } finally {
                        codec.releaseOutputBuffer(output, false)
                    }
                    advanced = true
                }
            }
            val now = android.os.SystemClock.elapsedRealtime()
            if (advanced) lastProgress = now
            else if (now - lastProgress > 5_000L) return null
        }
        return accumulator.finish(duration)
    } catch (error: kotlinx.coroutines.CancellationException) {
        throw error
    } catch (_: Exception) {
        return null
    } finally {
        runCatching { decoder?.release() }
        extractor.release()
    }
}

internal fun decodePcmPeaks(
    buffer: ByteBuffer, encoding: Int, sampleRate: Int, channels: Int, startUs: Long, accumulator: WaveformAccumulator
) {
    if (sampleRate <= 0 || channels <= 0) return
    val sampleBytes = when (encoding) {
        AudioFormat.ENCODING_PCM_8BIT -> 1
        AudioFormat.ENCODING_PCM_16BIT -> 2
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
        AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
        else -> return
    }
    buffer.order(ByteOrder.nativeOrder())
    var frame = 0L
    while (buffer.remaining() >= sampleBytes * channels) {
        var peak = 0f
        repeat(channels) {
            val sample = when (encoding) {
                AudioFormat.ENCODING_PCM_8BIT -> ((buffer.get().toInt() and 255) - 128) / 128f
                AudioFormat.ENCODING_PCM_16BIT -> buffer.short / 32_768f
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                    val low = buffer.get().toInt() and 255
                    val middle = buffer.get().toInt() and 255
                    val high = buffer.get().toInt()
                    (low or (middle shl 8) or (high shl 16)) / 8_388_608f
                }
                AudioFormat.ENCODING_PCM_32BIT -> buffer.int / 2_147_483_648f
                else -> buffer.float
            }
            if (sample.isFinite()) peak = maxOf(peak, abs(sample))
        }
        accumulator.add(startUs + frame * 1_000_000L / sampleRate, peak)
        frame++
    }
}
