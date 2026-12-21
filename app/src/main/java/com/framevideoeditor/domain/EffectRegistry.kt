package com.framevideoeditor.domain

interface EditorEffect {
    val id: String
    val displayName: String
    fun apply(frame: Any, parameters: Map<String, Float>): Any = frame
}
data class EffectInstance(val effectId: String, val parameters: Map<String, Float> = emptyMap(), val keyframes: List<Keyframe> = emptyList())
class EffectRegistry {
    private val effects = linkedMapOf<String, EditorEffect>()
    fun register(effect: EditorEffect) { effects[effect.id] = effect }
    fun get(effectId: String): EditorEffect? = effects[effectId]
    fun all(): List<EditorEffect> = effects.values.toList()
    fun isEmpty(): Boolean = effects.isEmpty()
}