package com.framevideoeditor

import android.net.Uri
import kotlin.math.abs
import org.json.JSONObject

/** Check every registered property independently, through the same JSON used by autosave. */
internal fun checkKeyframeChannels(source: Uri): String {
    val failures = mutableListOf<String>()
    for (channel in EditChannel.entries) {
        try {
            val low = channel.range.start
            val high = channel.range.endInclusive
            val keys = emptyMap<EditChannel, List<EditKeyframe>>()
                .withKey(channel, 1000L, high, 0L, low)
                .withKey(channel, 0L, low, 0L, low)
            val points = keys.getValue(channel).map { it.copy(easing = if (channel.stepped) KeyEasing.Hold else KeyEasing.Custom(1f/3f, 0f, 2f/3f, 1f/3f)) }
            val curve = mapOf(channel to points)
            val clip = when {
                channel.layer -> Clip(source, endMs = 1000, layerCurves = mapOf(0 to curve))
                channel.text || channel.textEffect -> Clip(source, endMs = 1000, textLayers = listOf(
                    TimedTextLayer("a", "PulseSplice 123456789", 0, 1000, curves = curve)))
                channel.shape -> Clip(source, endMs = 1000, shapes = listOf(
                    ShapeLayer("b", ShapeKind.Star, 0, 1000, curves = curve)))
                channel == EditChannel.Speed -> Clip(source, endMs = 1000, speedPoints = points.toSpeedPoints(0, 1000))
                else -> Clip(source, endMs = 1000, curves = curve,
                    videoOverlay = if (channel.overlay) VideoOverlayLayer(source, 1000, 1f, 0) else null)
            }
            val snapshot = JSONObject().editorSnapshot().copy(clips = listOf(clip), endMs = 1000)
            val saved = JSONObject(snapshot.toJson().toString()).editorSnapshot().clips.single()
            val restored = when {
                channel.layer -> saved.layerCurves.getValue(0)
                channel.text || channel.textEffect -> saved.textLayers.single().curves
                channel.shape -> saved.shapes.single().curves
                channel == EditChannel.Speed -> saved.speedCurves()
                else -> saved.curves
            }
            check(restored == curve) { "lost points or easing" }
            for (ms in listOf(0L, 250L, 500L, 1000L)) {
                val t = ms / 1000f
                val expected = if (channel.stepped && ms < 1000) low else low + (high - low) * t * t
                val actual = when {
                    channel.videoTransform -> saved.transform.at(restored, ms).value(channel)
                    channel.mask -> ClipMask(MaskShape.Oval).at(restored, ms).value(channel)
                    channel.camera -> CameraPose().at(restored, ms).value(channel)
                    channel.shape -> saved.shapes.single().at(ms).value(channel)
                    channel.text -> saved.textLayers.single().poseAt(ms).let {
                        when (channel) {
                            EditChannel.TextX -> it.x
                            EditChannel.TextY -> it.y
                            EditChannel.TextScale -> it.scale
                            EditChannel.TextRotation -> it.rotation
                            else -> it.opacity
                        }
                    }
                    channel.textEffect -> {
                        val text = saved.textLayers.single()
                        check(text.textEffectFrame(ms).pose.scale.isFinite())
                        restored.value(channel, ms, text.textEffectValue(channel))
                    }
                    channel.layer -> StickerTransform().at(restored, ms).let {
                        when (channel) {
                            EditChannel.LayerX -> it.x
                            EditChannel.LayerY -> it.y
                            EditChannel.LayerScale -> it.scale
                            EditChannel.LayerRotation -> it.rotation
                            else -> it.opacity
                        }
                    }
                    channel.overlay -> checkNotNull(saved.videoOverlay).at(restored, ms).let {
                        when (channel) {
                            EditChannel.OverlayX -> it.x
                            EditChannel.OverlayY -> it.y
                            EditChannel.OverlayScale -> it.scale
                            EditChannel.OverlayRotation -> it.rotation
                            else -> it.opacity
                        }
                    }
                    channel in EditChannel.NullX..EditChannel.NullRotation -> LayerRig.Identity.at(restored, ms).let {
                        when (channel) {
                            EditChannel.NullX -> it.x
                            EditChannel.NullY -> it.y
                            EditChannel.NullDepth -> it.depth
                            EditChannel.NullTiltX -> it.tiltX
                            EditChannel.NullTiltY -> it.tiltY
                            else -> it.rotation
                        }
                    }
                    channel.chroma -> ChromaKey(enabled = true).at(restored, ms).let {
                        if (channel == EditChannel.KeyTolerance) it.tolerance else it.softness
                    }
                    channel.cutout -> BackgroundRemoval(enabled = true).at(restored, ms).let {
                        if (channel == EditChannel.CutoutAmount) it.amount else it.feather
                    }
                    channel == EditChannel.Speed -> saved.speedAt(t)
                    channel == EditChannel.ClipVolume -> restored.value(channel, ms, saved.volume)
                    channel == EditChannel.MusicVolume -> musicGainSchedule(listOf(
                        AudioSection(1001, 1f, restored.getValue(channel))), 1f)(ms)
                    channel.picture || channel == EditChannel.Filter -> VideoLook().at(restored, ms).value(channel)
                    else -> error("missing evaluator")
                }
                check(abs(actual - expected) < .0001f) { "$ms ms expected $expected got $actual" }
            }
            for (easing in KeyEasing.entries) {
                val changed = listOf(points.first().copy(easing = easing), points.last().copy(timeMs = 800))
                val middle = changed.valueAt(400, channel.stepped)
                check(middle in low..high && changed.valueAt(800, channel.stepped) == high)
            }
        } catch (e: Exception) {
            failures.add("$channel $e")
        }
    }
    check(failures.isEmpty()) { failures.joinToString("\n") }
    return "KEYFRAME_CHANNELS_PASS count=${EditChannel.entries.size} effects=${EditChannel.entries.count { it.effect != null }}"
}
