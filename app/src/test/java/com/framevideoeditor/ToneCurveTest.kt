package com.framevideoeditor

import org.junit.Assert.*
import org.junit.Test

class ToneCurveTest {
    @Test fun masterThenRed() {
        val inverse = listOf(TonePoint(0,255), TonePoint(255,0))
        val pixels = mapOf(ToneChannel.Master to inverse, ToneChannel.Red to inverse).lookupPixels()
        for (i in 0..255) {
            assertEquals(i, pixels[i] ushr 16 and 255)
            assertEquals(255-i, pixels[i] ushr 8 and 255)
            assertEquals(255-i, pixels[i] and 255)
        }
    }

    @Test fun peaksDoNotOvershoot() {
        val nodes = listOf(TonePoint(0,0),TonePoint(80,210),TonePoint(132,68),TonePoint(255,255))
        nodes.forEach { assertEquals(it.y.toFloat(), nodes.sampleTone(it.x.toFloat()), .001f) }
        for (x in 80..132) assertTrue(nodes.sampleTone(x.toFloat()) in 68f..210f)
    }
}
