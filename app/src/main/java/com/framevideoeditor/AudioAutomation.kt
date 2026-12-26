package com.framevideoeditor

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

internal data class AudioSection(val durationMs: Long, val gain: Float, val points: List<EditKeyframe>, val sourceMs: (Long) -> Long = { it })

internal fun musicGainSchedule(sections: List<AudioSection>, fallback: Float): (Long) -> Float {
    val ends = sections.runningFold(0L) { total, section -> total + section.durationMs }
    return { timeMs ->
        if (sections.isEmpty()) fallback
        else {
            val time = timeMs.coerceIn(0L, (ends.last() - 1L).coerceAtLeast(0L))
            val found = ends.binarySearch(time)
            val index = (if (found >= 0) found else -found - 2).coerceIn(sections.indices)
            val section = sections[index]
            if (section.points.isEmpty()) section.gain else section.points.valueAt(section.sourceMs(time - ends[index]))
        }
    }
}

// Each instance belongs to one export. The music instance counts continuously across loop boundaries.
@UnstableApi
internal class AudioAutomation(
    private val durationUs: Long? = null,
    private val gainAtMs: (Long) -> Float
) : BaseAudioProcessor() {
    private var frames = 0L
    private var rate = 0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val format = inputAudioFormat
        if (rate != 0 && rate != format.sampleRate) frames = frames * format.sampleRate / rate
        rate = format.sampleRate
        val output = replaceOutputBuffer(inputBuffer.remaining())
        var lastMillisecond = -1L
        var gain = 1f
        val endFrame = durationUs?.let { (it / 1_000_000L) * rate + (it % 1_000_000L * rate + 999_999L) / 1_000_000L }
            ?: Long.MAX_VALUE
        while (inputBuffer.remaining() >= format.bytesPerFrame) {
            if (frames >= endFrame) {
                inputBuffer.position(inputBuffer.limit())
                break
            }
            val timeMs = frames * 1_000L / rate
            if (lastMillisecond != timeMs) {
                gain = gainAtMs(timeMs).coerceIn(0f, 1f)
                lastMillisecond = timeMs
            }
            repeat(format.channelCount) {
                if (format.encoding == C.ENCODING_PCM_16BIT) output.putShort((inputBuffer.short * gain).toInt().toShort())
                else output.putFloat(inputBuffer.float * gain)
            }
            frames++
        }
        output.flip()
    }
}
