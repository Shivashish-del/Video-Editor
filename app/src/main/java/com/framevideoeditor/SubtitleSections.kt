package com.framevideoeditor

internal const val AUTO_SUBTITLE_LIMIT_MS = 30 * 60_000L
private const val SECTION_MS = 56_000L
private const val CONTEXT_MS = 2_000L

internal data class SubtitleSection(
    val startMs: Long,
    val endMs: Long,
    val audioStartMs: Long,
    val audioEndMs: Long
) {
    fun sourceTime(audioOffsetMs: Long): Long? {
        if (audioOffsetMs !in 0 until (audioEndMs - audioStartMs)) return null
        return (audioStartMs + audioOffsetMs).takeIf { it in startMs until endMs }
    }
}

internal fun subtitleSections(startMs: Long, endMs: Long): List<SubtitleSection> {
    require(startMs >= 0 && endMs > startMs && endMs - startMs <= AUTO_SUBTITLE_LIMIT_MS) {
        "Trim the clip to 30 minutes or less."
    }
    if (endMs - startMs <= SECTION_MS + 2 * CONTEXT_MS) {
        return listOf(SubtitleSection(startMs, endMs, startMs, endMs))
    }
    return (startMs until endMs step SECTION_MS).map { start ->
        val end = start + minOf(SECTION_MS, endMs - start)
        SubtitleSection(start, end, maxOf(startMs, start - CONTEXT_MS), end + minOf(CONTEXT_MS, endMs - end))
    }
}
