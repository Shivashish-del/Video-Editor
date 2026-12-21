package com.framevideoeditor.domain

sealed interface TimelineCommand {
    fun apply(clips: List<EditorClip>): List<EditorClip>
    fun undo(clips: List<EditorClip>): List<EditorClip>
}

data class TrimClipCommand(val clipId: String, val range: TimelineRange) : TimelineCommand {
    override fun apply(clips: List<EditorClip>) = clips.map { if (it.id == clipId) it.copy(startMs = range.startMs, endMs = range.endMs) else it }
    override fun undo(clips: List<EditorClip>) = clips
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
    override fun undo(clips: List<EditorClip>) = clips.filterNot { it.id == clipId + "-split-" + atMs }
        .map { if (it.id == clipId) it.copy(endMs = 0) else it }
}

data class DeleteClipCommand(val clipId: String) : TimelineCommand {
    override fun apply(clips: List<EditorClip>) = clips.filterNot { it.id == clipId }
    override fun undo(clips: List<EditorClip>) = clips
}

data class ReorderClipCommand(val from: Int, val to: Int) : TimelineCommand {
    override fun apply(clips: List<EditorClip>): List<EditorClip> {
        if (from !in clips.indices || to !in clips.indices) return clips
        return clips.toMutableList().also { it.add(to, it.removeAt(from)) }
    }
    override fun undo(clips: List<EditorClip>) = ReorderClipCommand(to, from).apply(clips)
}

class TimelineCommandHistory(private val limit: Int = 100) {
    private val undoStack = ArrayDeque<TimelineCommand>()
    private val redoStack = ArrayDeque<TimelineCommand>()
    fun execute(command: TimelineCommand, clips: List<EditorClip>): List<EditorClip> {
        if (undoStack.size == limit) undoStack.removeFirst()
        undoStack.addLast(command); redoStack.clear()
        return command.apply(clips)
    }
    fun undo(clips: List<EditorClip>): List<EditorClip>? =
        undoStack.removeLastOrNull()?.also { redoStack.addLast(it) }?.undo(clips)
    fun redo(clips: List<EditorClip>): List<EditorClip>? =
        redoStack.removeLastOrNull()?.also { undoStack.addLast(it) }?.apply(clips)
}