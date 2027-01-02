package com.framevideoeditor

import org.junit.Assert.*
import org.junit.Test

class ClipOrderTest {
    private val ids = listOf("a","b","c","d","e")
    private fun drag(id: String, slot: Int) = ClipMove(ids,id,slot).applyTo(ids) { it }
    @Test fun changesOnlyDraggedItem() {
        assertEquals("bcade",drag("a",3)!!.joinToString(""))
        assertEquals("eabcd",drag("e",0)!!.joinToString(""))
        assertEquals("acdeb",drag("b",5)!!.joinToString(""))
        for (id in ids) for (slot in 0..ids.size) {
            val result = drag(id,slot) ?: continue
            assertEquals(ids.sorted(),result.sorted())
            assertEquals(ids-id,result-id)
        }
    }
    @Test fun staleOrStationaryDropsDoNothing() {
        assertNull(drag("a",0))
        assertNull(drag("c",3))
        assertNull(drag("missing",2))
        assertNull(ClipMove(ids,"c",0).applyTo(ids.reversed()) { it })
        assertNull(ClipMove(ids,"b",5).applyTo(ids.dropLast(1)) { it })
    }
    @Test fun edgesAndMixedDurations() {
        val cuts = listOf(0L, 2000L, 9000L, 10000L)
        assertEquals(0, insertionSlot(cuts,-100))
        assertEquals(1, insertionSlot(cuts,5499))
        assertEquals(2, insertionSlot(cuts,5500))
        assertEquals(3, insertionSlot(cuts,12000))
        assertTrue(edgeVelocity(.01f)<0)
        assertTrue(edgeVelocity(.99f)>0)
        assertEquals(0.0,edgeVelocity(.5f),0.0)
    }
}
