package com.framevideoeditor

import org.junit.Assert.*
import org.junit.Test

class RewardGateTest {
    @Test fun earlyDismissAndFailedShowDoNotUnlockAndDuplicateCallbacksCannotEarnTwice() {
        val dismissed = RewardCallback()
        assertEquals(RewardResult.Closed, dismissed.finish())
        dismissed.earned()
        assertNull(dismissed.finish())

        val failed = RewardCallback().apply { earned() }
        assertEquals(RewardResult.Unavailable, failed.finish(unavailable = true))
        assertNull(failed.finish())

        val watched = RewardCallback().apply { earned(); earned() }
        assertEquals(RewardResult.Earned, watched.finish())
        assertNull(watched.finish())
    }

    @Test fun exactlyThreeGatesAndTheTwoSectionRewardsAreIndependentPerProject() {
        val saved = mutableSetOf<RewardPlacement>()
        val gate = ProjectRewards({ it in saved }, { saved.add(it) })
        assertEquals(listOf(RewardPlacement.Effects, RewardPlacement.Export, RewardPlacement.Adjust), RewardPlacement.entries)
        assertFalse(gate.unlockIfEarned(RewardPlacement.Effects, RewardResult.Unavailable))
        assertTrue(gate.needsReward(RewardPlacement.Effects))
        assertTrue(gate.unlockIfEarned(RewardPlacement.Effects, RewardResult.Earned))
        val reopened = ProjectRewards({ it in saved }, { saved.add(it) })
        assertFalse(reopened.needsReward(RewardPlacement.Effects))
        assertTrue(reopened.needsReward(RewardPlacement.Adjust))
        assertTrue(reopened.unlockIfEarned(RewardPlacement.Adjust, RewardResult.Earned))
        assertEquals(setOf(RewardPlacement.Effects, RewardPlacement.Adjust), saved)
    }

    @Test fun unavailableSectionsAllowUseWithoutPersistingAnEarnedReward() {
        val saved = mutableSetOf<RewardPlacement>()
        val gate = ProjectRewards({ it in saved }, { saved.add(it) })
        assertFalse(gate.proceedAfterResult(RewardPlacement.Effects, RewardResult.Closed))
        assertTrue(gate.needsReward(RewardPlacement.Effects))
        assertTrue(gate.proceedAfterResult(RewardPlacement.Effects, RewardResult.Unavailable))
        assertFalse(gate.needsReward(RewardPlacement.Effects))
        assertTrue(gate.needsReward(RewardPlacement.Adjust))
        assertTrue(gate.proceedAfterResult(RewardPlacement.Adjust, RewardResult.Unavailable))
        assertFalse(gate.needsReward(RewardPlacement.Adjust))
        assertTrue(saved.isEmpty())
        val reopened = ProjectRewards({ it in saved }, { saved.add(it) })
        assertTrue(reopened.needsReward(RewardPlacement.Effects))
        assertTrue(reopened.needsReward(RewardPlacement.Adjust))
    }

    @Test fun unavailableExportAllowsRetryButNextExportRequiresAnotherAttempt() {
        val gate = ProjectRewards({ false }, { error("Export must not permanently unlock a project") })
        assertFalse(gate.proceedAfterResult(RewardPlacement.Export, RewardResult.Closed))
        assertTrue(gate.needsReward(RewardPlacement.Export))
        assertTrue(gate.proceedAfterResult(RewardPlacement.Export, RewardResult.Unavailable))
        assertFalse(gate.needsReward(RewardPlacement.Export))
        gate.exportSaved()
        assertTrue(gate.needsReward(RewardPlacement.Export))
    }

    @Test fun exportRewardSurvivesRetriesButIsConsumedAfterSave() {
        val gate = ProjectRewards({ false }, { error("Export must not permanently unlock a project") })
        assertTrue(gate.needsReward(RewardPlacement.Export))
        assertFalse(gate.unlockIfEarned(RewardPlacement.Export, RewardResult.Closed))
        assertTrue(gate.unlockIfEarned(RewardPlacement.Export, RewardResult.Earned))
        repeat(3) { assertFalse(gate.needsReward(RewardPlacement.Export)) }
        gate.exportSaved()
        assertTrue(gate.needsReward(RewardPlacement.Export))
    }
}
