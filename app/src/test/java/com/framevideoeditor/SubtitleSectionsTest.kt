package com.framevideoeditor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleSectionsTest {
    @Test fun partitionsThirtyMinuteTrimIntoBoundedAudioWindows() {
        val start = 12_300L
        val end = start + AUTO_SUBTITLE_LIMIT_MS
        val sections = subtitleSections(start, end)
        assertEquals(start, sections.first().startMs)
        assertEquals(end, sections.last().endMs)
        assertTrue(sections.zipWithNext().all { (left, right) -> left.endMs == right.startMs })
        assertTrue(sections.all { it.audioStartMs >= start && it.audioEndMs <= end && it.audioEndMs - it.audioStartMs <= 60_000 })
    }

    @Test fun assignsBoundaryWordToOnlyOneSection() {
        val (first, second) = subtitleSections(10_000, 75_000)
        val boundary = second.startMs
        assertEquals(boundary - 1, first.sourceTime(boundary - first.audioStartMs - 1))
        assertNull(first.sourceTime(boundary - first.audioStartMs))
        assertNull(second.sourceTime(boundary - second.audioStartMs - 1))
        assertEquals(boundary, second.sourceTime(boundary - second.audioStartMs))
    }

    @Test fun keepsOneMinuteClipInOneRecognitionSession() {
        assertEquals(listOf(SubtitleSection(5_000, 65_000, 5_000, 65_000)), subtitleSections(5_000, 65_000))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsClipsBeyondThirtyMinutes() {
        subtitleSections(0, AUTO_SUBTITLE_LIMIT_MS + 1)
    }
}
