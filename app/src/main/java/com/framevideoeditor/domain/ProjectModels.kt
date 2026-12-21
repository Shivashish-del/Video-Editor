package com.framevideoeditor.domain

import kotlinx.serialization.Serializable

@Serializable
data class EditorProject(
    val id: String, val name: String, val createdAt: Long, val updatedAt: Long,
    val canvas: CanvasSettings = CanvasSettings(), val tracks: List<EditorTrack> = emptyList()
)
@Serializable data class CanvasSettings(val aspectRatio: AspectRatio = AspectRatio.PORTRAIT, val background: CanvasBackground = CanvasBackground.Solid("#000000"))
@Serializable enum class AspectRatio { ORIGINAL, PORTRAIT, LANDSCAPE, SQUARE, FOUR_FIVE, FOUR_THREE, THREE_FOUR, ULTRAWIDE }
@Serializable sealed interface CanvasBackground {
    @Serializable data class Solid(val color: String) : CanvasBackground
    @Serializable data class Gradient(val start: String, val end: String) : CanvasBackground
    @Serializable data class Image(val uri: String) : CanvasBackground
    @Serializable data class BlurredVideo(val radius: Int = 24) : CanvasBackground
}
@Serializable data class EditorTrack(
    val id: String, val kind: TrackKind, val name: String, val clips: List<EditorClip> = emptyList(),
    val muted: Boolean = false, val locked: Boolean = false
)
@Serializable enum class TrackKind { VIDEO, OVERLAY, AUDIO, ADJUSTMENT }
@Serializable data class EditorClip(
    val id: String, val sourceUri: String, val startMs: Long = 0, val endMs: Long = 0,
    val effects: List<EffectInstance> = emptyList(), val properties: Map<String, Float> = emptyMap(),
    val keyframes: List<Keyframe> = emptyList()
)
@Serializable data class Keyframe(val property: String, val timeMs: Long, val value: Float, val easing: Easing = Easing.LINEAR)
@Serializable enum class Easing { LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT }