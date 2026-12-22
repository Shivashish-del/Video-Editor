package com.framevideoeditor

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.matcher.IntentMatchers
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createComposeRule
import com.framevideoeditor.domain.TimelineRange
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class EditorLaunchTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun importTrimUndoRedoAndPreview() {
        val fixture = ui.activity.cacheDir.resolve("clock.mp4")
        InstrumentationRegistry.getInstrumentation().context.assets.open("clock.mp4").use { input ->
            fixture.outputStream().use { input.copyTo(it) }
        }
        Intents.init()
        try {
            Intents.intending(IntentMatchers.hasAction(Intent.ACTION_OPEN_DOCUMENT))
                .respondWith(Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(fixture))))
            ui.onNodeWithContentDescription("Add clips").performScrollTo().performClick()
            val initial = hasStateDescription("In 0 ms, out 10000 ms, playhead 0 ms")
            ui.waitUntil(60000) { ui.onAllNodes(initial).fetchSemanticsNodes().isNotEmpty() }
            ui.onNode(initial).performScrollTo().performTouchInput {
                swipe(center, Offset(width * .59f, centerY))
            }
            val edited = SemanticsMatcher("trimmed in point and stationary playhead") {
                val value = it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.StateDescription)
                value != null && value.matches(Regex("In [1-3][0-9]{3} ms, out 10000 ms, playhead 0 ms"))
            }
            ui.onNode(edited).assertExists()
            ui.onNodeWithContentDescription("Undo").performClick()
            ui.waitUntil(60000) { ui.onAllNodes(initial).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithContentDescription("Redo").performClick()
            ui.waitUntil(60000) { ui.onAllNodes(edited).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithContentDescription("Full-screen preview").performScrollTo().performClick()
            ui.onNodeWithContentDescription("Close preview").performClick()
            ui.onNodeWithContentDescription("Close preview").assertDoesNotExist()
            ui.onNode(edited).assertExists()
        } finally {
            Intents.release()
        }
    }

    @Test fun emptyEditorOffersImport() {
        ui.onNodeWithContentDescription("Add clips").assertExists()
        ui.onNodeWithContentDescription("Full-screen preview").assertIsNotEnabled()
    }
}

class TimelineGestureTest {
    @get:Rule val ui = createComposeRule()

    @Test fun eachHandleCommitsOnceAndNeverSeeks() {
        val saved = mutableStateOf(TimelineRange(0, 10000))
        val seeks = mutableListOf<Long>()
        var commits = 0
        ui.setContent {
            TimelineScrubber(10000, 5000, saved.value, { seeks.add(it) }, {
                commits++
                saved.value = it
            }, Modifier.testTag("track"))
        }
        val track = ui.onNodeWithTag("track")
        track.performTouchInput {
            swipe(Offset(width * .275f, centerY), Offset(width * .365f, centerY))
        }
        val first = saved.value
        assertTrue(first.startMs in 1800L..2200L)
        assertEquals(10000L, first.endMs)
        track.performTouchInput {
            swipe(Offset(width * .725f, centerY), Offset(width * .635f, centerY))
        }
        ui.runOnIdle {
            assertEquals(first.startMs, saved.value.startMs)
            assertTrue(saved.value.endMs in 7800L..8200L)
            assertEquals(2, commits)
            assertTrue(seeks.isEmpty())
        }
    }

    @Test fun scrubSnapsToEdgeAndPinchChangesScaleWithoutEditing() {
        val seeks = mutableListOf<Long>()
        ui.setContent {
            TimelineScrubber(10000, 5000, TimelineRange(1000, 9000),
                { seeks.add(it) }, { fail("Unexpected trim") }, Modifier.testTag("track"))
        }
        val track = ui.onNodeWithTag("track")
        track.performTouchInput {
            swipe(center, Offset(width * .32f + 4f, centerY))
        }
        ui.runOnIdle {
            assertEquals(9000L, seeks.last())
            seeks.clear()
        }
        track.performTouchInput {
            down(0, Offset(width * .4f, centerY))
            down(1, Offset(width * .6f, centerY))
            updatePointerTo(0, Offset(width * .3f, centerY))
            updatePointerTo(1, Offset(width * .7f, centerY))
            move()
            up(0)
            up(1)
        }
        ui.runOnIdle { assertTrue(seeks.isEmpty()) }
        track.performTouchInput { swipe(center, Offset(width * .32f, centerY)) }
        ui.runOnIdle { assertTrue(seeks.last() in 6900L..7100L) }
    }

    @Test fun overlayTrackMovesItsIndependentInPoint() {
        val range = mutableStateOf(TimelineRange(2000, 8000))
        ui.setContent {
            TimedOverlayTrack("TEXT", range.value, 10000, true, {}, { range.value = it }, Modifier.testTag("text-track"))
        }
        val track = ui.onNodeWithTag("overlay-track-TEXT")
        track.performTouchInput { swipe(Offset(width * .2f, centerY), Offset(width * .3f, centerY)) }
        ui.runOnIdle {
            assertTrue(range.value.startMs in 2900L..3100L)
            assertEquals(8000L, range.value.endMs)
        }
    }
}
