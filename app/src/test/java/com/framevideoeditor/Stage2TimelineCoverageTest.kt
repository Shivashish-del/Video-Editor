package com.framevideoeditor

import com.framevideoeditor.domain.*
import org.junit.Assert.assertEquals
import org.junit.Test

class Stage2TimelineCoverageTest {
    @Test fun reorderRebuildsContiguousTimeline() {
        val input = listOf(
            ClipLayout("a", TimelineRange(0, 1000)),
            ClipLayout("b", TimelineRange(1000, 3000)),
            ClipLayout("c", TimelineRange(3000, 3500))
        )
        val output = reorderLayouts(input, 2, 0)
        assertEquals(listOf("c", "a", "b"), output.map { it.clipId })
        assertEquals(listOf(0L, 500L, 1500L), output.map { it.range.startMs })
    }

    @Test fun rippleDeleteMaintainsFollowingDurations() {
        val input = listOf(
            ClipLayout("a", TimelineRange(0, 1000)),
            ClipLayout("b", TimelineRange(1000, 2200)),
            ClipLayout("c", TimelineRange(2200, 3000))
        )
        val output = rippleDelete(input, "b")
        assertEquals(listOf("a", "c"), output.map { it.clipId })
        assertEquals(TimelineRange(1000, 1800), output[1].range)
    }

    @Test fun handleEditsAndHistoryPreservePlayheadAndOppositeBoundary() {
        val view = TimelineViewport(10000, 100f, 5000)
        val original = TimelineRange(1000, 9000)
        val left = trimHandleFromPixel(view, -300f, original, 10000, true)
        val both = trimHandleFromPixel(view, 200f, left, 10000, false)
        assertEquals(TimelineRange(2000, 9000), left)
        assertEquals(TimelineRange(2000, 7000), both)
        assertEquals(5000L, view.timeAt(0f))
        val clips = listOf(EditorClip("a", "video", 1000, 9000), EditorClip("b", "other"))
        for (command in listOf(TrimClipCommand("a", both), SplitClipCommand("a", 3000),
            DeleteClipCommand("a"), ReorderClipCommand(0, 1))) {
            val history = TimelineCommandHistory()
            val edited = history.execute(command, clips)
            assertEquals(clips, history.undo(edited))
            assertEquals(edited, history.redo(clips))
        }
    }

    @Test fun frameStepsDoNotDriftOrEscapeTheSource() {
        var position = 0L
        repeat(30) { position = adjacentFrameMs(position, 2000, 30f, true) }
        assertEquals(1000L, position)
        assertEquals(967L, adjacentFrameMs(position, 2000, 30f, false))
        assertEquals(0L, adjacentFrameMs(0, 2000, 30f, false))
        assertEquals(2000L, adjacentFrameMs(2000, 2000, 30f, true))
    }
}
