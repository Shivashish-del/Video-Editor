package com.framevideoeditor

import android.media.AudioFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleasePlaybackTest {
    @Test fun sourceClockRestoresIntermediateEasedValuesAcrossSpeedChanges() {
        val clock = ClipTimeMap(longArrayOf(0, 400_000, 1_200_000), floatArrayOf(.5f, 2f))
        val points = listOf(EditKeyframe(0, 0f, KeyEasing.EaseIn), EditKeyframe(1_200, 1f))
        assertEquals(1_200_000L, clock.durationUs)
        assertEquals(900_000L, clock.outputAt(600_000))
        assertEquals(600_000L, clock.sourceAt(900_000))
        assertEquals(.25f, points.valueAt(clock.sourceAt(900_000) / 1000L), .0001f)
        assertEquals(.75f, KeyEasing.EaseOut.apply(.5f), .0001f)
        assertEquals(.15625f, KeyEasing.Smooth.apply(.25f), .0001f)
    }

    @Test fun changingAnExistingValueRetainsItsOutgoingEasing() {
        val channel = EditChannel.TextScale
        val curves = mapOf(channel to listOf(EditKeyframe(0, 1f, KeyEasing.Hold), EditKeyframe(200, 2f)))
        val updated = curves.withKey(channel, 0, 1.2f, 0, 1f)
        assertEquals(1.2f, updated.value(channel, 199, 0f), 0f)
        assertEquals(2f, updated.value(channel, 200, 0f), 0f)
    }

    @Test fun pcmPeaksUseActualStereoSamplesAndSourceTime() {
        val pcm = ByteBuffer.allocate(12).order(ByteOrder.nativeOrder()).apply {
            putShort(0); putShort(0)
            putShort(8_192); putShort(-24_576)
            putShort(0); putShort(0)
            flip()
        }
        val accumulator = WaveformAccumulator(300_000L)
        decodePcmPeaks(pcm, AudioFormat.ENCODING_PCM_16BIT, 10, 2, 0, accumulator)
        val waveform = accumulator.finish(300_000L)
        assertEquals(0f, waveform.peak(0, 100_000), 0f)
        assertEquals(.75f, waveform.peak(100_000, 200_000), 0f)
        assertEquals(0f, waveform.peak(200_000, 300_000), 0f)
        assertEquals(.75f, waveform.loopPeak(285_000, 405_000), 0f)
        assertTrue(waveform.peak(300_000, 400_000) == 0f)
    }
}
