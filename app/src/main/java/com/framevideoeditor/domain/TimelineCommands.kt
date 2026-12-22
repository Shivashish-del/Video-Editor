package com.framevideoeditor.domain

sealed interface TimelineCommand {
    fun apply(clips: List<EditorClip>): List<EditorClip>
}

data class TrimClipCommand(val clipId: String, val range: TimelineRange) : TimelineCommand {
    override fun apply(clips: List<EditorClip>) = clips.map { if (it.id == clipId) it.copy(startMs = range.startMs, endMs = range.endMs) else it }
}

data class SplitClipCommand(val clipId: String, val atMs: Long) : TimelineCommand {
    override fun apply(clips: List<EditorClip>): List<EditorClip> {
        val index = clips.indexOfFirst { it.id == clipId }
        if (index < 0) return clips
        val clip = clips[index]
        if (atMs <= clip.startMs || (clip.endMs > 0 && atMs >= clip.endMs)) return clips
        val left = clip.copy(endMs = atMs)
        val right = clip.copy(id = clip.id + "-split-" + atMs, startMs = atMs)
        return clips.toMutableList().also { it[index] = left; it.add(index + 1, right) }
    }
}

data class DeleteClipCommand(val clipId: String) : TimelineCommand {
    override fun apply(clips: List<EditorClip>) = clips.filterNot { it.id == clipId }
}

data class ReorderClipCommand(val from: Int, val to: Int) : TimelineCommand {
    override fun apply(clips: List<EditorClip>): List<EditorClip> {
        if (from !in clips.indices || to !in clips.indices) return clips
        return clips.toMutableList().also { it.add(to, it.removeAt(from)) }
    }
}

// Store the original ranges and ordering, including data lost by deletion or splitting.
class TimelineCommandHistory(private val limit: Int = 100) {
    init { require(limit > 0) }
    private val undoStack = ArrayDeque<List<EditorClip>>()
    private val redoStack = ArrayDeque<List<EditorClip>>()

    fun execute(command: TimelineCommand, clips: List<EditorClip>): List<EditorClip> {
        val updated = command.apply(clips)
        if (updated == clips) return clips
        if (undoStack.size == limit) undoStack.removeFirst()
        undoStack.addLast(clips.toList())
        redoStack.clear()
        return updated
    }

    fun undo(clips: List<EditorClip>): List<EditorClip>? =
        undoStack.removeLastOrNull()?.also { redoStack.addLast(clips.toList()) }

    fun redo(clips: List<EditorClip>): List<EditorClip>? =
        redoStack.removeLastOrNull()?.also { undoStack.addLast(clips.toList()) }
}
