package com.framevideoeditor

import kotlin.math.abs

internal const val MOVE_HOLD_MS = 400L

internal fun clipAtTime(boundaries: List<Long>, time: Long): Int {
    val found = boundaries.binarySearch(time)
    return (if (found >= 0) found else -found - 2).coerceIn(0, boundaries.size - 2)
}

// Slot 0 precedes the first clip, n follows the last. Reject stale gestures.
internal data class ClipMove(val order: List<String>, val source: String, val slot: Int) {
    val from = order.indexOf(source)
    val to = if (slot > from) slot - 1 else slot
    fun <T> applyTo(items: List<T>, id: (T) -> String): List<T>? {
        if (from < 0 || to !in items.indices || to == from || items.size != order.size ||
            order.toSet().size != order.size || items.indices.any { id(items[it]) != order[it] }) return null
        return items.toMutableList().apply { add(to, removeAt(from)) }
    }
}

internal fun insertionSlot(cuts: List<Long>, time: Long): Int {
    val i = clipAtTime(cuts, time)
    return if (time < cuts[i] + (cuts[i+1]-cuts[i])/2) i else i+1
}

internal fun edgeVelocity(fraction: Float): Double {
    val distance = ((abs(fraction - .5f) - .36f) / .14f).coerceIn(0f, 1f)
    return (if (fraction < .5f) -1.6 else 1.6) * distance * distance
}

internal fun List<AudioTrackItem>.followClips(before: List<Clip>, after: List<Clip>): List<AudioTrackItem> {
    if (isEmpty()) return this
    val old = ProjectClock(before.map { it.timeMap() })
    val new = ProjectClock(after.map { it.timeMap() })
    return map { track ->
        if (track.loop) return@map track
        // Older drafts have no explicit owner. Only migrate matching extractions at the original cut.
        val owner = track.sourceClipId ?: before.indices.firstOrNull { i ->
            before[i].audioDetached && track.start == old.cuts[i]/1000 &&
                track.name.startsWith("Clip ${i+1} · ") && track.uri.path?.contains("/extracted-audio/") == true
        }?.let { before[it].id } ?: return@map track
        val from = before.indexOfFirst { it.id == owner }
        val to = after.indexOfFirst { it.id == owner }
        if (from < 0 || to < 0) return@map track
        val name = if (track.name.startsWith("Clip ${from+1} · "))
            "Clip ${to+1} · " + track.name.substringAfter(" · ") else track.name
        track.copy(sourceClipId = owner, name = name,
            start = (track.start - old.cuts[from]/1000 + new.cuts[to]/1000).coerceAtLeast(0L))
    }
}
