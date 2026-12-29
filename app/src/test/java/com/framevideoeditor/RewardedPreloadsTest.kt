package com.framevideoeditor

import org.junit.Assert.*
import org.junit.Test

class RewardedPreloadsTest {
    @Test fun offlineCheckDoesNotConsumeOrReuseExpiredRewards() {
        var now = 0L
        val cache = RewardedPreloads<String> { now }
        for (placement in RewardPlacement.entries) {
            assertFalse(cache.hasReady(placement))
            cache.warm(placement, { it("cached") })
            assertTrue(cache.hasReady(placement))
            assertEquals("cached", cache.take(placement))
            assertFalse(cache.hasReady(placement))
            cache.warm(placement, { it("expired") })
            now += 60 * 60_000L
            assertFalse(cache.hasReady(placement))
            assertNull(cache.take(placement))
        }
    }

    @Test fun warmAndConfirmationShareOneLoadAndConsumeItOnce() {
        val cache = RewardedPreloads<String> { 0L }
        var complete: ((String?) -> Unit)? = null
        var loads = 0
        val load: ((String?) -> Unit) -> Unit = { loads++; complete = it }

        cache.warm(RewardPlacement.Effects, load)
        cache.warm(RewardPlacement.Effects, load) { ready ->
            assertTrue(ready)
            assertEquals("effects ad", cache.take(RewardPlacement.Effects))
        }

        assertEquals(1, loads)
        checkNotNull(complete)("effects ad")
        assertNull(cache.take(RewardPlacement.Effects))
        assertNull(cache.take(RewardPlacement.Export))
    }

    @Test fun consentChangesDiscardPendingAndReadyAds() {
        val cache = RewardedPreloads<String> { 0L }
        var complete: ((String?) -> Unit)? = null
        var ready: Boolean? = null
        cache.warm(RewardPlacement.Effects, { it("effects ad") })
        cache.warm(RewardPlacement.Adjust, { complete = it }) { ready = it }

        cache.clear()
        checkNotNull(complete)("stale ad")

        assertEquals(false, ready)
        assertNull(cache.take(RewardPlacement.Effects))
        assertNull(cache.take(RewardPlacement.Adjust))
    }

    @Test fun failuresCanBeRetriedAndExpiredAdsAreReplaced() {
        var time = 0L
        val cache = RewardedPreloads<String> { time }
        cache.warm(RewardPlacement.Export, { it(null) }) { assertFalse(it) }
        cache.warm(RewardPlacement.Export, { it("first ad") })
        time += 55 * 60_000L
        assertNull(cache.take(RewardPlacement.Export))
        cache.warm(RewardPlacement.Export, { it("new ad") })
        assertEquals("new ad", cache.take(RewardPlacement.Export))
    }
}
