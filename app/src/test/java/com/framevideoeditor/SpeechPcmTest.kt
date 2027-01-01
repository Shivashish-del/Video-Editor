package com.framevideoeditor

import java.io.File
import kotlinx.coroutines.runBlocking
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class SpeechPcmTest {
    @Test fun stereoResamplingKeepsVoiceAndRejectsAliasing() = runBlocking {
        val file = File.createTempFile("speech", ".pcm")
        try {
            fun generate(frequency: Double) {
                file.outputStream().buffered().use { out ->
                    repeat(44100) { i ->
                        val v = (12000 * sin(2*PI*frequency*i/44100)).roundToInt()
                        repeat(2) { out.write(v); out.write(v shr 8) }
                    }
                }
            }
            for (f in listOf(500.0,12500.0)) {
                generate(f)
                var n = 0
                var sum = 0.0
                file.speechSamples(44100,2) { data,count ->
                    repeat(count) { sum += data[it].toDouble()*data[it] }
                    n += count
                }
                assertEquals(16000,n)
                assertTrue(if (f == 500.0) sqrt(sum/n)>8000 else sqrt(sum/n)<100)
            }
        } finally { file.delete() }
    }

    @Test fun usesSpokenEndAndClipsAtNextCue() {
        val cues = listOf(TimedWord(100,"test",1300),TimedWord(2400,"two",3200)).toCaptionCues(3000)
        assertEquals(1420L,cues.first().endMs)
        assertEquals(3000L,cues.last().endMs)
        assertTrue(cues.all { it.automatic })
    }
}
