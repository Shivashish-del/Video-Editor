package com.framevideoeditor

internal enum class RewardPlacement(val label: String, val lasting: Boolean) {
    Effects("Effects", true), Export("Export", false), Adjust("Adjust", true)
}

internal enum class RewardResult { Earned, Closed, Unavailable }

/** Full-screen callbacks can arrive more than once and dismissal alone grants nothing. */
internal class RewardCallback {
    private var earned = false
    private var finished = false

    fun earned() {
        if (!finished) earned = true
    }

    fun finish(unavailable: Boolean = false): RewardResult? {
        if (finished) return null
        finished = true
        return when {
            unavailable -> RewardResult.Unavailable
            earned -> RewardResult.Earned
            else -> RewardResult.Closed
        }
    }
}

internal class ProjectRewards(
    private val isUnlocked: (RewardPlacement) -> Boolean,
    private val unlock: (RewardPlacement) -> Unit
) {
    private var exportReward = false

    fun needsReward(placement: RewardPlacement): Boolean =
        if (placement.lasting) !isUnlocked(placement) else !exportReward

    fun unlockIfEarned(placement: RewardPlacement, result: RewardResult): Boolean {
        if (result != RewardResult.Earned) return false
        if (placement.lasting) unlock(placement) else exportReward = true
        return true
    }

    fun exportSaved() { exportReward = false }
}
