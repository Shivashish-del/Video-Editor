package com.framevideoeditor

import java.text.BreakIterator
import java.util.Locale
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.random.Random

internal val textEffects = FinishEffect.entries.filter { it.category == EffectCategory.Text }.toSet()

internal data class TextEffectFrame(val label: String, val pose: EffectKeyframe)

private val countRange = Regex("""\s*(-?\d{1,9})\s*(?:→|->|to)\s*(-?\d{1,9})\s*""", RegexOption.IGNORE_CASE)

private fun sequenceOfCharacters(value: String): List<String> {
    val breaks = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(value) }
    return buildList {
        var start = breaks.first()
        var end = breaks.next()
        while (end != BreakIterator.DONE) {
            add(value.substring(start, end))
            start = end
            end = breaks.next()
        }
    }
}

private fun timecode(elapsedMs: Long): String {
    val seconds = elapsedMs.coerceAtLeast(0) / 1_000
    val values = listOf(seconds / 3_600, (seconds / 60) % 60, seconds % 60)
    return values.joinToString(":") { it.toString().padStart(2, '0') }
}

internal val TimedTextLayer.hasTextEffects: Boolean
    get() = textEffectsStrength.isNotEmpty() || curves.keys.any { it.textEffect }

internal fun TimedTextLayer.withTextEffect(effect: FinishEffect, strength: Float): TimedTextLayer =
    copy(textEffectsStrength = if (strength == 0f) textEffectsStrength - effect else textEffectsStrength + (effect to strength))

internal fun FinishEffect.sampleText(): String = when (this) {
    FinishEffect.CountUpDown -> "0 → 100"
    FinishEffect.Timecode -> "Timecode"
    else -> "Text"
}

internal fun TimedTextLayer.textEffectValue(channel: EditChannel): Float =
    channel.effect?.let { textEffectsStrength[it] } ?: 0f

internal fun TimedTextLayer.textEffectFrame(
    timeMs: Long, elapsedMs: Long = timeMs - startMs, lengthMs: Long = endMs - startMs, bypass: Boolean = false
): TextEffectFrame {
    var pose = poseAt(timeMs)
    if (bypass || !hasTextEffects) return TextEffectFrame(text, pose)
    val phase = (elapsedMs.toDouble() / lengthMs.coerceAtLeast(1L)).coerceIn(0.0, 1.0)
    fun amount(channel: EditChannel) = curves.value(channel, timeMs, textEffectValue(channel)).coerceIn(0f, 1f)
    fun active(channel: EditChannel) = channel in curves || textEffectValue(channel) > 0f
    fun progress(channel: EditChannel): Double =
        if (channel in curves) amount(channel).toDouble() else phase.pow(1.75 - 1.3 * amount(channel))
    var label = text
    if (amount(EditChannel.Timecode) > 0f) {
        label = timecode(elapsedMs)
    } else if (active(EditChannel.CountUpDown)) {
        val range = countRange.matchEntire(text)
        val from = range?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val to = range?.groupValues?.get(2)?.toLongOrNull() ?: text.trim().toLongOrNull()?.coerceIn(-999_999_999L, 999_999_999L) ?: 100L
        label = (from + (to - from) * progress(EditChannel.CountUpDown)).roundToLong().toString()
    }
    val randomize = amount(EditChannel.TextRandomizer) * (1.0 - phase)
    if (randomize > 0.0) {
        val random = Random(id.hashCode().toLong() + elapsedMs / 110)
        label = label.map { char ->
            if (random.nextDouble() >= randomize) char
            else when (char) {
                in '0'..'9' -> '0' + random.nextInt(10)
                in 'a'..'z' -> 'a' + random.nextInt(26)
                in 'A'..'Z' -> 'A' + random.nextInt(26)
                else -> char
            }
        }.joinToString("")
    }
    if (active(EditChannel.TextProgress)) {
        val chars = sequenceOfCharacters(label)
        label = chars.take((chars.size * progress(EditChannel.TextProgress)).toInt()).joinToString("")
    }
    val spacing = (amount(EditChannel.TextSpacing) * 5f).roundToLong().toInt()
    if (spacing > 0) label = label.split('\n').joinToString("\n") { line ->
        sequenceOfCharacters(line).joinToString("\u200A".repeat(spacing))
    }
    val transform = amount(EditChannel.TextTransform)
    if (transform > 0f) {
        val wave = sin(phase * 2 * PI).toFloat()
        pose = pose.copy(
            y = (pose.y + .23f * transform * wave).coerceIn(-.9f, .9f),
            scale = pose.scale * (1f + .52f * transform * wave),
            rotation = pose.rotation + 22f * transform * wave
        )
    }
    return TextEffectFrame(label, pose)
}
