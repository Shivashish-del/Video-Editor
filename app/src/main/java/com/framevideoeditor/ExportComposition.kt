package com.framevideoeditor

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.SpeedChangingAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

@UnstableApi
internal suspend fun prepareExport(
    context: Context, projectClips: List<Clip>, settings: EditorSnapshot, baseRig: LayerRig, projectLook: VideoLook,
    sourceAspect: Float, fps: Int?
): Composition {
    val removeOriginalAudio = settings.removeOriginalAudio
    val canvasRatio = settings.canvasRatio
    val size = ExportSize.forCanvas(settings.exportResolution, canvasRatio.aspect ?: sourceAspect)
    val rotationDegrees = settings.rotationDegrees
    val stickerTransforms = settings.stickerTransforms
    val stickerUris = settings.stickerUris
    val nullCreated = settings.nullCreated
    val musicVolume = settings.musicVolume
    val overlayText = settings.overlayText
    val overlayX = settings.overlayX
    val overlayY = settings.overlayY
    val textFollowsNull = settings.textFollowsNull
    val effectKeyframes = settings.effectKeyframes
    val hasOverlays = projectClips.any { it.videoOverlayWindow() != null }
    val mixedCanvasAspect = if (hasOverlays) canvasRatio.aspect ?: sourceAspect else null
    var projectTimeUs = 0L
    val exportOverlays = buildList {
        projectClips.forEach { clip ->
            val layer = clip.videoOverlay
            val window = clip.videoOverlayWindow()
            if (layer != null && window != null) {
                val clock = clip.timeMap()
                add(ExportOverlay(layer, projectTimeUs + window.offsetUs, window) { offsetUs ->
                    layer.at(clip.curves, clip.startMs + clock.sourceAt(offsetUs) / 1_000L)
                })
            }
            projectTimeUs += clip.playbackOffsetUs(clip.length())
        }
    }
    val finalClips = projectClips.map { clip ->
        val mediaBuilder = MediaItem.Builder().setUri(clip.uri)
        if (clip.endMs > clip.startMs) {
            mediaBuilder.setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clip.startMs)
                    .setEndPositionMs(clip.endMs)
                    .build()
            )
        }
        mediaBuilder.build()
    }
    val musicSections = mutableListOf<AudioSection>()
    val fillBitmaps = mutableMapOf<Uri, Bitmap?>()
    fun fillBitmap(uri: Uri): Bitmap? = fillBitmaps.getOrPut(uri) { readFillBitmap(context, uri) }
    val blendRasters = mutableMapOf<BlendArtwork, Bitmap?>()
    fun blendRaster(art: BlendArtwork): Bitmap? = blendRasters.getOrPut(art) {
        art.raster(art.fill.imageUri?.takeIf { art.fill.mode == FillMode.Image }?.let(::fillBitmap))
    }
    val videoItems = finalClips.mapIndexed { index, media ->
        currentCoroutineContext().ensureActive()
        val clip = projectClips[index]
        val clock = clip.timeMap()
        val speedProvider = clock.speedProvider()
        val builder = EditedMediaItem.Builder(media).setRemoveAudio(removeOriginalAudio)
        val effects = mutableListOf<androidx.media3.common.Effect>()
        val changesSpeed = clip.speed != 1f || clip.speedPoints.any { it.speed != 1f }
        if (changesSpeed) effects.add(SpeedChangeEffect(speedProvider))
        val exportCurves = clip.curves
        fun sourceMs(timeUs: Long) = clip.startMs + clock.sourceAt(timeUs) / 1_000L
        fun rigAtSource(timeMs: Long, linked: Boolean) =
            if (nullCreated && linked) baseRig.at(exportCurves, timeMs) else LayerRig.Identity
        fun rigAt(timeUs: Long, linked: Boolean) = rigAtSource(sourceMs(timeUs), linked)
        val outputLength = clock.durationUs / 1_000L
        val musicBase = clip.musicGain ?: musicVolume
        if (outputLength > 0) musicSections.add(AudioSection(outputLength, musicBase,
            exportCurves[EditChannel.MusicVolume].orEmpty()) { sourceMs(it * 1_000L) })
        // Scale before expensive shader passes and keep every clip on one project canvas.
        effects.add(Presentation.createForHeight(settings.exportResolution))
        if (rotationDegrees != 0) {
            effects.add(ScaleAndRotateTransformation.Builder().setRotationDegrees(rotationDegrees.toFloat()).build())
        }
        if (clip.transform != VideoTransform() || exportCurves.keys.any { it.videoTransform } || (nullCreated && clip.followsNull)) {
            effects.add(VideoTransformEffect(clip.transform).apply {
                transformAt = { timeUs -> clip.transform.at(exportCurves, sourceMs(timeUs)) }
                parentAt = { timeUs -> rigAt(timeUs, clip.followsNull).videoTransform() }
            })
        }
        clip.camera?.let { camera ->
            effects.add(CameraObjectEffect().apply { poseAt = { timeUs -> camera.at(exportCurves, sourceMs(timeUs)) } })
        }
        val baseLook = clip.look ?: projectLook
        if (baseLook != VideoLook() || exportCurves.isNotEmpty() || clip.chroma.enabled || clip.backgroundRemoval.enabled || clip.mask.enabled) {
            effects.add(FinishEffects(baseLook, catalogEnabled = usesEffectCatalog(baseLook, exportCurves),
                motionCatalog = motionCatalogGroups(baseLook, exportCurves),
                outputCatalog = outputCatalogGroups(baseLook, exportCurves)).apply {
                effectDurationSeconds = outputLength / 1_000f
                lookAt = { timeUs -> baseLook.at(exportCurves, sourceMs(timeUs)) }
                keyAt = { timeUs -> clip.chroma.at(exportCurves, sourceMs(timeUs)) }
                removalAt = { timeUs -> clip.backgroundRemoval.at(exportCurves, sourceMs(timeUs)) }
                clipMaskAt = { timeUs -> clip.mask.at(exportCurves, sourceMs(timeUs)) }
            })
        }
        if (usesTemporalEffects(baseLook, exportCurves)) {
            effects.add(TemporalCatalogEffect().apply {
                finishAt = { timeUs -> baseLook.temporalFinish(exportCurves, sourceMs(timeUs)) }
            })
        }
        val windows = projectClips.transitionWindows(index) { offset -> offset * 1_000L }
        if (windows.incoming != null || windows.outgoing != null) effects.addAll(TransitionRenderer(windows, clock::sourceAt).effects)
        effects.add(Presentation.createForWidthAndHeight(size.width, size.height, Presentation.LAYOUT_SCALE_TO_FIT))
        val visualOverlays = mutableListOf<androidx.media3.effect.TextureOverlay>()
        val useBlend = clip.shapes.any { it.blend != LayerBlend.Normal } ||
            stickerTransforms.take(stickerUris.size).any { it.blend != LayerBlend.Normal }
        fun outputTime(timeMs: Long) = clock.outputAt((timeMs - clip.startMs) * 1_000L)
        if (useBlend) {
            val layers = buildList {
                stickerUris.forEachIndexed { index, uri ->
                    val model = stickerTransforms.getOrNull(index) ?: StickerTransform()
                    blendRaster(model.blendArtwork(uri))?.let { bitmap ->
                        add(imageBlendSource(model, bitmap, clip.layerCurves[index].orEmpty(), ::sourceMs) { timeMs ->
                            rigAtSource(timeMs, model.followsNull)
                        })
                    }
                }
                clip.shapes.mapNotNull { it.within(clip.startMs, clip.endMs) }.forEach { shape ->
                    blendRaster(shape.blendArtwork())?.let { bitmap ->
                        add(shapeBlendSource(shape, bitmap, outputTime(shape.startMs), outputTime(shape.endMs), ::sourceMs))
                    }
                }
            }
            if (layers.isNotEmpty()) effects.add(BlendLayerEffect().apply { sources = layers })
        }
        if (!useBlend) stickerUris.forEachIndexed { layerIndex, stickerUri ->
            val transform = stickerTransforms.getOrNull(layerIndex) ?: StickerTransform()
            try {
                val fill = transform.fill
                if (fill?.mode == FillMode.None) return@forEachIndexed
                val bitmap = if (fill == null) {
                    fillBitmap(stickerUri)
                } else null
                if (fill == null && bitmap == null) return@forEachIndexed
                val fillImage = fill?.takeIf { it.mode == FillMode.Image }?.let { fillBitmap(it.imageUri ?: stickerUri) }
                val curve = clip.layerCurves[layerIndex].orEmpty()
                visualOverlays.add(object : BitmapOverlay() {
                    private var styledBitmap: Bitmap? = null
                    private var side = 1
                    private var baseScale = IMAGE_LAYER_FRACTION

                    override fun configure(size: androidx.media3.common.util.Size) {
                        super.configure(size)
                        if (fill != null) {
                            val target = minOf(size.width, size.height) * IMAGE_LAYER_FRACTION
                            side = target.roundToInt().coerceIn(1, 768)
                            baseScale = target / side
                            styledBitmap?.recycle()
                            styledBitmap = null
                        }
                    }

                    override fun getBitmap(presentationTimeUs: Long): Bitmap =
                        bitmap ?: styledBitmap ?: Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                            .also { raster ->
                                checkNotNull(fill)
                                android.graphics.Canvas(raster).paintFillRectangle(fill, fillImage, side.toFloat(), side.toFloat())
                                styledBitmap = raster
                            }

                    override fun getVertexTransformation(presentationTimeUs: Long): FloatArray =
                        rigAt(presentationTimeUs, transform.followsNull).vertexTransform(super.getVertexTransformation(presentationTimeUs))

                    override fun getOverlaySettings(presentationTimeUs: Long): androidx.media3.common.OverlaySettings {
                        val layer = transform.at(curve, sourceMs(presentationTimeUs))
                        val rig = rigAt(presentationTimeUs, transform.followsNull)
                        val scale = if (fill == null) {
                            (baseScale * layer.scale * perspectiveScale(rig.depth)).coerceIn(.08f, .9f)
                        } else baseScale * layer.scale * perspectiveScale(rig.depth)
                        return androidx.media3.effect.StaticOverlaySettings.Builder()
                            .setBackgroundFrameAnchor((layer.x + rig.x).coerceIn(-.9f, .9f), (layer.y + rig.y).coerceIn(-.9f, .9f))
                            .setScale(scale, scale).setRotationDegrees(layer.rotation + rig.rotation)
                            .setAlphaScale(layer.opacity).build()
                    }

                    override fun release() {
                        super.release()
                        styledBitmap?.recycle()
                        styledBitmap = null
                    }
                })
            } catch (_: Exception) { }
        }
        if (overlayText.isNotBlank()) {
            val text = SpannableString(overlayText)
            text.setSpan(ForegroundColorSpan(android.graphics.Color.WHITE), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val textOverlay = object : TextOverlay() {
                override fun getText(presentationTimeUs: Long): SpannableString = text
                override fun getVertexTransformation(presentationTimeUs: Long): FloatArray =
                    rigAt(presentationTimeUs, textFollowsNull).vertexTransform(super.getVertexTransformation(presentationTimeUs))
                override fun getOverlaySettings(presentationTimeUs: Long): androidx.media3.common.OverlaySettings {
                    val progress = ((sourceMs(presentationTimeUs) - clip.startMs).toFloat() / clip.length().coerceAtLeast(1L)).coerceIn(0f, 1f)
                    val legacyKey = if (effectKeyframes.isEmpty()) EffectKeyframe(progress, overlayX, overlayY, 1f, 0f)
                        else interpolateEffect(effectKeyframes, progress)
                    val key = legacyKey.at(exportCurves, sourceMs(presentationTimeUs))
                    val rig = rigAt(presentationTimeUs, textFollowsNull)
                    val scale = (key.scale * perspectiveScale(rig.depth)).coerceIn(0.2f, 2.8f)
                    return androidx.media3.effect.StaticOverlaySettings.Builder()
                        .setBackgroundFrameAnchor((key.x + rig.x).coerceIn(-0.9f, 0.9f), (key.y + rig.y).coerceIn(-0.9f, 0.9f))
                        .setRotationDegrees(key.rotation + rig.rotation)
                        .setScale(scale, scale)
                        .setAlphaScale(key.opacity)
                        .build()
                }
            }
            visualOverlays.add(textOverlay)
        }
        clip.textLayers.mapNotNull { it.within(clip.startMs, clip.endMs) }.forEach { layer ->
            visualOverlays.add(layer.asOverlay(
                outputTime(layer.startMs), outputTime(layer.endMs), ::sourceMs
            ) { timeUs -> rigAt(timeUs, layer.followsNull) })
        }
        if (clip.drawings.isNotEmpty()) visualOverlays.add(DrawingOverlay(clip.drawings) { timeUs ->
            baseLook.at(exportCurves, sourceMs(timeUs)).drawingFinish(EditChannel.DrawingProgress in exportCurves)
        })
        val shapes = clip.shapes.mapNotNull { it.within(clip.startMs, clip.endMs) }.map { shape ->
            ExportShape(shape, outputTime(shape.startMs), outputTime(shape.endMs))
        }
        if (!useBlend && shapes.isNotEmpty()) {
            val images = shapes.mapNotNull { it.layer.fill?.takeIf { fill -> fill.mode == FillMode.Image }?.imageUri }
                .distinct().mapNotNull { uri -> fillBitmap(uri)?.let { uri to it } }.toMap()
            visualOverlays.add(ShapesOverlay(shapes, images, ::sourceMs))
        }
        clip.captionOverlay(speedProvider)?.let(visualOverlays::add)
        if (visualOverlays.isNotEmpty()) effects.add(OverlayEffect(visualOverlays))
        val audio = if (removeOriginalAudio) emptyList() else buildList<androidx.media3.common.audio.AudioProcessor> {
            if (changesSpeed) add(SpeedChangingAudioProcessor(speedProvider))
            add(AudioAutomation(clock.durationUs) { timeMs ->
                exportCurves.value(EditChannel.ClipVolume, sourceMs(timeMs * 1_000L), clip.volume)
            })
        }
        builder.setEffects(Effects(audio, effects)).build()
    }
    val videoSequence = EditedMediaItemSequence.withAudioAndVideoFrom(videoItems)
    val sequences = mutableListOf<EditedMediaItemSequence>()
    if (mixedCanvasAspect != null) {
        // Media3 composites its primary (first video) sequence above the other inputs.
        sequences.add(overlaySequence(exportOverlays, projectTimeUs, mixedCanvasAspect, size.height))
    }
    sequences.add(videoSequence)
    settings.musicUri?.let { uri ->
        val gainAt = musicGainSchedule(musicSections, musicVolume)
        val audioItem = EditedMediaItem.Builder(MediaItem.fromUri(uri))
            .setEffects(Effects(listOf(AudioAutomation(gainAtMs = gainAt)), emptyList()))
            .build()
        sequences.add(EditedMediaItemSequence.withAudioFrom(listOf(audioItem)).buildUpon().setIsLooping(true).build())
    }
    return Composition.Builder(sequences).apply {
        setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
        if (mixedCanvasAspect != null) setVideoCompositorSettings(overlayCompositor(exportOverlays))
        fps?.let { setEffects(Effects(emptyList(), listOf(androidx.media3.effect.FrameDropEffect.createDefaultFrameDropEffect(it.toFloat())))) }
    }.build()
}
