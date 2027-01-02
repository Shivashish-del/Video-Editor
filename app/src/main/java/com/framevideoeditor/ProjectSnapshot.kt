package com.framevideoeditor

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

internal fun EditorSnapshot.toJson() = JSONObject().apply {
    put("clips", JSONArray().apply {
        clips.forEach { clip ->
            put(JSONObject().apply {
                put("clipId", clip.id)
                put("uri", clip.uri.toString())
                put("startMs", clip.startMs)
                put("endMs", clip.endMs)
                put("speed", clip.speed.toDouble())
                put("transform", JSONObject()
                    .put("x", clip.transform.x.toDouble()).put("y", clip.transform.y.toDouble())
                    .put("z", clip.transform.z.toDouble()).put("mirror", clip.transform.mirrored)
                    .put("positionX", clip.transform.positionX.toDouble())
                    .put("positionY", clip.transform.positionY.toDouble())
                    .put("positionZ", clip.transform.positionZ.toDouble())
                    .put("scale", clip.transform.scale.toDouble()))
                clip.look?.let { look ->
                    put("look", JSONObject().apply {
                        put("filter", look.filter.label)
                        put("tones", JSONObject().apply {
                            look.tones.forEach { (channel, points) ->
                                put(channel.name, JSONArray().apply {
                                    points.forEach { put(it.x * 256 + it.y) }
                                })
                            }
                        })
                        EditChannel.entries.filter { it.picture }
                            .forEach { put(it.name, look.value(it).toDouble()) }
                    })
                }
                put("curves", clip.curves.toCurveJson())
                put("layerCurves", JSONArray().apply {
                    clip.layerCurves.forEach { (index, curves) ->
                        put(JSONObject().put("layer", index).put("curves", curves.toCurveJson()))
                    }
                })
                put("volume", clip.volume.toDouble())
                put("audioDetached", clip.audioDetached)
                put("followsNull", clip.followsNull)
                put("textLayers", JSONArray().apply {
                    clip.textLayers.forEach { layer ->
                        put(JSONObject().put("id", layer.id).put("text", layer.text)
                            .put("startMs", layer.startMs).put("endMs", layer.endMs)
                            .put("x", layer.x.toDouble()).put("y", layer.y.toDouble())
                            .put("followsNull", layer.followsNull).put("curves", layer.curves.toCurveJson())
                            .put("textEffects", JSONObject().apply {
                                layer.textEffectsStrength.forEach { (effect, amount) -> put(effect.name, amount.toDouble()) }
                            }))
                    }
                })
                if (clip.shapes.isNotEmpty()) put("shapes", JSONArray().apply {
                    clip.shapes.forEach { layer ->
                        put(JSONObject().put("id", layer.id).put("kind", layer.kind.name)
                            .put("startMs", layer.startMs).put("endMs", layer.endMs)
                            .put("color", layer.color).put("filled", layer.filled).put("curves", layer.curves.toCurveJson())
                            .put("blend", layer.blend.name).apply {
                                EditChannel.entries.filter { it.shape }.forEach { put(it.name, layer.pose.value(it).toDouble()) }
                                layer.fill?.let { put("fill", it.toFillJson()) }
                            })
                    }
                })
                clip.camera?.let { camera ->
                    put("camera", JSONObject().apply {
                        EditChannel.entries.filter { it.camera }.forEach { put(it.name, camera.value(it).toDouble()) }
                    })
                }
                if (clip.drawings.isNotEmpty()) put("drawings", JSONArray().apply {
                    clip.drawings.forEach { drawing ->
                        put(JSONObject().put("color", drawing.color).put("width", drawing.width.toDouble())
                            .put("closed", drawing.closed).put("filled", drawing.filled)
                            .put("points", JSONArray().apply {
                                drawing.points.forEach { point ->
                                    put(JSONObject().put("x", point.x.toDouble()).put("y", point.y.toDouble()))
                                }
                            }))
                    }
                })
                clip.videoOverlay?.let { put("videoOverlay", it.layerJson()) }
                put("overlaySegments", JSONArray().apply {
                    clip.otherOverlays.forEach { put(it.layer.layerJson().put("keys", it.keys.toCurveJson())) }
                })
                clip.musicGain?.let { put("musicGain", it.toDouble()) }
                if (clip.chroma != ChromaKey()) {
                    put("chroma", JSONObject().put("enabled", clip.chroma.enabled).put("color", clip.chroma.color.name)
                        .put("tolerance", clip.chroma.tolerance.toDouble()).put("softness", clip.chroma.softness.toDouble()).apply {
                            clip.chroma.backdrop?.let { put("backdrop", it.toString()) }
                        })
                }
                if (clip.backgroundRemoval != BackgroundRemoval()) {
                    val removal = clip.backgroundRemoval
                    put("backgroundRemoval", JSONObject().put("enabled", removal.enabled)
                        .put("amount", removal.amount.toDouble()).put("feather", removal.feather.toDouble()).apply {
                            removal.backdrop?.let { put("backdrop", it.toString()) }
                        })
                }
                if (clip.mask != ClipMask()) {
                    val mask = clip.mask
                    put("mask", JSONObject().put("shape", mask.shape.name).put("inverted", mask.inverted).apply {
                        EditChannel.entries.filter { it.mask }.forEach { put(it.name, mask.value(it).toDouble()) }
                    })
                }
                put("transition", clip.join.type.name)
                put("transitionMs", clip.join.durationMs)
                put("captions", JSONArray().apply {
                    clip.captions.forEach { cue ->
                        put(JSONObject().put("id", cue.id).put("text", cue.text).put("automatic", cue.automatic)
                            .put("startMs", cue.startMs).put("endMs", cue.endMs))
                    }
                })
                put("speedPoints", JSONArray().apply {
                    clip.speedPoints.forEach { put(JSONObject().put("progress", it.progress.toDouble()).put("speed", it.speed.toDouble()).withEasing(it.easing)) }
                })
            })
        }
    })
    put("stickerUris", JSONArray(stickerUris.map(Uri::toString)))
    put("stickerTransforms", JSONArray().apply {
        stickerTransforms.forEach {
            put(JSONObject().put("x", it.x.toDouble()).put("y", it.y.toDouble())
                .put("scale", it.scale.toDouble()).put("rotation", it.rotation.toDouble()).put("opacity", it.opacity.toDouble())
                .put("followsNull", it.followsNull).put("blend", it.blend.name).apply {
                    it.fill?.let { fill -> put("fill", fill.toFillJson()) }
                })
        }
    })
    put("effectKeyframes", JSONArray().apply {
        effectKeyframes.forEach {
            put(JSONObject().put("progress", it.progress.toDouble()).put("x", it.x.toDouble()).put("y", it.y.toDouble())
                .put("scale", it.scale.toDouble()).put("rotation", it.rotation.toDouble())
                .put("opacity", it.opacity.toDouble()).put("easing", it.easing.name))
        }
    })
    musicUri?.let { put("musicUri", it.toString()) }
    put("audioTracks", JSONArray().apply { audioTracks.forEach { put(it.json()) } })
    selectedAudio?.let { put("selectedAudio",it) }
    put("selected", selected)
    put("startMs", startMs)
    put("endMs", endMs)
    put("overlayText", overlayText)
    put("selectedStickerIndex", selectedStickerIndex)
    put("musicVolume", musicVolume.toDouble())
    put("exportResolution", exportResolution)
    put("canvasRatio", canvasRatio.name)
    put("blurAmount", blurAmount.toDouble())
    put("vignetteAmount", vignetteAmount.toDouble())
    put("finishStrengths", JSONObject().apply {
        finishStrengths.forEach { (effect, value) -> put(effect.name, value.toDouble()) }
    })
    put("brightness", brightness.toDouble())
    put("contrast", contrast.toDouble())
    put("saturation", saturation.toDouble())
    put("rotationDegrees", rotationDegrees)
    put("removeOriginalAudio", removeOriginalAudio)
    put("filterPreset", filterPreset)
    put("overlayX", overlayX.toDouble())
    put("overlayY", overlayY.toDouble())
    put("nullCreated", nullCreated)
    put("textFollowsNull", textFollowsNull)
    put("nullX", nullX.toDouble())
    put("nullY", nullY.toDouble())
    put("nullZ", nullZ.toDouble())
    put("nullRotationZ", nullRotationZ.toDouble())
    put("nullRotationX", nullRotationX.toDouble())
    put("nullRotationY", nullRotationY.toDouble())
    put("stickerX", stickerX.toDouble())
    put("stickerY", stickerY.toDouble())
    put("stickerScale", stickerScale.toDouble())
    put("stickerRotation", stickerRotation.toDouble())
}

private fun JSONObject.readClips(): List<Clip> {
    val seen = HashSet<String>()
    return objects("clips") {
        val savedId = optString("clipId")
        val stableId = savedId.takeIf { it.isNotBlank() && seen.add(it) }
            ?: java.util.UUID.randomUUID().toString().also { seen.add(it) }
        Clip(
            id = stableId,
            uri = Uri.parse(getString("uri")),
            startMs = optLong("startMs"),
            endMs = optLong("endMs"),
            speed = optDouble("speed", 1.0).toFloat(),
            transform = optJSONObject("transform")?.let { transform ->
                fun axisValue(key: String, limit: Float): Float =
                    transform.optDouble(key, 0.0).toFloat().takeIf { it.isFinite() }?.coerceIn(-limit, limit) ?: 0f
                VideoTransform(
                    x = axisValue("x", 80f), y = axisValue("y", 80f), z = axisValue("z", 180f),
                    mirrored = transform.optBoolean("mirror"),
                    positionX = axisValue("positionX", 1f), positionY = axisValue("positionY", 1f),
                    positionZ = axisValue("positionZ", 1f),
                    scale = transform.optDouble("scale", 1.0).toFloat().coerceIn(EditChannel.Scale.range)
                )
            } ?: VideoTransform(),
            look = optJSONObject("look")?.let { look ->
                EditChannel.entries.filter { it.picture }.fold(VideoLook(filter = VideoFilter.fromLabel(look.optString("filter")), tones = look.readTones())) { value, channel ->
                    val saved = look.optDouble(channel.name, channel.neutral.toDouble()).toFloat()
                    value.withValue(channel, saved.takeIf { it.isFinite() }?.coerceIn(channel.range) ?: channel.neutral)
                }
            },
            curves = optJSONObject("curves")?.readCurves().orEmpty(),
            layerCurves = objects("layerCurves") { getInt("layer") to getJSONObject("curves").readCurves() }.toMap(),
            audioDetached = optBoolean("audioDetached"),
            volume = optDouble("volume", 1.0).toFloat().coerceIn(0f, 1f),
            followsNull = optBoolean("followsNull"),
            textLayers = objects("textLayers") {
                TimedTextLayer(getString("id"), getString("text"), getLong("startMs"), getLong("endMs"),
                    optDouble("x", 0.0).toFloat(), optDouble("y", 0.0).toFloat(),
                    optJSONObject("curves")?.readCurves().orEmpty(), optBoolean("followsNull"),
                    optJSONObject("textEffects")?.let { settings ->
                        textEffects.mapNotNull { effect ->
                            val amount = settings.optDouble(effect.name, 0.0).toFloat()
                            amount.takeIf { it.isFinite() && it > 0f }?.let { effect to it.coerceAtMost(1f) }
                        }.toMap()
                    }.orEmpty())
            }.filter { it.text.isNotBlank() && it.endMs > it.startMs },
            shapes = objects("shapes") {
                val kind = ShapeKind.entries.firstOrNull { it.name == optString("kind") } ?: ShapeKind.Circle
                val pose = EditChannel.entries.filter { it.shape }.fold(ShapePose()) { shape, channel ->
                    val value = optDouble(channel.name, channel.neutral.toDouble()).toFloat()
                    shape.changed(channel, value.takeIf { it.isFinite() }?.coerceIn(channel.range) ?: channel.neutral)
                }
                ShapeLayer(getString("id"), kind, getLong("startMs"), getLong("endMs"),
                    optInt("color", -1), optBoolean("filled", !kind.open), pose,
                    optJSONObject("curves")?.readCurves().orEmpty().filterKeys { it.shape },
                    optJSONObject("fill")?.readLayerFill(FillMode.Solid), LayerBlend.fromSaved(optString("blend")))
            }.filter { it.endMs > it.startMs },
            camera = optJSONObject("camera")?.let { data ->
                EditChannel.entries.filter { it.camera }.fold(CameraPose()) { camera, channel ->
                    val value = data.optDouble(channel.name, channel.neutral.toDouble()).toFloat()
                    camera.changed(channel, value.takeIf { it.isFinite() }?.coerceIn(channel.range) ?: channel.neutral)
                }
            },
            drawings = objects("drawings") {
                val points = objects("points") {
                    DrawPoint(optDouble("x", 0.0).toFloat(), optDouble("y", 0.0).toFloat())
                }.filter { it.x in 0f..1f && it.y in 0f..1f }.take(1_500)
                val width = optDouble("width", .014).toFloat()
                DrawPath(points, optInt("color", -1), width.takeIf { it in .003f.. .06f } ?: .014f,
                    optBoolean("closed"), optBoolean("filled"))
            }.filter { it.points.isNotEmpty() }.take(128),
            videoOverlay = optJSONObject("videoOverlay")?.readOverlay(),
            otherOverlays = objects("overlaySegments") {
                readOverlay()?.let { OverlaySegment(it, optJSONObject("keys")?.readCurves().orEmpty().filterKeys { ch -> ch.overlay }) }
            }.filterNotNull(),
            musicGain = if (has("musicGain")) optDouble("musicGain", .8).toFloat().coerceIn(0f, 1f) else null,
            chroma = optJSONObject("chroma")?.let { data ->
                ChromaKey(
                    enabled = data.optBoolean("enabled"),
                    color = KeyColor.entries.firstOrNull { it.name == data.optString("color") } ?: KeyColor.Green,
                    tolerance = data.optDouble("tolerance", .35).toFloat().coerceIn(0f, 1f),
                    softness = data.optDouble("softness", .2).toFloat().coerceIn(0f, 1f),
                    backdrop = data.optString("backdrop").takeIf { it.isNotBlank() }?.let(Uri::parse)
                )
            } ?: ChromaKey(),
            backgroundRemoval = optJSONObject("backgroundRemoval")?.let { data ->
                BackgroundRemoval(
                    enabled = data.optBoolean("enabled"),
                    amount = data.optDouble("amount", 1.0).toFloat().coerceIn(0f, 1f),
                    feather = data.optDouble("feather", .35).toFloat().coerceIn(0f, 1f),
                    backdrop = data.optString("backdrop").takeIf { it.isNotBlank() }?.let(Uri::parse)
                )
            } ?: BackgroundRemoval(),
            mask = optJSONObject("mask")?.let { data ->
                val shape = MaskShape.entries.firstOrNull { it.name == data.optString("shape") } ?: MaskShape.None
                EditChannel.entries.filter { it.mask }.fold(ClipMask(shape = shape, inverted = data.optBoolean("inverted"))) { mask, channel ->
                    val saved = data.optDouble(channel.name, channel.neutral.toDouble()).toFloat()
                    mask.withValue(channel, saved.takeIf { it.isFinite() }?.coerceIn(channel.range) ?: channel.neutral)
                }
            } ?: ClipMask(),
            speedPoints = objects("speedPoints") { SpeedPoint(
                getDouble("progress").toFloat(), getDouble("speed").toFloat(),
                readEasing()
            ) },
            captions = objects("captions") { CaptionCue(getString("id"), getString("text"), getLong("startMs"), getLong("endMs"), optBoolean("automatic")) },
            join = TransitionJoin(
                ClipTransition.entries.firstOrNull { it.name == optString("transition") } ?: ClipTransition.Cut,
                optLong("transitionMs", 600).coerceIn(200, 2_000)
            )
        )
    }
}

internal fun JSONObject.editorSnapshot() = EditorSnapshot(
    clips = readClips(),
    stickerUris = optJSONArray("stickerUris")?.let { array -> List(array.length()) { Uri.parse(array.getString(it)) } }.orEmpty(),
    stickerTransforms = objects("stickerTransforms") {
        StickerTransform(getDouble("x").toFloat(), getDouble("y").toFloat(), getDouble("scale").toFloat(),
            getDouble("rotation").toFloat(), optDouble("opacity", 1.0).toFloat(),
            optBoolean("followsNull", this@editorSnapshot.optBoolean("nullCreated")),
            optJSONObject("fill")?.readLayerFill(FillMode.Image), LayerBlend.fromSaved(optString("blend")))
    },
    effectKeyframes = objects("effectKeyframes") {
        EffectKeyframe(getDouble("progress").toFloat(), getDouble("x").toFloat(), getDouble("y").toFloat(),
            getDouble("scale").toFloat(), getDouble("rotation").toFloat(),
            optDouble("opacity", 1.0).toFloat(),
            MotionEasing.entries.firstOrNull { it.name == optString("easing") } ?: MotionEasing.Linear)
    },
    audioTracks = readAudioTracks(),
    selectedAudio = optString("selectedAudio").takeIf { it.isNotEmpty() },
    musicUri = optString("musicUri").takeIf(String::isNotBlank)?.let(Uri::parse),
    selected = optInt("selected", 0),
    startMs = optLong("startMs", 0L),
    endMs = optLong("endMs", 0L),
    overlayText = optString("overlayText", ""),
    selectedStickerIndex = optInt("selectedStickerIndex", 0),
    musicVolume = optDouble("musicVolume", 0.8).toFloat(),
    exportResolution = optInt("exportResolution", 1080),
    canvasRatio = CanvasRatio.entries.firstOrNull { it.name == optString("canvasRatio") } ?: CanvasRatio.Source,
    blurAmount = optDouble("blurAmount", 0.0).toFloat(),
    vignetteAmount = optDouble("vignetteAmount", 0.0).toFloat(),
    finishStrengths = buildMap {
        val saved = optJSONObject("finishStrengths")
        FinishEffect.entries.forEach { effect ->
            val value = saved?.optDouble(effect.name, 0.0)?.toFloat() ?: 0f
            if (value.isFinite() && value > 0f && effect != FinishEffect.Blur && effect != FinishEffect.Vignette) {
                put(effect, value.coerceAtMost(1f))
            }
        }
    },
    brightness = optDouble("brightness", 0.0).toFloat(),
    contrast = optDouble("contrast", 1.0).toFloat(),
    saturation = optDouble("saturation", 1.0).toFloat(),
    rotationDegrees = optInt("rotationDegrees", 0),
    removeOriginalAudio = optBoolean("removeOriginalAudio", false),
    filterPreset = optString("filterPreset", "None"),
    overlayX = optDouble("overlayX", 0.0).toFloat(),
    overlayY = optDouble("overlayY", 0.0).toFloat(),
    nullCreated = optBoolean("nullCreated", false),
    textFollowsNull = optBoolean("textFollowsNull", optBoolean("nullCreated")),
    nullX = optDouble("nullX", 0.0).toFloat(),
    nullY = optDouble("nullY", 0.0).toFloat(),
    nullZ = optDouble("nullZ", 0.0).toFloat(),
    nullRotationZ = optDouble("nullRotationZ", 0.0).toFloat(),
    nullRotationX = optDouble("nullRotationX", 0.0).toFloat(),
    nullRotationY = optDouble("nullRotationY", 0.0).toFloat(),
    stickerX = optDouble("stickerX", 0.0).toFloat(),
    stickerY = optDouble("stickerY", 0.0).toFloat(),
    stickerScale = optDouble("stickerScale", 1.0).toFloat(),
    stickerRotation = optDouble("stickerRotation", 0.0).toFloat(),
)

private fun EditCurves.toCurveJson() = JSONObject().apply {
    this@toCurveJson.forEach { (channel, points) ->
        put(channel.name, JSONArray().apply {
            points.forEach { point ->
                put(JSONObject().put("time", point.timeMs).put("value", point.value.toDouble()).apply {
                    if (point.easing != KeyEasing.Linear) withEasing(point.easing)
                })
            }
        })
    }
}

private fun JSONObject.readCurves(): EditCurves = buildMap {
    EditChannel.entries.forEach { channel ->
        val points = objects(channel.name) {
            val value = getDouble("value").toFloat().takeIf { it.isFinite() } ?: channel.neutral
            val easing = readEasing()
            val time = getLong("time")
            val earliest = if (channel.overlay || channel.text || channel.textEffect) -86_400_000L else 0L
            EditKeyframe(time.coerceAtLeast(earliest), value.coerceIn(channel.range), easing)
        }.sortedBy { it.timeMs }.distinctBy { it.timeMs }
        if (points.isNotEmpty()) put(channel, points)
    }
}

private fun <T> JSONObject.objects(key: String, decode: JSONObject.() -> T): List<T> {
    val array = optJSONArray(key) ?: return emptyList()
    return List(array.length()) { array.getJSONObject(it).decode() }
}


private fun LayerFill.toFillJson(): JSONObject = JSONObject()
    .put("mode", mode.name).put("color", color).put("end", gradientEnd)
    .put("angle", angle.toDouble()).put("fit", imageFit.name).apply {
        imageUri?.let { put("uri", it.toString()) }
    }

private fun JSONObject.readLayerFill(defaultMode: FillMode): LayerFill {
    val angle = optDouble("angle", 0.0).toFloat()
    return LayerFill(
        mode = FillMode.entries.firstOrNull { it.name == optString("mode") } ?: defaultMode,
        color = optInt("color", -1),
        gradientEnd = optInt("end", 0xFF35D8E6.toInt()),
        angle = angle.takeIf { it.isFinite() }?.coerceIn(0f, 360f) ?: 0f,
        imageUri = optString("uri").takeIf(String::isNotBlank)?.let(Uri::parse),
        imageFit = ImageFillFit.entries.firstOrNull { it.name == optString("fit") } ?: ImageFillFit.Fill
    )
}

internal fun JSONObject.withEasing(easing: KeyEasing) = apply {
    put("easing", easing.name)
    if (easing is KeyEasing.Custom) {
        put("bezier", JSONArray().put(easing.x1.toDouble()).put(easing.y1.toDouble())
            .put(easing.x2.toDouble()).put(easing.y2.toDouble()))
    }
}

internal fun JSONObject.readEasing(): KeyEasing {
    val name = optString("easing")
    if (name != "Custom") return KeyEasing.entries.firstOrNull { it.name == name } ?: KeyEasing.Linear
    val controls = optJSONArray("bezier") ?: return KeyEasing.Linear
    val values = FloatArray(4) { controls.optDouble(it).toFloat() }
    if (values.any { it !in 0f..1f }) return KeyEasing.Linear
    return KeyEasing.Custom(values[0], values[1], values[2], values[3])
}

private fun JSONObject.readTones(): ToneCurves = buildMap {
    val channels = optJSONObject("tones") ?: return@buildMap
    for (channel in ToneChannel.entries) {
        val encoded = channels.optJSONArray(channel.name) ?: continue
        if (encoded.length() !in 2..16) continue
        val points = List(encoded.length()) {
            val n = encoded.optInt(it, -1)
            TonePoint(n shr 8, n and 255)
        }
        if (points.first().x == 0 && points.last().x == 255 &&
            points.zipWithNext().all { (a,b) -> a.x < b.x }) put(channel, points)
    }
}

private fun VideoOverlayLayer.layerJson() = JSONObject().put("uri", uri.toString()).put("durationMs", durationMs)
    .put("aspect", aspect.toDouble()).put("startMs", startMs).put("sourceStartMs", sourceStartMs)
    .put("x", x.toDouble()).put("y", y.toDouble()).apply { endMs?.let { put("endMs", it) } }

private fun JSONObject.readOverlay() = VideoOverlayLayer(Uri.parse(getString("uri")), getLong("durationMs"),
    getDouble("aspect").toFloat(), getLong("startMs"), optLong("sourceStartMs"),
    optDouble("x", .5).toFloat(), optDouble("y", .5).toFloat(), if (has("endMs")) getLong("endMs") else null)
    .takeIf { it.durationMs > 0 && it.aspect.isFinite() && it.aspect > 0 }
