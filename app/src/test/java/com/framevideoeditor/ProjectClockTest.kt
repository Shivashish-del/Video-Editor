package com.framevideoeditor

import org.junit.Assert.*
import org.junit.Test

class ProjectClockTest {
    private fun normal(seconds: Long) = ClipTimeMap(longArrayOf(0,seconds*1000000), floatArrayOf(1f))
    @Test fun clipJumpAndEnd() {
        val clock = ProjectClock(List(11) {normal(57)} + normal(55))
        assertEquals(682000000L, clock.total)
        assertEquals(8 to 0L,clock.locate(456000000L))
        assertEquals(11 to 0L,clock.locate(627000000L))
        assertEquals(11 to 55000L,clock.locate(clock.total))
        assertEquals(0 to 0L,clock.locate(-1))
        assertEquals(clock.total, parseProjectTime("11:22",clock.total))
        assertEquals(12345000L,parseProjectTime("0:12.345",clock.total))
        for (bad in listOf("11:22.001","0:60","-1","5.","12:00.0010","2147483647:59:59"))
            assertNull(parseProjectTime(bad,clock.total))
    }

    @Test fun zoomAndScrubAcrossLongProjects() {
        for (count in listOf(50,100)) {
            val clock = ProjectClock(List(count) { normal(36) })
            assertEquals(count*36000000L,clock.window(0f))
            var zoom = 0f
            repeat(20) { zoom = clock.zoomBy(zoom,2f) }
            assertEquals(500000L,clock.window(zoom))
            repeat(20) { zoom = clock.zoomBy(zoom,.5f) }
            assertEquals(clock.total, clock.window(zoom))
            repeat(10000) {
                val target = (it*72893L % (clock.total/1000))*1000
                val us = if (it%2 == 0) target else clock.total-target
                val (index,ms) = clock.locate(us)
                assertEquals(us,clock.position(index,ms))
                assertEquals(us,parseProjectTime(projectStamp(us),clock.total))
            }
        }
    }

    @Test fun speedChangeAndCut() {
        val ramp = ClipTimeMap(longArrayOf(0,2000000,4000000),floatArrayOf(.5f,2f))
        val clock = ProjectClock(listOf(ramp,normal(20)))
        assertEquals(0 to 3000L,clock.locate(4500000L))
        assertEquals(1 to 0L,clock.locate(5000000L))
        assertEquals(4500000L,clock.position(0,3000))
    }
}
