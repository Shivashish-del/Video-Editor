package com.framevideoeditor

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.Color as AndroidColor
import android.graphics.PorterDuff
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.Spanned
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import kotlin.math.absoluteValue
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import com.framevideoeditor.domain.NullGroupTargets
import com.framevideoeditor.domain.perspectiveDepthScale
import com.framevideoeditor.domain.CaptionCue
import com.framevideoeditor.domain.CanvasPreset
import com.framevideoeditor.domain.activeCaptionAt
import com.framevideoeditor.domain.canvasOutputSize
import com.framevideoeditor.domain.EffectPackageEntry
import com.framevideoeditor.domain.EffectPackageStore
import com.framevideoeditor.domain.EffectPackageSettings
import com.framevideoeditor.domain.PackageShaderEffect
import androidx.compose.runtime.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.transformer.*
import androidx.media3.effect.OverlayEffect
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.RgbFilter
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileInputStream
import kotlinx.coroutines.delay

private const val EFFECT_CATALOG_URL = "https://raw.githubusercontent.com/Shivashish-del/Video-Editor/stage2-recovery/effects/catalog.json"

private data class StickerTransform(val x: Float = 0f, val y: Float = 0f, val scale: Float = 1f, val rotation: Float = 0f, val opacity: Float = 1f)

private fun maskStickerBitmap(source: Bitmap, shape: com.framevideoeditor.domain.MaskShape): Bitmap {
    if (shape == com.framevideoeditor.domain.MaskShape.NONE) return source
    val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(output)
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)
    val path = AndroidPath()
    when (shape) {
        com.framevideoeditor.domain.MaskShape.CIRCLE -> {
            val radius = minOf(source.width, source.height) / 2f
            path.addCircle(source.width / 2f, source.height / 2f, radius, AndroidPath.Direction.CW)
        }
        com.framevideoeditor.domain.MaskShape.RECTANGLE -> path.addRoundRect(RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()), minOf(source.width, source.height) * 0.08f, minOf(source.width, source.height) * 0.08f, AndroidPath.Direction.CW)
        else -> return source
    }
    canvas.save()
    canvas.clipPath(path)
    canvas.drawBitmap(source, 0f, 0f, paint)
    canvas.restore()
    return output
}

/** Creates an alpha cutout from ML Kit's person confidence mask. */
private fun removePersonBackground(source: Bitmap): Bitmap {
    val options = SelfieSegmenterOptions.Builder()
        .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
        .build()
    val segmenter = Segmentation.getClient(options)
    try {
        val result = Tasks.await(segmenter.process(InputImage.fromBitmap(source, 0)))
        val mask = result.buffer
        val maskWidth = result.width
        val maskHeight = result.height
        val pixels = IntArray(source.width * source.height)
        for (y in 0 until source.height) {
            val my = (y.toFloat() * maskHeight / source.height).toInt().coerceIn(0, maskHeight - 1)
            for (x in 0 until source.width) {
                val mx = (x.toFloat() * maskWidth / source.width).toInt().coerceIn(0, maskWidth - 1)
                val confidence = mask.getFloat((my * maskWidth + mx) * 4).coerceIn(0f, 1f)
                val original = source.getPixel(x, y)
                pixels[y * source.width + x] = AndroidColor.argb((confidence * 255f).toInt(), AndroidColor.red(original), AndroidColor.green(original), AndroidColor.blue(original))
            }
        }
        return Bitmap.createBitmap(pixels, source.width, source.height, Bitmap.Config.ARGB_8888)
    } finally {
        segmenter.close()
    }
}

private fun canvasMatte(width: Int, height: Int, sourceWidth: Int, sourceHeight: Int, mask: com.framevideoeditor.domain.MaskShape, background: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(width.coerceAtLeast(2), height.coerceAtLeast(2), Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    canvas.drawColor(background)
    val hole = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    when (mask) {
        com.framevideoeditor.domain.MaskShape.CIRCLE -> canvas.drawCircle(width / 2f, height / 2f, minOf(width, height) * 0.48f, hole)
        com.framevideoeditor.domain.MaskShape.RECTANGLE -> canvas.drawRoundRect(RectF(width * 0.04f, height * 0.04f, width * 0.96f, height * 0.96f), minOf(width, height) * 0.04f, minOf(width, height) * 0.04f, hole)
        else -> {
            val sourceAspect = sourceWidth.toFloat() / sourceHeight.coerceAtLeast(1)
            val canvasAspect = width.toFloat() / height.coerceAtLeast(1)
            val fitWidth: Float
            val fitHeight: Float
            if (sourceAspect > canvasAspect) { fitWidth = width.toFloat(); fitHeight = width / sourceAspect }
            else { fitHeight = height.toFloat(); fitWidth = height * sourceAspect }
            canvas.drawRect((width - fitWidth) / 2f, (height - fitHeight) / 2f, (width + fitWidth) / 2f, (height + fitHeight) / 2f, hole)
        }
    }
    return bitmap
}

private data class LumaScopeData(val bins: List<Float> = List(48) { 0f }, val shadows: Float = 0f, val highlights: Float = 0f)

@Composable
private fun LumaScope(uri: Uri?, frameTimeMs: Long) {
    val context = LocalContext.current
    val scopeData by produceState(LumaScopeData(), uri, frameTimeMs / 500L) {
        value = if (uri == null) LumaScopeData() else withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val frame = retriever.getFrameAtTime((frameTimeMs * 1000L).coerceAtLeast(0L), MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: return@withContext LumaScopeData()
                val small = Bitmap.createScaledBitmap(frame, 128, 72, true)
                if (small !== frame) frame.recycle()
                val pixels = IntArray(small.width * small.height)
                small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
                small.recycle()
                val counts = IntArray(48)
                var dark = 0
                var bright = 0
                pixels.forEach { color ->
                    val y = (0.2126f * AndroidColor.red(color) + 0.7152f * AndroidColor.green(color) + 0.0722f * AndroidColor.blue(color)).toInt().coerceIn(0, 255)
                    counts[(y * counts.size / 256).coerceIn(0, counts.lastIndex)]++
                    if (y <= 8) dark++
                    if (y >= 247) bright++
                }
                val maxCount = counts.maxOrNull()?.coerceAtLeast(1) ?: 1
                LumaScopeData(counts.map { it.toFloat() / maxCount }, dark.toFloat() / pixels.size, bright.toFloat() / pixels.size)
            } catch (_: Exception) { LumaScopeData() } finally { runCatching { retriever.release() } }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text("Luminance scope · current frame", color = Color.White, fontWeight = FontWeight.SemiBold)
        Canvas(Modifier.fillMaxWidth().height(92.dp).background(Color(0xFF12151B), RoundedCornerShape(8.dp)).padding(8.dp)) {
            val chartHeight = size.height
            val chartWidth = size.width
            for (i in 0..4) {
                val y = chartHeight * i / 4f
                drawLine(Color(0xFF30343D), Offset(0f, y), Offset(chartWidth, y), 1f)
            }
            val barWidth = chartWidth / scopeData.bins.size
            scopeData.bins.forEachIndexed { index, amount ->
                val height = amount * chartHeight
                drawRect(Color(0xFF56D8CB), Offset(index * barWidth + 1f, chartHeight - height), androidx.compose.ui.geometry.Size((barWidth - 2f).coerceAtLeast(1f), height))
            }
            drawLine(Color(0x66FFFFFF), Offset(chartWidth * 0.04f, 0f), Offset(chartWidth * 0.04f, chartHeight), 1f)
            drawLine(Color(0x66FFFFFF), Offset(chartWidth * 0.96f, 0f), Offset(chartWidth * 0.96f, chartHeight), 1f)
        }
        val warning = when {
            scopeData.shadows >= 0.08f && scopeData.highlights >= 0.08f -> "High and low clipping: ${(scopeData.shadows * 100).toInt()}% shadows · ${(scopeData.highlights * 100).toInt()}% highlights"
            scopeData.shadows >= 0.08f -> "Shadows too low: ${(scopeData.shadows * 100).toInt()}% near black"
            scopeData.highlights >= 0.08f -> "Highlights too high: ${(scopeData.highlights * 100).toInt()}% near white"
            else -> "No strong clipping detected · ${(scopeData.shadows * 100).toInt()}% shadows · ${(scopeData.highlights * 100).toInt()}% highlights"
        }
        Text(warning, color = if (scopeData.shadows >= 0.08f || scopeData.highlights >= 0.08f) Color(0xFFFFC56D) else Color(0xFF9DA5B2), style = MaterialTheme.typography.labelSmall)
        Text("Left = dark · right = bright. Scope is sampled from the source preview frame.", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall)
    }
}

private data class SpeedPoint(val progress: Float, val speed: Float)

internal fun interpolateEffect(points: List<EffectKeyframe>, progress: Float): EffectKeyframe {
    if (points.isEmpty()) return EffectKeyframe(progress, 0f, 0f, 1f, 0f)
    val sorted = points.sortedBy { it.progress }
    if (progress <= sorted.first().progress) return sorted.first()
    if (progress >= sorted.last().progress) return sorted.last()
    val right = sorted.indexOfFirst { it.progress >= progress }.coerceAtLeast(1)
    val a = sorted[right - 1]
    val b = sorted[right]
    val t = ((progress - a.progress) / (b.progress - a.progress).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
    return EffectKeyframe(progress, a.x + (b.x-a.x)*t, a.y + (b.y-a.y)*t, a.scale + (b.scale-a.scale)*t, a.rotation + (b.rotation-a.rotation)*t)
}

private fun interpolateStickerTransform(base: StickerTransform, points: List<EffectKeyframe>, progress: Float): StickerTransform {
    if (points.isEmpty()) return base
    val key = interpolateEffect(points, progress)
    return base.copy(x = key.x, y = key.y, scale = key.scale, rotation = key.rotation)
}

private data class Clip(val uri: Uri, val startMs: Long = 0L, val endMs: Long = 0L, val speed: Float = 1f, val speedPoints: List<SpeedPoint> = emptyList()) {
    fun length() = (endMs - startMs).coerceAtLeast(0L)
    fun speedAt(progress: Float): Float {
        if (speedPoints.isEmpty()) return speed
        val p = progress.coerceIn(0f, 1f)
        val points = speedPoints.sortedBy { it.progress }
        if (p <= points.first().progress) return points.first().speed
        if (p >= points.last().progress) return points.last().speed
        val right = points.indexOfFirst { it.progress >= p }.coerceAtLeast(1)
        val a = points[right - 1]
        val b = points[right]
        val t = ((p - a.progress) / (b.progress - a.progress).coerceAtLeast(0.0001f))
        return a.speed + (b.speed - a.speed) * t
    }
}

private data class EditorSnapshot(
    val positionMs: Long,
    val clips: List<Clip>,
    val selected: Int,
    val startMs: Long,
    val endMs: Long,
    val overlayText: String,
    val textEffectPreset: String,
    val textTiming: com.framevideoeditor.domain.TimelineRange?,
    val captions: List<CaptionCue>,
    val canvasAspect: Float,
    val canvasBackground: Int,
    val stickerTimings: List<com.framevideoeditor.domain.TimelineRange>,
    val stickerUris: List<Uri>,
    val stickerTransforms: List<StickerTransform>,
    val stickerMasks: List<com.framevideoeditor.domain.MaskShape>,
    val stickerKeyframes: List<List<EffectKeyframe>>,
    val selectedStickerIndex: Int,
    val musicUri: Uri?,
    val musicVolume: Float,
    val exportResolution: Int,
    val exportBitrate: Int,
    val rotationDegrees: Int,
    val videoScale: Float,
    val videoMask: com.framevideoeditor.domain.MaskShape,
    val removeOriginalAudio: Boolean,
    val filterPreset: String,
    val overlayX: Float,
    val overlayY: Float,
    val nullCreated: Boolean,
    val nullGroups: NullGroupTargets,
    val nullX: Float,
    val nullY: Float,
    val nullZ: Float,
    val nullRotationZ: Float,
    val nullRotationX: Float,
    val nullRotationY: Float,
    val stickerX: Float,
    val stickerY: Float,
    val stickerScale: Float,
    val stickerRotation: Float,
    val effectKeyframes: List<EffectKeyframe>
)

@Composable
private fun TimelineClipCard(
    clip: Clip,
    index: Int,
    selected: Boolean,
    splitFromPrevious: Boolean = false,
    splitToNext: Boolean = false,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val mediaInfo = remember(clip.uri) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, clip.uri)
            val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.asImageBitmap()
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            frame to duration
        } catch (_: Exception) { null to 0L }
        finally { try { retriever.release() } catch (_: Exception) { } }
    }
    val thumbnail = mediaInfo.first
    val sourceDurationMs = mediaInfo.second
    Surface(onClick = onClick, modifier = Modifier.width(136.dp).height(66.dp),
        color = if (selected) Color(0xFF245B54) else Color(0xFF30333D),
        shape = RoundedCornerShape(6.dp),
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Color(0xFF42E5CF) else Color(0xFF454955))) {
        Box(Modifier.fillMaxSize()) {
            if (thumbnail != null) Image(bitmap = thumbnail, contentDescription = "Clip thumbnail", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Box(Modifier.fillMaxSize().background(Color(0xFF252832)), contentAlignment = Alignment.Center) { Icon(Icons.Default.Videocam, null, tint = Color(0xFF777B88), modifier = Modifier.size(24.dp)) }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xE608090D)).padding(horizontal = 6.dp, vertical = 3.dp)) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (splitFromPrevious || splitToNext) "PART ${index + 1}" else "CLIP ${index + 1}", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (splitFromPrevious || splitToNext) Text("SPLIT", color = Color(0xFFFFD166), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                    val end = clip.endMs.takeIf { it > clip.startMs } ?: sourceDurationMs
                    Text("${formatTime(clip.startMs)}–${formatTime(end)} · ${formatTime((end - clip.startMs).coerceAtLeast(0L))}", color = Color(0xFFE4E6EB), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
            if (splitFromPrevious) Box(Modifier.align(Alignment.CenterStart).width(3.dp).fillMaxHeight().background(Color(0xFFFFD166)))
            if (splitToNext) Box(Modifier.align(Alignment.CenterEnd).width(3.dp).fillMaxHeight().background(Color(0xFFFFD166)))
            if (selected) Icon(Icons.Default.CheckCircle, "Selected clip", tint = Color(0xFF42E5CF), modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(16.dp))
        }
    }
}
class MainActivity : ComponentActivity() {
    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { FrameEditorScreen() }
    }
}

@OptIn(ExperimentalMaterial3Api::class, UnstableApi::class)
@Composable
fun FrameEditorScreen() {
    val context = LocalContext.current
    var clips by remember { mutableStateOf(listOf<Clip>()) }
    var selected by remember { mutableIntStateOf(0) }
    var musicUri by remember { mutableStateOf<Uri?>(null) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var startMs by remember { mutableLongStateOf(0L) }
    var endMs by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var exportResolution by remember { mutableIntStateOf(1080) }
    var exportBitrate by remember { mutableIntStateOf(8_000_000) }
    val proxyPaths = remember { mutableStateMapOf<String, String>() }
    var useProxies by remember { mutableStateOf(false) }
    var proxyGenerating by remember { mutableStateOf(false) }
    var proxyProgress by remember { mutableFloatStateOf(0f) }
    var proxyMessage by remember { mutableStateOf("No proxy generated") }
    var lastSplitNotice by remember { mutableStateOf<String?>(null) }
    val effectStore = remember(context) { EffectPackageStore(context, EFFECT_CATALOG_URL) }
    val effectScope = rememberCoroutineScope()
    var effectCatalog by remember { mutableStateOf<List<EffectPackageEntry>>(emptyList()) }
    var installedEffectIds by remember { mutableStateOf(effectStore.installedIds()) }
    var effectDownloadProgress by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    var effectCatalogError by remember { mutableStateOf<String?>(null) }
    var effectCategory by remember { mutableStateOf<String?>(null) }
    var effectBusyId by remember { mutableStateOf<String?>(null) }
    var effectStack by remember { mutableStateOf(listOf<String>()) }
    var effectSettings by remember { mutableStateOf<Map<String, EffectPackageSettings>>(emptyMap()) }
    var effectParameterValues by remember { mutableStateOf<Map<String, Map<String, Float>>>(emptyMap()) }
    LaunchedEffect(effectStore) {
        try { effectCatalog = effectStore.fetchCatalog(); effectCatalogError = null }
        catch (error: Exception) { effectCatalogError = error.message ?: "Could not load effects catalog" }
        installedEffectIds = effectStore.installedIds()
        effectSettings = installedEffectIds.mapNotNull { id -> runCatching { effectStore.readSettings(id) }.getOrNull()?.let { id to it } }.toMap()
        effectParameterValues = effectSettings.mapValues { (_, settings) -> settings.parameters.associate { it.id to it.default } }
    }
    var overlayText by remember { mutableStateOf("") }
    var textEffectPreset by remember { mutableStateOf("None") }
    var textTiming by remember { mutableStateOf<com.framevideoeditor.domain.TimelineRange?>(null) }
    var captions by remember { mutableStateOf(listOf<CaptionCue>()) }
    var captionDraft by remember { mutableStateOf("") }
    var xmlImportNotice by remember { mutableStateOf<String?>(null) }
    var pendingXmlMedia by remember { mutableStateOf<List<ImportedXmlMedia>>(emptyList()) }
    var activeTool by remember { mutableStateOf("Media") }
    val editorPanelScrollState = rememberScrollState()
    LaunchedEffect(activeTool) { editorPanelScrollState.scrollTo(0) }
    var canvasAspect by remember { mutableFloatStateOf(9f / 16f) }
    var canvasBackground by remember { mutableIntStateOf(android.graphics.Color.BLACK) }
    var stickerTimings by remember { mutableStateOf(listOf<com.framevideoeditor.domain.TimelineRange>()) }
    var stickerUris by remember { mutableStateOf(listOf<Uri>()) }
    val backgroundRemovedImages = remember { mutableStateMapOf<String, Bitmap>() }
    var backgroundRemovalBusy by remember { mutableStateOf(false) }
    var stickerTransforms by remember { mutableStateOf(listOf<StickerTransform>()) }
    var stickerMasks by remember { mutableStateOf(listOf<com.framevideoeditor.domain.MaskShape>()) }
    var stickerKeyframes by remember { mutableStateOf(listOf<List<EffectKeyframe>>()) }
    var selectedStickerIndex by remember { mutableIntStateOf(0) }
    val selectedStickerMask = stickerMasks.getOrNull(selectedStickerIndex) ?: com.framevideoeditor.domain.MaskShape.NONE
    val selectedSticker = stickerTransforms.getOrNull(selectedStickerIndex) ?: StickerTransform()
    var musicVolume by remember { mutableFloatStateOf(0.8f) }
    var rotationDegrees by remember { mutableIntStateOf(0) }
    var videoScale by remember { mutableFloatStateOf(1f) }
    var videoMask by remember { mutableStateOf(com.framevideoeditor.domain.MaskShape.NONE) }
    var removeOriginalAudio by remember { mutableStateOf(false) }
    var filterPreset by remember { mutableStateOf("None") }
    var overlayX by remember { mutableFloatStateOf(0f) }
    var overlayY by remember { mutableFloatStateOf(0f) }
    var nullCreated by remember { mutableStateOf(false) }
    var nullGroups by remember { mutableStateOf(NullGroupTargets()) }
    var nullX by remember { mutableFloatStateOf(0f) }
    var nullY by remember { mutableFloatStateOf(0f) }
    var nullZ by remember { mutableFloatStateOf(0f) }
    var nullRotationZ by remember { mutableFloatStateOf(0f) }
    var nullRotationX by remember { mutableFloatStateOf(0f) }
    var nullRotationY by remember { mutableFloatStateOf(0f) }
    var stickerX by remember { mutableFloatStateOf(0f) }
    var stickerY by remember { mutableFloatStateOf(0f) }
    var stickerScale by remember { mutableFloatStateOf(1f) }
    var stickerRotation by remember { mutableFloatStateOf(0f) }
    var effectKeyframes by remember { mutableStateOf(listOf<EffectKeyframe>()) }
    val undoHistory = remember { mutableStateListOf<EditorSnapshot>() }
    val redoHistory = remember { mutableStateListOf<EditorSnapshot>() }

    fun currentSnapshot() = EditorSnapshot(positionMs, clips.toList(), selected, startMs, endMs, overlayText, textEffectPreset, textTiming, captions.toList(), canvasAspect, canvasBackground, stickerTimings.toList(), stickerUris.toList(), stickerTransforms.toList(), stickerMasks.toList(), stickerKeyframes.map { it.toList() }, selectedStickerIndex, musicUri, musicVolume, exportResolution, exportBitrate, rotationDegrees, videoScale, videoMask, removeOriginalAudio, filterPreset, overlayX, overlayY, nullCreated, nullGroups, nullX, nullY, nullZ, nullRotationZ, nullRotationX, nullRotationY, stickerX, stickerY, stickerScale, stickerRotation, effectKeyframes.toList())
    fun rememberEdit() {
        undoHistory.add(currentSnapshot())
        if (undoHistory.size > 50) undoHistory.removeAt(0)
        redoHistory.clear()
    }
    fun proxyFor(clip: Clip): Uri {
        val path = proxyPaths[clip.uri.toString()]
            ?: File(File(context.filesDir, "proxies"), "proxy_${clip.uri.toString().hashCode().toUInt().toString(16)}.mp4").absolutePath
        val file = File(path)
        if (file.exists()) proxyPaths[clip.uri.toString()] = path
        return if (file.exists()) Uri.fromFile(file) else clip.uri
    }
    fun createAppliedEffect(id: String): PackageShaderEffect? {
        if (id !in installedEffectIds) return null
        val values = effectParameterValues[id] ?: effectSettings[id]?.parameters?.associate { it.id to it.default }.orEmpty()
        return PackageShaderEffect(effectStore.packageDirectory(id), values)
    }
    fun appliedEffects() = effectStack.mapNotNull(::createAppliedEffect)
    val activeClip = clips.getOrNull(selected)
    val effectProgress = keyframeProgressFromTimelineMs(positionMs, startMs, endMs.takeIf { it > startMs } ?: durationMs)
    val animatedEffect = interpolateEffect(effectKeyframes, effectProgress)
    val activeCaption = activeCaptionAt(captions, positionMs)
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setVideoEffects(emptyList())
            setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) {
                        durationMs = duration.coerceAtLeast(0L)
                        if (endMs == 0L) endMs = durationMs
                    }
                }
            })
        }
    }
    LaunchedEffect(player, effectStack, effectParameterValues, installedEffectIds) {
        player.setVideoEffects(appliedEffects())
    }
    fun stepFrame(forward: Boolean) {
        val fps = player.videoFormat?.frameRate?.takeIf { it.isFinite() && it > 0 } ?: return
        player.pause()
        positionMs = com.framevideoeditor.domain.adjacentFrameMs(positionMs, durationMs, fps, forward)
        player.seekTo(positionMs)
    }

    val previewPlayer = player
    LaunchedEffect(player, playing, activeClip, durationMs) {
        while (playing && activeClip != null) {
            val clip = activeClip
            val clipDuration = (clip.endMs.takeIf { it > clip.startMs } ?: durationMs).coerceAtLeast(1L)
            val progress = ((player.currentPosition - clip.startMs).toFloat() / (clipDuration - clip.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
            player.setPlaybackSpeed(clip.speedAt(progress))
            positionMs = player.currentPosition
            delay(80)
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    fun restoreSnapshot(snapshot: EditorSnapshot) {
        lastSplitNotice = null
        positionMs = snapshot.positionMs
        durationMs = 0L
        clips = snapshot.clips
        selected = snapshot.selected.coerceIn(0, (snapshot.clips.size - 1).coerceAtLeast(0))
        startMs = snapshot.startMs
        endMs = snapshot.endMs
        overlayText = snapshot.overlayText
        textEffectPreset = snapshot.textEffectPreset
        textTiming = snapshot.textTiming
        captions = snapshot.captions
        canvasAspect = snapshot.canvasAspect
        canvasBackground = snapshot.canvasBackground
        stickerTimings = snapshot.stickerTimings
        stickerUris = snapshot.stickerUris
        stickerTransforms = snapshot.stickerTransforms
        stickerMasks = snapshot.stickerMasks
        stickerKeyframes = snapshot.stickerKeyframes
        selectedStickerIndex = snapshot.selectedStickerIndex.coerceAtLeast(0)
        musicUri = snapshot.musicUri
        musicVolume = snapshot.musicVolume
        exportResolution = snapshot.exportResolution
        exportBitrate = snapshot.exportBitrate
        rotationDegrees = snapshot.rotationDegrees
        videoScale = snapshot.videoScale
        videoMask = snapshot.videoMask
        removeOriginalAudio = snapshot.removeOriginalAudio
        filterPreset = snapshot.filterPreset
        overlayX = snapshot.overlayX
        overlayY = snapshot.overlayY
        nullCreated = snapshot.nullCreated
        nullGroups = snapshot.nullGroups
        nullX = snapshot.nullX
        nullY = snapshot.nullY
        nullZ = snapshot.nullZ
        nullRotationZ = snapshot.nullRotationZ
        nullRotationX = snapshot.nullRotationX
        nullRotationY = snapshot.nullRotationY
        stickerX = snapshot.stickerX
        stickerY = snapshot.stickerY
        stickerScale = snapshot.stickerScale
        stickerRotation = snapshot.stickerRotation
        effectKeyframes = snapshot.effectKeyframes
        player.setPlaybackSpeed(clips.getOrNull(selected)?.speed ?: 1f)
        val clip = clips.getOrNull(selected)
        if (clip == null) {
            player.clearMediaItems()
        } else {
            val playbackUri = if (useProxies) proxyFor(clip) else clip.uri
            player.setMediaItem(MediaItem.fromUri(playbackUri))
            player.prepare()
            player.seekTo(positionMs)
            player.pause()
        }
    }

    fun loadClip(index: Int) {
        val clip = clips.getOrNull(index) ?: return
        selected = index
        durationMs = 0L
        positionMs = clip.startMs
        val playbackUri = if (useProxies) proxyFor(clip) else clip.uri
        player.setMediaItem(MediaItem.fromUri(playbackUri))
        player.prepare()
        player.setPlaybackSpeed(clip.speed)
        player.seekTo(clip.startMs)
        player.pause()
        startMs = clip.startMs
        endMs = clip.endMs
        positionMs = clip.startMs
    }

    fun generateProxy() {
        val clip = activeClip ?: return
        if (proxyGenerating) return
        proxyGenerating = true
        proxyProgress = 0f
        proxyMessage = "Preparing 540p proxy…"
        val directory = File(context.filesDir, "proxies").apply { mkdirs() }
        val output = File(directory, "proxy_${clip.uri.toString().hashCode().toUInt().toString(16)}.mp4")
        if (output.exists()) output.delete()
        val item = EditedMediaItem.Builder(MediaItem.fromUri(clip.uri))
            .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(540))))
            .build()
        lateinit var transformer: Transformer
        val progressHolder = ProgressHolder()
        val handler = Handler(Looper.getMainLooper())
        lateinit var poll: Runnable
        poll = Runnable {
            if (proxyGenerating) {
                if (transformer.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    proxyProgress = progressHolder.progress / 100f
                }
                handler.postDelayed(poll, 250)
            }
        }
        val proxyEncoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(2_000_000).build())
            .build()
        transformer = Transformer.Builder(context).setEncoderFactory(proxyEncoderFactory).addListener(object : Transformer.Listener {
            override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: ExportResult) {
                handler.removeCallbacks(poll)
                proxyGenerating = false
                proxyProgress = 1f
                proxyPaths[clip.uri.toString()] = output.absolutePath
                proxyMessage = "Proxy ready · 540p · 2 Mbps"
                if (useProxies && clips.getOrNull(selected)?.uri == clip.uri) {
                    player.setMediaItem(MediaItem.fromUri(Uri.fromFile(output)))
                    player.prepare()
                    player.seekTo(positionMs)
                    player.pause()
                }
                Toast.makeText(context, "540p proxy generated", Toast.LENGTH_SHORT).show()
            }
            override fun onError(composition: androidx.media3.transformer.Composition, exportResult: ExportResult, exportException: ExportException) {
                handler.removeCallbacks(poll)
                proxyGenerating = false
                proxyProgress = 0f
                output.delete()
                proxyMessage = "Proxy failed: ${exportException.message ?: "export error"}"
                Toast.makeText(context, proxyMessage, Toast.LENGTH_LONG).show()
            }
        }).build()
        handler.post(poll)
        try { transformer.start(item, output.absolutePath) }
        catch (error: Exception) {
            handler.removeCallbacks(poll)
            proxyGenerating = false
            proxyMessage = "Proxy failed: ${error.message ?: "could not start"}"
            Toast.makeText(context, proxyMessage, Toast.LENGTH_LONG).show()
        }
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            }
            val added = uris.map { Clip(it) }
            rememberEdit()
            clips = clips + added
            if (clips.size == added.size) loadClip(0)
            Toast.makeText(context, "${uris.size} clip(s) added", Toast.LENGTH_SHORT).show()
        }
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            rememberEdit()
            musicUri = uri
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        }
    }

    val xmlMediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val media = pendingXmlMedia
        pendingXmlMedia = emptyList()
        if (uris.isNotEmpty() && media.isNotEmpty()) {
            uris.forEach { picked -> try { context.contentResolver.takePersistableUriPermission(picked, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {} }
            rememberEdit()
            // XML scene files usually retain a MIME type. When they do not, use the
            // selected document's content type so ordinary media refs can still relink.
            val matched = media.zip(uris).map { (layer, picked) ->
                val rawType = layer.type.lowercase()
                val mime = when (rawType) {
                    "video" -> "video/*"
                    "image" -> "image/*"
                    "audio" -> "audio/*"
                    else -> rawType.ifBlank { context.contentResolver.getType(picked).orEmpty() }.lowercase()
                }
                Triple(layer, picked, mime)
            }
            val videos = matched.filter { it.third.startsWith("video/") }.map { Clip(it.second) }
            val images = matched.filter { it.third.startsWith("image/") }
            val audios = matched.filter { it.third.startsWith("audio/") }
            val oldClipCount = clips.size
            if (videos.isNotEmpty()) clips = clips + videos
            if (images.isNotEmpty()) {
                stickerUris = stickerUris + images.map { it.second }
                stickerTimings = stickerTimings + images.map { com.framevideoeditor.domain.TimelineRange(it.first.startMs, it.first.endMs) }
                stickerTransforms = stickerTransforms + images.map { StickerTransform() }
                stickerMasks = stickerMasks + images.map { com.framevideoeditor.domain.MaskShape.NONE }
                stickerKeyframes = stickerKeyframes + images.map { emptyList() }
                selectedStickerIndex = (stickerUris.size - 1).coerceAtLeast(0)
            }
            audios.firstOrNull()?.let { musicUri = it.second }
            if (videos.isNotEmpty() && oldClipCount == 0) loadClip(oldClipCount)
            xmlImportNotice = "Relinked ${minOf(uris.size, media.size)} of ${media.size} media layer(s)" + if (uris.size != media.size) " · unmatched files were skipped" else ""
            Toast.makeText(context, xmlImportNotice, Toast.LENGTH_LONG).show()
        }
    }

    val xmlProjectPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            val result = runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 10 * 1024 * 1024) { "XML file is larger than 10 MB" }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                } ?: error("Could not open XML file")
                AlightXmlImporter.parse(bytes)
            }
            result.onSuccess { imported ->
                rememberEdit()
                if (imported.width > 0 && imported.height > 0) canvasAspect = imported.width.toFloat() / imported.height.toFloat()
                imported.backgroundColor?.let { canvasBackground = it }
                val firstText = imported.texts.firstOrNull()
                if (firstText != null) {
                    overlayText = firstText.text
                    textEffectPreset = "None"
                    textTiming = com.framevideoeditor.domain.TimelineRange(firstText.startMs, firstText.endMs)
                    captions = captions + imported.texts.drop(1).map { CaptionCue(it.startMs, it.endMs, it.text) }
                    activeTool = "Text"
                }
                val ignored = buildList {
                    if (imported.shapeLayerCount > 0) add("${imported.shapeLayerCount} shape layer(s) aren’t supported yet")
                    if (imported.effectCount > 0) add("${imported.effectCount} effect(s) weren’t imported")
                    if (imported.texts.size > 1) add("extra text layers were imported as captions")
                }
            xmlImportNotice = "${imported.title}: canvas and ${imported.texts.size} text layer(s) imported" + if (ignored.isNotEmpty()) " · " + ignored.joinToString(" · ") else ""
                Toast.makeText(context, xmlImportNotice, Toast.LENGTH_LONG).show()
                if (imported.media.isNotEmpty()) {
                    pendingXmlMedia = imported.media
                    Toast.makeText(context, "Select the referenced media files in the same order as their XML layers", Toast.LENGTH_LONG).show()
                    xmlMediaPicker.launch(arrayOf("video/*", "image/*", "audio/*"))
                }
            }.onFailure { error ->
                xmlImportNotice = "XML import failed: ${error.message ?: "unsupported file"}"
                Toast.makeText(context, xmlImportNotice, Toast.LENGTH_LONG).show()
            }
        }
    }

    val stickerPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            }
            rememberEdit()
            stickerUris = stickerUris + uris
            stickerTimings = stickerTimings + uris.map { com.framevideoeditor.domain.TimelineRange(startMs, endMs.takeIf { it > startMs } ?: durationMs) }
            stickerTransforms = stickerTransforms + uris.map { StickerTransform() }
            stickerMasks = stickerMasks + uris.map { com.framevideoeditor.domain.MaskShape.NONE }
            stickerKeyframes = stickerKeyframes + uris.map { emptyList() }
            selectedStickerIndex = stickerUris.size + uris.size - 1
            activeTool = "Stickers"
            Toast.makeText(context, "${uris.size} image layer(s) added", Toast.LENGTH_SHORT).show()
        }
    }

    fun saveClipRange(newStart: Long = startMs, newEnd: Long = if (endMs > 0) endMs else durationMs, seekToStart: Boolean = true) {
        val clip = clips.getOrNull(selected) ?: return
        val sourceEnd = if (durationMs > 0) durationMs else newEnd
        if (newStart < 0L || newEnd <= newStart || newEnd > sourceEnd) {
            Toast.makeText(context, "Choose a valid range inside the clip", Toast.LENGTH_SHORT).show()
            return
        }
        rememberEdit()
        startMs = newStart
        endMs = newEnd
        clips = clips.toMutableList().also { it[selected] = clip.copy(startMs = newStart, endMs = newEnd) }
        if (seekToStart) {
            positionMs = newStart
            player.seekTo(newStart)
        }
        Toast.makeText(context, "Trim applied", Toast.LENGTH_SHORT).show()
    }

    fun splitAtPlayhead() {
        val clip = clips.getOrNull(selected) ?: return
        val end = if (clip.endMs > 0) clip.endMs else durationMs
        if (positionMs <= clip.startMs || positionMs >= end) {
            lastSplitNotice = "Move the playhead inside this clip, then tap Split."
            Toast.makeText(context, "Move playhead inside the selected clip", Toast.LENGTH_SHORT).show()
            return
        }
        val cutAt = positionMs
        val parts = listOf(clip.copy(endMs = positionMs), clip.copy(startMs = positionMs, endMs = end))
        rememberEdit()
        clips = clips.toMutableList().also { it.removeAt(selected); it.addAll(selected, parts) }
        loadClip(selected)
        lastSplitNotice = "Split at ${formatTime(cutAt)} · timeline now has ${clips.size} clips"
        Toast.makeText(context, "Clip split at ${formatTime(cutAt)}", Toast.LENGTH_LONG).show()
    }

    fun moveClip(from: Int, to: Int) {
        if (to !in clips.indices) return
        rememberEdit()
        clips = clips.toMutableList().also { val item = it.removeAt(from); it.add(to, item) }
        selected = to
        loadClip(to)
    }

    fun exportProject() {
        if (clips.isEmpty() || exporting) return
        val projectClips = clips.mapIndexed { index, clip ->
            if (index == selected) clip.copy(startMs = startMs, endMs = endMs.takeIf { it > 0L } ?: durationMs)
            else clip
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
        val videoItems = finalClips.mapIndexed { index, media ->
            val clip = projectClips[index]
            val sourceDurationUs = ((clip.endMs - clip.startMs).coerceAtLeast(1L)) * 1000L
            val speedProvider = object : androidx.media3.common.audio.SpeedProvider {
                override fun getSpeed(timeUs: Long): Float = clip.speedAt((timeUs.toFloat() / sourceDurationUs.toFloat()).coerceIn(0f, 1f))
                override fun getNextSpeedChangeTimeUs(timeUs: Long): Long {
                    return clip.speedPoints.sortedBy { it.progress }
                        .firstOrNull { it.progress * sourceDurationUs > timeUs }
                        ?.let { (it.progress * sourceDurationUs).toLong() } ?: C.TIME_UNSET
                }
            }
            val builder = EditedMediaItem.Builder(media)
                .setRemoveAudio(removeOriginalAudio)
                .setSpeed(speedProvider)
            val effects = mutableListOf<androidx.media3.common.Effect>()
            var sourceWidth = 1080
            var sourceHeight = 1920
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, clip.uri)
                sourceWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: sourceWidth
                sourceHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: sourceHeight
                val sourceRotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (sourceRotation % 180 != 0) { val oldWidth = sourceWidth; sourceWidth = sourceHeight; sourceHeight = oldWidth }
            } catch (_: Exception) { } finally { try { retriever.release() } catch (_: Exception) { } }
            val outputSize = canvasOutputSize(exportResolution, canvasAspect)
            val outputHeight = outputSize.height
            val outputWidth = outputSize.width
            effects.add(Presentation.createForWidthAndHeight(outputWidth, outputHeight, Presentation.LAYOUT_SCALE_TO_FIT))
            val followsNull = nullCreated && nullGroups.video
            val depth = if (followsNull) perspectiveDepthScale(nullZ) else 1f
            val finalRotation = rotationDegrees.toFloat() + if (followsNull) nullRotationZ else 0f
            if (videoScale != 1f || finalRotation != 0f || depth != 1f) {
                effects.add(ScaleAndRotateTransformation.Builder()
                    .setScale(videoScale * depth, videoScale * depth)
                    .setRotationDegrees(finalRotation)
                    .build())
            }
            when (filterPreset) {
                "B&W" -> effects.add(RgbFilter.createGrayscaleFilter())
                "Negative" -> effects.add(RgbFilter.createInvertedFilter())
                "Sepia" -> {
                    val sepiaMatrix = floatArrayOf(
                        0.393f, 0.349f, 0.272f, 0f,
                        0.769f, 0.686f, 0.534f, 0f,
                        0.189f, 0.168f, 0.131f, 0f,
                        0f, 0f, 0f, 1f
                    )
                    effects.add(androidx.media3.effect.RgbMatrix { _, _ -> sepiaMatrix })
                }
            }
            effects.addAll(appliedEffects())
            val visualOverlays = mutableListOf<androidx.media3.effect.TextureOverlay>()
            val matte = canvasMatte(outputWidth, outputHeight, sourceWidth, sourceHeight, videoMask, canvasBackground)
            val matteSettings = androidx.media3.effect.StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, 0f).setScale(1f, 1f).build()
            visualOverlays.add(object : BitmapOverlay() {
                override fun getBitmap(presentationTimeUs: Long): Bitmap = matte
                override fun getOverlaySettings(presentationTimeUs: Long): androidx.media3.common.OverlaySettings = matteSettings
            })
            stickerUris.forEachIndexed { layerIndex, stickerUri ->
                val baseTransform = stickerTransforms.getOrNull(layerIndex) ?: StickerTransform()
                try {
                    val decodedBitmap = context.contentResolver.openInputStream(stickerUri)?.use { BitmapFactory.decodeStream(it) }
                    val sourceBitmap = backgroundRemovedImages[stickerUri.toString()] ?: decodedBitmap
                    val bitmap = sourceBitmap?.let { maskStickerBitmap(it, stickerMasks.getOrNull(layerIndex) ?: com.framevideoeditor.domain.MaskShape.NONE) }
                    if (bitmap != null) {
                        val followsNull = nullCreated && layerIndex in nullGroups.stickerIndices
                        val depthScale = if (followsNull) perspectiveDepthScale(nullZ) else 1f
                        val timing = stickerTimings.getOrNull(layerIndex) ?: com.framevideoeditor.domain.TimelineRange(clip.startMs, clip.endMs.takeIf { it > clip.startMs } ?: sourceDurationUs / 1000L)
                        val transparent = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { setPixel(0, 0, android.graphics.Color.TRANSPARENT) }
                        visualOverlays.add(object : BitmapOverlay() {
                            private fun layerTransform(presentationTimeUs: Long): StickerTransform {
                                val progress = keyframeProgressFromPresentationTimeUs(presentationTimeUs, sourceDurationUs)
                                return interpolateStickerTransform(baseTransform, stickerKeyframes.getOrNull(layerIndex).orEmpty(), progress)
                            }
                            override fun getBitmap(presentationTimeUs: Long): Bitmap {
                                val sourceMs = clip.startMs + presentationTimeUs / 1000L
                                return if (sourceMs in timing.startMs until timing.endMs) bitmap else transparent
                            }
                            override fun getOverlaySettings(presentationTimeUs: Long): androidx.media3.common.OverlaySettings {
                                val transform = layerTransform(presentationTimeUs)
                                return androidx.media3.effect.StaticOverlaySettings.Builder()
                                    .setBackgroundFrameAnchor((transform.x + if (followsNull) nullX else 0f).coerceIn(-0.9f, 0.9f), (transform.y + if (followsNull) nullY else 0f).coerceIn(-0.9f, 0.9f))
                                    .setScale((0.38f * transform.scale * depthScale).coerceIn(0.05f, 1.5f), (0.38f * transform.scale * depthScale).coerceIn(0.05f, 1.5f))
                                    .setRotationDegrees(transform.rotation + if (followsNull) nullRotationZ else 0f)
                                    .setAlphaScale(transform.opacity)
                                    .build()
                            }
                        })
                    }
                } catch (_: Exception) { }
            }
            if (overlayText.isNotBlank()) {
                val textOverlay = object : TextOverlay() {
                    override fun getText(presentationTimeUs: Long): SpannableString {
                        val sourceMs = clip.startMs + presentationTimeUs / 1000L
                        if (textTiming?.let { sourceMs in it.startMs until it.endMs } == false) return SpannableString("")
                        val value = SpannableString(applyTextEffect(overlayText, textEffectPreset, sourceMs, durationMs))
                        if (value.isNotEmpty()) value.setSpan(ForegroundColorSpan(android.graphics.Color.WHITE), 0, value.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        return value
                    }
                    override fun getOverlaySettings(presentationTimeUs: Long): androidx.media3.common.OverlaySettings {
                        val progress = keyframeProgressFromPresentationTimeUs(presentationTimeUs, sourceDurationUs)
                        val key = interpolateEffect(effectKeyframes, progress)
                        val followsNull = nullCreated && nullGroups.text
                        val scale = (key.scale * (if (followsNull) perspectiveDepthScale(nullZ) else 1f)).coerceIn(0.2f, 4f)
                        return androidx.media3.effect.StaticOverlaySettings.Builder()
                            .setBackgroundFrameAnchor((key.x + if (followsNull) nullX else 0f).coerceIn(-0.9f, 0.9f), (key.y + if (followsNull) nullY else 0f).coerceIn(-0.9f, 0.9f))
                            .setRotationDegrees(key.rotation + if (followsNull) nullRotationZ else 0f)
                            .setScale(scale, scale)
                            .build()
                    }
                }
                visualOverlays.add(textOverlay)
            }
            if (captions.isNotEmpty()) {
                val captionOverlay = object : TextOverlay() {
                    override fun getText(presentationTimeUs: Long): SpannableString {
                        val sourceMs = clip.startMs + presentationTimeUs / 1000L
                        val text = captions.firstOrNull { sourceMs >= it.startMs && sourceMs < it.endMs }?.text.orEmpty()
                        return SpannableString(text).also { value -> if (value.isNotEmpty()) value.setSpan(ForegroundColorSpan(android.graphics.Color.WHITE), 0, value.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                    }
                    override fun getOverlaySettings(presentationTimeUs: Long): androidx.media3.common.OverlaySettings =
                        androidx.media3.effect.StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, 0.78f).setOverlayFrameAnchor(0f, 0.78f).build()
                }
                visualOverlays.add(captionOverlay)
            }
            if (visualOverlays.isNotEmpty()) effects.add(OverlayEffect(visualOverlays))
            builder.setEffects(Effects(emptyList(), effects)).build()
        }
        val videoSequence = EditedMediaItemSequence.withAudioAndVideoFrom(videoItems)
        val sequences = mutableListOf(videoSequence)
        musicUri?.let { uri ->
            val mixer = ChannelMixingAudioProcessor()
            for (channels in 1..6) {
                val coefficients = FloatArray(channels * channels)
                for (channel in 0 until channels) coefficients[channel * channels + channel] = musicVolume
                mixer.putChannelMixingMatrix(ChannelMixingMatrix(channels, channels, coefficients))
            }
            val audioItem = EditedMediaItem.Builder(MediaItem.fromUri(uri))
                .setEffects(Effects(listOf(mixer), emptyList()))
                .build()
            sequences.add(EditedMediaItemSequence.withAudioFrom(listOf(audioItem)).buildUpon().setIsLooping(true).build())
        }
        val composition = androidx.media3.transformer.Composition.Builder(sequences).build()
        exporting = true
        exportProgress = 0f
        val output = File(context.cacheDir, "frame_export_${System.currentTimeMillis()}.mp4")
        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(exportBitrate).build())
            .build()
        val transformer = Transformer.Builder(context).setEncoderFactory(encoderFactory).addListener(object : Transformer.Listener {
            override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: ExportResult) {
                try {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, "FrameEditor_${System.currentTimeMillis()}.mp4")
                        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/FrameEditor")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val destination = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("Could not create gallery file")
                    resolver.openOutputStream(destination)?.use { out -> FileInputStream(output).use { it.copyTo(out) } } ?: error("Could not open gallery output")
                    values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(destination, values, null, null)
                    output.delete()
                    Toast.makeText(context, "Export saved to Movies/FrameEditor", Toast.LENGTH_LONG).show()
                } catch (e: Exception) { Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_LONG).show() }
                finally { exporting = false }
            }
            override fun onError(composition: androidx.media3.transformer.Composition, exportResult: ExportResult, exportException: ExportException) {
                exporting = false
                Toast.makeText(context, "Export failed: ${exportException.message}", Toast.LENGTH_LONG).show()
            }
        }).build()
        transformer.start(composition, output.absolutePath)
        val progressHolder = ProgressHolder()
        val handler = Handler(Looper.getMainLooper())
        val pollProgress = object : Runnable {
            override fun run() {
                if (!exporting) return
                if (transformer.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    exportProgress = (progressHolder.progress / 100f).coerceIn(0f, 1f)
                }
                handler.postDelayed(this, 300)
            }
        }
        handler.post(pollProgress)
    }

    var fullScreenPreview by remember { mutableStateOf(false) }
    if (fullScreenPreview && activeClip != null) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { fullScreenPreview = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Color.Black)) {
                AndroidView(factory = { PlayerView(it).apply { setPlayer(previewPlayer); useController = true } },
                    modifier = Modifier.fillMaxSize().clip(when (videoMask) {
                        com.framevideoeditor.domain.MaskShape.CIRCLE -> CircleShape
                        com.framevideoeditor.domain.MaskShape.RECTANGLE -> RoundedCornerShape(8.dp)
                        else -> androidx.compose.ui.graphics.RectangleShape
                    }).graphicsLayer {
                        val followsNull = nullCreated && nullGroups.video
                        val depth = if (followsNull) perspectiveDepthScale(nullZ) else 1f
                        cameraDistance = 8f * density / depth
                        scaleX = videoScale * depth
                        scaleY = videoScale * depth
                        rotationX = if (followsNull) nullRotationX else 0f
                        rotationY = if (followsNull) nullRotationY else 0f
                        rotationZ = rotationDegrees.toFloat() + if (followsNull) nullRotationZ else 0f
                        translationX = if (followsNull) nullX * size.width else 0f
                        translationY = if (followsNull) nullY * size.height else 0f
                    }, onRelease = { it.player = null })
                IconButton(onClick = { fullScreenPreview = false }, modifier = Modifier.align(Alignment.TopEnd)) { Icon(Icons.Default.Close, "Close preview", tint = Color.White) }
            }
        }
    }
    var draggingClipIndex by remember { mutableIntStateOf(-1) }
    var timelineDragOffset by remember { mutableFloatStateOf(0f) }

    Scaffold(
        containerColor = Color(0xFF08090D),
        topBar = {
            Surface(color = Color(0xFF101116)) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().height(54.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { if (undoHistory.isNotEmpty()) { redoHistory.add(currentSnapshot()); restoreSnapshot(undoHistory.removeAt(undoHistory.lastIndex)) } }, enabled = undoHistory.isNotEmpty()) {
                        Icon(Icons.Default.Undo, "Undo", tint = if (undoHistory.isNotEmpty()) Color.White else Color(0xFF555762))
                    }
                    IconButton(onClick = { if (redoHistory.isNotEmpty()) { undoHistory.add(currentSnapshot()); restoreSnapshot(redoHistory.removeAt(redoHistory.lastIndex)) } }, enabled = redoHistory.isNotEmpty()) {
                        Icon(Icons.Default.Redo, "Redo", tint = if (redoHistory.isNotEmpty()) Color.White else Color(0xFF555762))
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("New project", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Saved locally", color = Color(0xFF858894), style = MaterialTheme.typography.labelSmall)
                    }
                    Button(
                        onClick = { exportProject() },
                        enabled = clips.isNotEmpty() && !exporting,
                        contentPadding = PaddingValues(horizontal = 17.dp, vertical = 7.dp),
                        shape = RoundedCornerShape(7.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF24D5C0), contentColor = Color(0xFF07110F))
                    ) { Text(if (exporting) "${exportProgress.toInt()}%" else "Export", fontWeight = FontWeight.Bold) }
                }
            }
        },
        bottomBar = {
            Surface(color = Color(0xFF101116), tonalElevation = 8.dp, shadowElevation = 14.dp) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    @Composable fun Tool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, action: () -> Unit, enabled: Boolean = true) {
                        val chosen = activeTool == label || (label == "Edit" && activeTool == "Split") || (label == "Overlay" && activeTool == "Stickers")
                        Surface(
                            color = if (chosen) Color(0xFF203B39) else Color.Transparent,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            TextButton(onClick = { activeTool = label; action() }, enabled = enabled, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.widthIn(min = 42.dp)) {
                                    Icon(icon, null, tint = if (chosen) Color(0xFF42E5CF) else Color(0xFFE2E3E8), modifier = Modifier.size(21.dp))
                                    Text(label, color = if (chosen) Color(0xFF42E5CF) else Color(0xFFB9BBC4), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                    }
                    Tool(Icons.Default.VideoLibrary, "Media", { videoPicker.launch(arrayOf("video/*")) })
                    Tool(Icons.Default.ContentCut, "Edit", { activeTool = "Split" })
                    Tool(Icons.Default.MusicNote, "Audio", { musicPicker.launch(arrayOf("audio/*")) })
                    Tool(Icons.Default.TextFields, "Text", { })
                    Tool(Icons.Default.AddPhotoAlternate, "Overlay", { stickerPicker.launch(arrayOf("image/*")) })
                    Tool(Icons.Default.AutoAwesome, "Effects", { activeTool = "Effects" })
                    Tool(Icons.Default.MoreHoriz, "More", { })
                }
            }
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            // Large, centered portrait preview like a mobile editing workspace.
            Box(
                Modifier.fillMaxWidth().height(220.dp).background(Color(0xFF08090D)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.height(200.dp).aspectRatio(canvasAspect)
                        .background(Color(canvasBackground), RoundedCornerShape(4.dp))
                        .border(1.dp, Color(0xFF30333D), RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (activeClip != null) {
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            if (!fullScreenPreview) AndroidView(
                                factory = { PlayerView(it).apply { setPlayer(previewPlayer); useController = false } },
                                modifier = Modifier.fillMaxSize().clip(
                                    when (videoMask) {
                                        com.framevideoeditor.domain.MaskShape.CIRCLE -> CircleShape
                                        com.framevideoeditor.domain.MaskShape.RECTANGLE -> RoundedCornerShape(8.dp)
                                        else -> androidx.compose.ui.graphics.RectangleShape
                                    }
                                ).graphicsLayer {
                                    val followsNull = nullCreated && nullGroups.video
                                    val depth = if (followsNull) perspectiveDepthScale(nullZ) else 1f
                                    cameraDistance = 8f * density / depth
                                    scaleX = videoScale * depth
                                    scaleY = videoScale * depth
                                    rotationX = if (followsNull) nullRotationX else 0f
                                    rotationY = if (followsNull) nullRotationY else 0f
                                    rotationZ = rotationDegrees.toFloat() + if (followsNull) nullRotationZ else 0f
                                    translationX = if (followsNull) nullX * size.width else 0f
                                    translationY = if (followsNull) nullY * size.height else 0f
                                },
                                onRelease = { it.player = null }
                            )
                            stickerUris.forEachIndexed { layerIndex, stickerUri ->
                                if ((stickerTimings.getOrNull(layerIndex) ?: com.framevideoeditor.domain.TimelineRange(startMs, endMs)).let { positionMs >= it.startMs && positionMs < it.endMs }) {
                                val transform = interpolateStickerTransform(stickerTransforms.getOrNull(layerIndex) ?: StickerTransform(), stickerKeyframes.getOrNull(layerIndex).orEmpty(), effectProgress)
                                val layerMask = stickerMasks.getOrNull(layerIndex) ?: com.framevideoeditor.domain.MaskShape.NONE
                                val stickerBitmap = remember(stickerUri, layerMask, backgroundRemovedImages[stickerUri.toString()]) {
                                    try {
                                        val source = backgroundRemovedImages[stickerUri.toString()] ?: context.contentResolver.openInputStream(stickerUri)?.use { BitmapFactory.decodeStream(it) }
                                        source?.let { bitmap -> maskStickerBitmap(bitmap, layerMask).asImageBitmap() }
                                    } catch (_: Exception) { null }
                                }
                                if (stickerBitmap != null) {
                                    Image(
                                        bitmap = stickerBitmap,
                                        contentDescription = "Image layer",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .size(112.dp)
                                            .graphicsLayer {
                                                val followsNull = nullCreated && layerIndex in nullGroups.stickerIndices
                                                val depthScale = transform.scale * if (followsNull) perspectiveDepthScale(nullZ) else 1f
                                                cameraDistance = 8f * density / depthScale
                                                rotationX = if (followsNull) nullRotationX else 0f
                                                rotationY = if (followsNull) nullRotationY else 0f
                                                scaleX = depthScale
                                                scaleY = depthScale
                                                rotationZ = transform.rotation + if (followsNull) nullRotationZ else 0f
                                                alpha = transform.opacity
                                                translationX = (transform.x + if (followsNull) nullX else 0f) * size.width
                                                translationY = (transform.y + if (followsNull) nullY else 0f) * size.height
                                            }
                                    )
                                }
                                }
                            }
                            if (overlayText.isNotBlank() && textTiming?.let { positionMs >= it.startMs && positionMs < it.endMs } != false) {
                                Text(
                                    text = applyTextEffect(overlayText, textEffectPreset, positionMs, durationMs),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .offset(x = ((animatedEffect.x + (if (effectKeyframes.isEmpty()) overlayX else 0f) + if (nullCreated && nullGroups.text) nullX else 0f) * maxWidth.value).dp, y = ((animatedEffect.y + (if (effectKeyframes.isEmpty()) overlayY else 0f) + if (nullCreated && nullGroups.text) nullY else 0f) * maxHeight.value).dp)
                                        .graphicsLayer {
                                            val followsNull = nullCreated && nullGroups.text
                                            val depthScale = animatedEffect.scale * if (followsNull) perspectiveDepthScale(nullZ) else 1f
                                            cameraDistance = 8f * density / depthScale
                                            rotationX = if (followsNull) nullRotationX else 0f
                                            rotationY = if (followsNull) nullRotationY else 0f
                                            scaleX = depthScale
                                            scaleY = depthScale
                                            rotationZ = animatedEffect.rotation + if (followsNull) nullRotationZ else 0f
                                            shadowElevation = if (nullCreated) kotlin.math.abs(nullZ) * 24f else 0f
                                        }
                                        .background(Color(0x55000000), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 5.dp, vertical = 3.dp)
                                        .pointerInput(Unit) {
                                            detectDragGestures { change, dragAmount ->
                                                change.consume()
                                                overlayX = (overlayX + dragAmount.x / size.width.coerceAtLeast(1) * 2f).coerceIn(-0.8f, 0.8f)
                                                overlayY = (overlayY + dragAmount.y / size.height.coerceAtLeast(1) * 2f).coerceIn(-0.8f, 0.8f)
                                            }
                                        }
                                )
                            }
                            activeCaption?.let { caption ->
                                Surface(
                                    color = Color(0xCC08090D), shape = RoundedCornerShape(5.dp),
                                    modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 8.dp, vertical = 16.dp)
                                ) {
                                    Text(caption.text, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                }
                            }
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Movie, null, tint = Color(0xFF656A78), modifier = Modifier.size(38.dp))
                            Text("Preview", color = Color(0xFF9295A1))
                            TextButton(onClick = { videoPicker.launch(arrayOf("video/*")) }) { Text("＋ Add video", color = Color(0xFF35D8C4)) }
                        }
                    }
                }
            }

            // Transport controls and current time.
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF08090D)).padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(formatTime(positionMs), color = Color.White, style = MaterialTheme.typography.labelMedium)
                Text(" / " + formatTime(durationMs), color = Color(0xFF858894), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                val canStep = durationMs > 0 && (player.videoFormat?.frameRate ?: 0f) > 0
                IconButton(onClick = { stepFrame(false) }, enabled = canStep) {
                    Icon(Icons.Default.SkipPrevious, "Previous frame", tint = if (canStep) Color.White else Color.Gray)
                }
                IconButton(onClick = { if (playing) player.pause() else player.play() }, enabled = activeClip != null) {
                    Icon(if (playing) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled, null, tint = Color.White, modifier = Modifier.size(34.dp))
                }
                IconButton(onClick = { stepFrame(true) }, enabled = canStep) {
                    Icon(Icons.Default.SkipNext, "Next frame", tint = if (canStep) Color.White else Color.Gray)
                }
                IconButton(onClick = { fullScreenPreview = true }, enabled = activeClip != null) {
                    Icon(Icons.Default.Fullscreen, "Full-screen preview", tint = Color.White)
                }
            }

            // Keep the player and transport controls pinned while the timeline and tool
            // controls scroll independently below them.
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(editorPanelScrollState)
            ) {
            // Show the selected tool directly under the pinned preview; keep the timeline below it.
            Column(
                Modifier.fillMaxWidth()
                    .background(Color(0xFF12141A), RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .border(1.dp, Color(0xFF252832), RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (activeClip == null) {
                    Surface(color = Color(0xFF21302F), shape = RoundedCornerShape(8.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Add a video to enable clip editing and effect preview.", color = Color(0xFFC5F2E8), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { videoPicker.launch(arrayOf("video/*")) }) { Text("Add video") }
                        }
                    }
                }
                when (activeTool) {
                    "More" -> {
                        Text("More editing tools", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Choose a tool. Your preview stays fixed above while this panel changes.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        val moreTools = listOf(
                            "Split" to Icons.Default.ContentCut,
                            "Captions" to Icons.Default.Subtitles,
                            "Mask" to Icons.Default.Crop,
                            "Adjust" to Icons.Default.Tune,
                            "Transform" to Icons.Default.AspectRatio,
                            "Canvas" to Icons.Default.AspectRatio,
                            "3D/Null" to Icons.Default.Layers,
                            "Animate" to Icons.Default.Animation,
                            "Volume" to Icons.Default.VolumeUp,
                            "Import XML" to Icons.Default.FileOpen
                        )
                        xmlImportNotice?.let { Text(it, color = Color(0xFFB9D5FF), style = MaterialTheme.typography.labelSmall) }
                        moreTools.chunked(3).forEach { rowTools ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                rowTools.forEach { (name, icon) ->
                                    OutlinedButton(
                                        onClick = {
                                            if (name == "Import XML") xmlProjectPicker.launch(arrayOf("application/xml", "text/xml", "text/*", "*/*"))
                                            else activeTool = when (name) { "Animate" -> "Text"; "Volume" -> "Audio"; else -> name }
                                            if (name == "Split") splitAtPlayhead()
                                            if (name == "Captions") activeTool = "Captions"
                                        },
                                        enabled = name !in setOf("Mask", "Adjust", "Transform", "3D/Null") || activeClip != null,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 8.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(icon, null, modifier = Modifier.size(19.dp))
                                            Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                        }
                                    }
                                }
                                repeat(3 - rowTools.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    "Canvas" -> {
                        Text("Canvas format", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Choose the composition ratio and background. These settings affect preview and export.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CanvasPreset.entries.forEach { preset ->
                                FilterChip(selected = kotlin.math.abs(canvasAspect - preset.aspectRatio) < 0.001f, onClick = { rememberEdit(); canvasAspect = preset.aspectRatio }, label = { Text(preset.label) })
                            }
                        }
                        Text("Background", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelMedium)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Black" to android.graphics.Color.BLACK, "White" to android.graphics.Color.WHITE, "Teal" to android.graphics.Color.rgb(22, 117, 105), "Purple" to android.graphics.Color.rgb(76, 45, 112)).forEach { (label, value) ->
                                FilterChip(selected = canvasBackground == value, onClick = { rememberEdit(); canvasBackground = value }, label = { Text(label) })
                            }
                        }
                    }
                    "Captions" -> {
                        Text("Timed captions", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Add a caption at the playhead. Drag its timeline bar to adjust the in and out points.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(value = captionDraft, onValueChange = { captionDraft = it }, modifier = Modifier.fillMaxWidth(), singleLine = false, placeholder = { Text("Type a caption") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                        Button(onClick = {
                            val text = captionDraft.trim()
                            if (text.isNotEmpty() && durationMs > 0L) {
                                rememberEdit()
                                val start = positionMs.coerceIn(0L, durationMs - 1L)
                                captions = (captions + CaptionCue(start, (start + 2_000L).coerceAtMost(durationMs), text)).sortedBy { it.startMs }
                                captionDraft = ""
                            }
                        }, enabled = captionDraft.isNotBlank() && durationMs > 0L) { Text("＋ Add caption at playhead") }
                        captions.forEachIndexed { index, cue ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(formatTime(cue.startMs), color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelSmall)
                                Spacer(Modifier.width(8.dp))
                                OutlinedTextField(value = cue.text, onValueChange = { value -> rememberEdit(); captions = captions.toMutableList().also { it[index] = cue.copy(text = value) } }, modifier = Modifier.weight(1f), singleLine = true)
                                IconButton(onClick = { rememberEdit(); captions = captions.toMutableList().also { it.removeAt(index) } }) { Icon(Icons.Default.Delete, "Remove caption", tint = Color(0xFFFF8A80)) }
                            }
                        }
                    }
                    "Text" -> {
                        Text("Text overlay · keyframe graph", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Add transform keyframes at the playhead. Position, scale and rotation interpolate in preview and export.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        var draggedKeyId by remember { mutableLongStateOf(-1L) }
                        var didStartKeyframeEdit by remember { mutableStateOf(false) }
                        val currentEffectKeyframes = androidx.compose.runtime.rememberUpdatedState(effectKeyframes)
                        Canvas(
                            Modifier.fillMaxWidth().height(112.dp)
                                .background(Color(0xFF171920), RoundedCornerShape(8.dp))
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { touch ->
                                            val w = size.width.toFloat().coerceAtLeast(1f)
                                            val h = size.height.toFloat().coerceAtLeast(1f)
                                            val keys = currentEffectKeyframes.value
                                            draggedKeyId = keys.minByOrNull { point ->
                                                val dx = point.progress * w - touch.x
                                                val dy = h - ((point.scale - 0.2f) / 2.3f).coerceIn(0f, 1f) * h - touch.y
                                                dx * dx + dy * dy
                                            }?.id ?: -1L
                                            didStartKeyframeEdit = false
                                        },
                                        onDrag = { change, _ ->
                                            val id = draggedKeyId
                                            if (id >= 0L && currentEffectKeyframes.value.any { it.id == id }) {
                                                val progress = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                                val scale = (0.2f + (1f - change.position.y / size.height.toFloat()).coerceIn(0f, 1f) * 2.3f).coerceIn(0.2f, 2.5f)
                                                if (!didStartKeyframeEdit) {
                                                    rememberEdit()
                                                    didStartKeyframeEdit = true
                                                }
                                                effectKeyframes = moveEffectKeyframe(currentEffectKeyframes.value, id, progress, scale)
                                                change.consume()
                                            }
                                        },
                                        onDragEnd = { draggedKeyId = -1L; didStartKeyframeEdit = false },
                                        onDragCancel = { draggedKeyId = -1L; didStartKeyframeEdit = false }
                                    )
                                }.padding(8.dp)
                        ) {
                            val w = size.width
                            val h = size.height
                            for (i in 0..4) drawLine(Color(0xFF343742), Offset(0f, h - i / 4f * h), Offset(w, h - i / 4f * h), 1f)
                            val points = effectKeyframes.sortedBy { it.progress }
                            if (points.isNotEmpty()) {
                                val path = Path()
                                points.forEachIndexed { i, point ->
                                    val x = point.progress * w
                                    val y = h - ((point.scale - 0.2f) / 2.3f).coerceIn(0f, 1f) * h
                                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                    drawCircle(if (point.id == draggedKeyId) Color.White else Color(0xFF35D8C4), 6.dp.toPx(), Offset(x, y))
                                }
                                drawPath(path, Color(0xFF35D8C4), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                            }
                        }
                        Text("Drag graph points horizontally to change timing and vertically to change scale.", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                rememberEdit()
                                val point = EffectKeyframe(effectProgress, overlayX, overlayY, animatedEffect.scale, animatedEffect.rotation)
                                effectKeyframes = (effectKeyframes.filterNot { kotlin.math.abs(it.progress - effectProgress) < 0.015f } + point).sortedBy { it.progress }
                            }, enabled = activeClip != null) { Text("＋ Add keyframe") }
                            OutlinedButton(onClick = { rememberEdit(); effectKeyframes = emptyList() }, enabled = effectKeyframes.isNotEmpty()) { Text("Clear keys") }
                        }
                        Text(effectKeyframes.size.toString() + " keyframe(s) · " + (effectProgress * 100).toInt() + "% through clip", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelSmall)
                        Text("Scale · " + (animatedEffect.scale * 100).toInt() + "%", color = Color(0xFFB9BBC4))
                        Slider(value = animatedEffect.scale, onValueChange = { value ->
                            val point = EffectKeyframe(effectProgress, overlayX, overlayY, value, animatedEffect.rotation)
                            effectKeyframes = (effectKeyframes.filterNot { kotlin.math.abs(it.progress - effectProgress) < 0.015f } + point).sortedBy { it.progress }
                        }, valueRange = 0.2f..2.5f)
                        Text("Rotation · " + animatedEffect.rotation.toInt() + "°", color = Color(0xFFB9BBC4))
                        Slider(value = animatedEffect.rotation, onValueChange = { value ->
                            val point = EffectKeyframe(effectProgress, overlayX, overlayY, animatedEffect.scale, value)
                            effectKeyframes = (effectKeyframes.filterNot { kotlin.math.abs(it.progress - effectProgress) < 0.015f } + point).sortedBy { it.progress }
                        }, valueRange = -180f..180f)
                        OutlinedTextField(value = overlayText, onValueChange = { rememberEdit(); overlayText = it; if (it.isNotBlank() && textTiming == null) textTiming = com.framevideoeditor.domain.TimelineRange(startMs, endMs.takeIf { end -> end > startMs } ?: durationMs) }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Type your text") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                        Text("Text effect", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelMedium)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("None", "Count Up", "Count Down", "Drawing Progress", "Text Progress", "Text Randomizer", "Text Spacing", "Text Transform", "Timecode").forEach { mode ->
                                FilterChip(selected = textEffectPreset == mode, onClick = { rememberEdit(); textEffectPreset = mode }, label = { Text(mode) })
                            }
                        }
                        Text("Effect updates in preview and export as the playhead moves.", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                        Text("Drag the text directly on the preview to move it.", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { rememberEdit(); overlayX = 0f; overlayY = -0.45f }) { Text("Top") }
                            OutlinedButton(onClick = { rememberEdit(); overlayX = 0f; overlayY = 0f }) { Text("Center") }
                            OutlinedButton(onClick = { rememberEdit(); overlayX = 0f; overlayY = 0.55f }) { Text("Bottom") }
                        }
                    }
                    "Stickers" -> {
                        Text("Image & sticker layers", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Add transparent PNGs or photos as overlay layers. Layers are included in export.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { stickerPicker.launch(arrayOf("image/*")) }) { Icon(Icons.Default.AddPhotoAlternate, null); Text(" Add image") }
                            Spacer(Modifier.width(8.dp))
                            Text("${stickerUris.size} layer(s)", color = Color.White)
                        }
                        OutlinedButton(
                            onClick = {
                                val uri = stickerUris.getOrNull(selectedStickerIndex) ?: return@OutlinedButton
                                if (backgroundRemovedImages.containsKey(uri.toString())) {
                                    backgroundRemovedImages.remove(uri.toString())
                                    Toast.makeText(context, "Original image restored", Toast.LENGTH_SHORT).show()
                                } else {
                                    backgroundRemovalBusy = true
                                    effectScope.launch {
                                        val result = runCatching {
                                            withContext(Dispatchers.IO) {
                                                val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                                                    ?: error("Could not open image")
                                                removePersonBackground(bitmap)
                                            }
                                        }
                                        backgroundRemovalBusy = false
                                        result.onSuccess {
                                            rememberEdit()
                                            backgroundRemovedImages[uri.toString()] = it
                                            Toast.makeText(context, "Image background removed", Toast.LENGTH_SHORT).show()
                                        }.onFailure {
                                            Toast.makeText(context, "Background removal failed: ${it.message ?: "try another image"}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            },
                            enabled = stickerUris.isNotEmpty() && !backgroundRemovalBusy
                        ) {
                            Text(if (backgroundRemovalBusy) "Removing background…" else if (stickerUris.getOrNull(selectedStickerIndex)?.let { backgroundRemovedImages.containsKey(it.toString()) } == true) "Restore original background" else "Remove image background")
                        }
                        Text("Removes a person background from the selected image. Video background removal is not available yet.", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                        Text("Select a layer to edit its independent transform.", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                        stickerUris.forEachIndexed { index, uri ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FilterChip(selected = selectedStickerIndex == index, onClick = { selectedStickerIndex = index }, label = { Text("Image ${index + 1}") })
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick = {
                                    rememberEdit()
                                    stickerUris = stickerUris.toMutableList().also { it.removeAt(index) }
                                    stickerTimings = stickerTimings.toMutableList().also { if (index in it.indices) it.removeAt(index) }
                                    stickerTransforms = stickerTransforms.toMutableList().also { if (index in it.indices) it.removeAt(index) }
                                    stickerMasks = stickerMasks.toMutableList().also { if (index in it.indices) it.removeAt(index) }
                                    stickerKeyframes = stickerKeyframes.toMutableList().also { if (index in it.indices) it.removeAt(index) }
                                    nullGroups = nullGroups.removeSticker(index)
                                    selectedStickerIndex = (selectedStickerIndex - if (index <= selectedStickerIndex) 1 else 0).coerceAtLeast(0)
                                }) { Icon(Icons.Default.Delete, "Remove image layer", tint = Color(0xFFFF8A80)) }
                            }
                        }
                        Text("Layer position X · ${selectedSticker.x.toInt()}", color = Color(0xFFB9BBC4))
                        Slider(value = selectedSticker.x, onValueChange = { v -> stickerTransforms = stickerTransforms.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(StickerTransform()); it[selectedStickerIndex] = it[selectedStickerIndex].copy(x = v) } }, onValueChangeFinished = { rememberEdit() }, valueRange = -0.8f..0.8f, enabled = stickerUris.isNotEmpty())
                        Text("Layer position Y · ${selectedSticker.y.toInt()}", color = Color(0xFFB9BBC4))
                        Slider(value = selectedSticker.y, onValueChange = { v -> stickerTransforms = stickerTransforms.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(StickerTransform()); it[selectedStickerIndex] = it[selectedStickerIndex].copy(y = v) } }, onValueChangeFinished = { rememberEdit() }, valueRange = -0.8f..0.8f, enabled = stickerUris.isNotEmpty())
                        Text("Layer scale · ${(selectedSticker.scale * 100).toInt()}%", color = Color(0xFFB9BBC4))
                        Slider(value = selectedSticker.scale, onValueChange = { v -> stickerTransforms = stickerTransforms.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(StickerTransform()); it[selectedStickerIndex] = it[selectedStickerIndex].copy(scale = v) } }, onValueChangeFinished = { rememberEdit() }, valueRange = 0.25f..2.5f, enabled = stickerUris.isNotEmpty())
                        Text("Layer rotation · ${selectedSticker.rotation.toInt()}°", color = Color(0xFFB9BBC4))
                        Slider(value = selectedSticker.rotation, onValueChange = { v -> stickerTransforms = stickerTransforms.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(StickerTransform()); it[selectedStickerIndex] = it[selectedStickerIndex].copy(rotation = v) } }, onValueChangeFinished = { rememberEdit() }, valueRange = -180f..180f, enabled = stickerUris.isNotEmpty())
                        Text("Layer opacity · ${(selectedSticker.opacity * 100).toInt()}%", color = Color(0xFFB9BBC4))
                        Slider(value = selectedSticker.opacity, onValueChange = { v -> stickerTransforms = stickerTransforms.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(StickerTransform()); it[selectedStickerIndex] = it[selectedStickerIndex].copy(opacity = v) } }, onValueChangeFinished = { rememberEdit() }, valueRange = 0f..1f, enabled = stickerUris.isNotEmpty())
                        val layerKeys = stickerKeyframes.getOrNull(selectedStickerIndex).orEmpty()
                        Text("Image animation · ${layerKeys.size} keyframe(s)", color = Color(0xFFB9BBC4))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                rememberEdit()
                                val point = EffectKeyframe(effectProgress, selectedSticker.x, selectedSticker.y, selectedSticker.scale, selectedSticker.rotation)
                                stickerKeyframes = stickerKeyframes.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(emptyList()); it[selectedStickerIndex] = (it[selectedStickerIndex].filterNot { key -> kotlin.math.abs(key.progress - effectProgress) < 0.015f } + point).sortedBy { it.progress } }
                            }, enabled = stickerUris.isNotEmpty()) { Text("＋ Keyframe") }
                            OutlinedButton(onClick = { rememberEdit(); stickerKeyframes = stickerKeyframes.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(emptyList()); it[selectedStickerIndex] = emptyList() } }, enabled = layerKeys.isNotEmpty()) { Text("Clear") }
                        }
                        OutlinedButton(onClick = { rememberEdit(); stickerTransforms = stickerTransforms.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(StickerTransform()); it[selectedStickerIndex] = StickerTransform() } }, enabled = stickerUris.isNotEmpty()) { Text("Reset selected layer") }
                    }
                    "Mask" -> {
                        Text("Layer masks", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Video and selected image masks are applied in preview and export.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        Text("Video mask", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(com.framevideoeditor.domain.MaskShape.NONE, com.framevideoeditor.domain.MaskShape.CIRCLE, com.framevideoeditor.domain.MaskShape.RECTANGLE).forEach { shape ->
                                FilterChip(selected = videoMask == shape, onClick = { rememberEdit(); videoMask = shape }, enabled = activeClip != null, label = { Text(shape.name.lowercase().replaceFirstChar { it.uppercase() }) })
                            }
                        }
                        Text("Image ${selectedStickerIndex + 1} mask", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(com.framevideoeditor.domain.MaskShape.NONE, com.framevideoeditor.domain.MaskShape.CIRCLE, com.framevideoeditor.domain.MaskShape.RECTANGLE).forEach { shape ->
                                FilterChip(selected = selectedStickerMask == shape, onClick = { rememberEdit(); stickerMasks = stickerMasks.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(com.framevideoeditor.domain.MaskShape.NONE); it[selectedStickerIndex] = shape } }, enabled = stickerUris.isNotEmpty(), label = { Text(shape.name.lowercase().replaceFirstChar { it.uppercase() }) })
                            }
                        }
                        Text("Image masks are independent per layer.", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                    }
                    "Transform" -> {
                        Text("Video transform", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Scale and rotate the video composition. The same transform is applied to preview and export.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        Text("Scale · ${(videoScale * 100).toInt()}%", color = Color(0xFFB9BBC4))
                        Slider(value = videoScale, onValueChange = { videoScale = it }, onValueChangeFinished = { rememberEdit() }, valueRange = 0.25f..2.5f, enabled = activeClip != null)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Rotation · ${rotationDegrees}°", color = Color(0xFFB9BBC4), modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = { rememberEdit(); rotationDegrees = (rotationDegrees + 270) % 360 }, enabled = activeClip != null) { Icon(Icons.Default.RotateLeft, "Rotate left") }
                            Spacer(Modifier.width(6.dp))
                            OutlinedButton(onClick = { rememberEdit(); rotationDegrees = (rotationDegrees + 90) % 360 }, enabled = activeClip != null) { Icon(Icons.Default.RotateRight, "Rotate right") }
                        }
                        OutlinedButton(onClick = { rememberEdit(); videoScale = 1f; rotationDegrees = 0 }, enabled = videoScale != 1f || rotationDegrees != 0) { Text("Reset video transform") }
                    }
                    "Audio" -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = removeOriginalAudio, onCheckedChange = { rememberEdit(); removeOriginalAudio = it })
                            Text("Mute clip audio", color = Color.White)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Background music", color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text(if (musicUri == null) "No audio selected" else "Audio track added", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(onClick = { musicPicker.launch(arrayOf("audio/*")) }) { Text(if (musicUri == null) "Add audio" else "Change") }
                            if (musicUri != null) IconButton(onClick = { rememberEdit(); musicUri = null }) { Icon(Icons.Default.Close, "Remove audio", tint = Color.White) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Volume", color = Color(0xFFB9BBC4), modifier = Modifier.width(62.dp))
                            Slider(value = musicVolume, onValueChange = { if (kotlin.math.abs(it - musicVolume) > 0.08f) rememberEdit(); musicVolume = it }, modifier = Modifier.weight(1f), enabled = musicUri != null)
                            Text("${(musicVolume * 100).toInt()}%", color = Color.White)
                        }
                    }
                    "3D/Null" -> {
                        Text("Null object controller", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Create a null, then choose which timeline layers follow its transform.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (nullCreated) "Null 1 · active" else "No null object", color = Color.White, modifier = Modifier.weight(1f))
                            Button(onClick = {
                                rememberEdit()
                                if (nullCreated) {
                                    nullCreated = false
                                    nullGroups = NullGroupTargets()
                                    nullX = 0f; nullY = 0f; nullZ = 0f
                                    nullRotationZ = 0f; nullRotationX = 0f; nullRotationY = 0f
                                } else {
                                    nullCreated = true
                                    nullGroups = nullGroups.copy(video = true)
                                }
                            }) { Text(if (nullCreated) "Remove null" else "＋ Create null") }
                        }
                        if (nullCreated) {
                            Text("Group layers under Null 1", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = nullGroups.video, onClick = { rememberEdit(); nullGroups = nullGroups.copy(video = !nullGroups.video) }, label = { Text("Video") })
                                if (overlayText.isNotBlank()) FilterChip(selected = nullGroups.text, onClick = { rememberEdit(); nullGroups = nullGroups.copy(text = !nullGroups.text) }, label = { Text("Text") })
                            }
                            stickerUris.forEachIndexed { index, _ ->
                                FilterChip(selected = index in nullGroups.stickerIndices, onClick = {
                                    rememberEdit()
                                    nullGroups = nullGroups.toggleSticker(index)
                                }, label = { Text("Image ${index + 1}") })
                            }
                            Text("X position · ${nullX.toInt()}%", color = Color(0xFFB9BBC4))
                            Slider(value = nullX, onValueChange = { nullX = it }, onValueChangeFinished = { rememberEdit() }, valueRange = -0.8f..0.8f)
                            Text("Y position · ${nullY.toInt()}%", color = Color(0xFFB9BBC4))
                            Slider(value = nullY, onValueChange = { nullY = it }, onValueChangeFinished = { rememberEdit() }, valueRange = -0.8f..0.8f)
                            Text("Z depth · ${"%.2f".format(nullZ)} · ${"%.0f".format(perspectiveDepthScale(nullZ) * 100)}% scale", color = Color(0xFFB9BBC4))
                            Slider(value = nullZ, onValueChange = { nullZ = it }, onValueChangeFinished = { rememberEdit() }, valueRange = -2f..2f)
                            Text("X rotation · ${nullRotationX.toInt()}°", color = Color(0xFFB9BBC4))
                            Slider(value = nullRotationX, onValueChange = { nullRotationX = it }, onValueChangeFinished = { rememberEdit() }, valueRange = -80f..80f)
                            Text("Y rotation · ${nullRotationY.toInt()}°", color = Color(0xFFB9BBC4))
                            Slider(value = nullRotationY, onValueChange = { nullRotationY = it }, onValueChangeFinished = { rememberEdit() }, valueRange = -80f..80f)
                            Text("Z rotation · ${nullRotationZ.toInt()}°", color = Color(0xFFB9BBC4))
                            Slider(value = nullRotationZ, onValueChange = { nullRotationZ = it }, onValueChangeFinished = { rememberEdit() }, valueRange = -180f..180f)
                            Text("Depth and Z rotation export. X/Y tilt is shown in preview.", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                            OutlinedButton(onClick = { rememberEdit(); nullX = 0f; nullY = 0f; nullZ = 0f; nullRotationZ = 0f; nullRotationX = 0f; nullRotationY = 0f }) { Text("Reset null transform") }
                        }
                    }
                    "Adjust" -> {
                        LumaScope(activeClip?.uri, positionMs)
                        Text("Speed ramp · curve editor", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Shape the speed over the clip. The curve is interpolated during preview and export.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        val ramp = activeClip?.speedPoints?.takeIf { it.isNotEmpty() } ?: listOf(SpeedPoint(0f, 1f), SpeedPoint(1f, 1f))
                        Canvas(Modifier.fillMaxWidth().height(116.dp).background(Color(0xFF171920), RoundedCornerShape(8.dp)).padding(8.dp)) {
                            val w = size.width
                            val h = size.height
                            for (i in 0..4) {
                                val y = h - (i / 4f) * h
                                drawLine(Color(0xFF343742), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                            }
                            val path = Path()
                            val sorted = ramp.sortedBy { it.progress }
                            sorted.forEachIndexed { i, point ->
                                val x = point.progress * w
                                val y = h - ((point.speed - 0.25f) / 3.75f).coerceIn(0f, 1f) * h
                                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                drawCircle(Color(0xFF35D8C4), 5.dp.toPx(), Offset(x, y))
                            }
                            drawPath(path, Color(0xFF35D8C4), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
                        }
                        Text("Ramp presets", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelMedium)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Normal" to listOf(SpeedPoint(0f,1f),SpeedPoint(1f,1f)), "Ramp up" to listOf(SpeedPoint(0f,0.5f),SpeedPoint(0.45f,1f),SpeedPoint(1f,3f)), "Ramp down" to listOf(SpeedPoint(0f,3f),SpeedPoint(0.55f,1f),SpeedPoint(1f,0.5f)), "Montage" to listOf(SpeedPoint(0f,0.5f),SpeedPoint(0.25f,2.5f),SpeedPoint(0.5f,0.5f),SpeedPoint(0.75f,2.5f),SpeedPoint(1f,1f))).forEach { (name, points) ->
                                FilterChip(selected = activeClip?.speedPoints == points, onClick = {
                                    if (activeClip != null) {
                                        rememberEdit()
                                        clips = clips.toMutableList().also { it[selected] = it[selected].copy(speedPoints = points, speed = 1f) }
                                    }
                                }, label = { Text(name) })
                            }
                        }
                        Text("Base speed", color = Color(0xFFB9BBC4))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { rate ->
                                FilterChip(selected = (activeClip?.speed ?: 1f) == rate && activeClip?.speedPoints.isNullOrEmpty(), onClick = {
                                    if (activeClip != null) {
                                        rememberEdit()
                                        clips = clips.toMutableList().also { it[selected] = it[selected].copy(speed = rate, speedPoints = emptyList()) }
                                        player.setPlaybackSpeed(rate)
                                    }
                                }, enabled = activeClip != null, label = { Text("${rate}x") })
                            }
                        }
                        Text("Transform & filters", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Color filter", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelMedium)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            listOf("None", "B&W", "Sepia", "Negative").forEach { preset ->
                                FilterChip(selected = filterPreset == preset, onClick = { rememberEdit(); filterPreset = preset }, label = { Text(preset) })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Rotation", color = Color(0xFFB9BBC4))
                                Text("${rotationDegrees}°", color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(onClick = { rememberEdit(); rotationDegrees = (rotationDegrees + 270) % 360 }) { Icon(Icons.Default.RotateLeft, "Rotate left") }
                            Spacer(Modifier.width(6.dp))
                            OutlinedButton(onClick = { rememberEdit(); rotationDegrees = (rotationDegrees + 90) % 360 }) { Icon(Icons.Default.RotateRight, "Rotate right") }
                        }
                        SingleChoiceSegmentedButtonRow {
                            SegmentedButton(selected = exportResolution == 720, onClick = { rememberEdit(); exportResolution = 720 }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("720p") }
                            SegmentedButton(selected = exportResolution == 1080, onClick = { rememberEdit(); exportResolution = 1080 }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("1080p") }
                        }
                        Text("Video quality · ${exportBitrate / 1_000_000} Mbps", color = Color(0xFFB9BBC4))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            listOf("Compact" to 4_000_000, "Standard" to 8_000_000, "High" to 12_000_000).forEach { (label, bitrate) ->
                                FilterChip(selected = exportBitrate == bitrate, onClick = { rememberEdit(); exportBitrate = bitrate }, enabled = !exporting, label = { Text(label) })
                            }
                        }
                        Text("MP4 · ${exportResolution}p · ${exportBitrate / 1_000_000} Mbps", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall)
                        Text("Preview performance", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Create a local 540p proxy for smoother editing. Final export always uses the original media.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { generateProxy() }, enabled = activeClip != null && !proxyGenerating) {
                                Text(if (proxyGenerating) "Creating ${proxyProgress.times(100).toInt()}%" else "Generate proxy")
                            }
                            FilterChip(selected = useProxies, onClick = {
                                useProxies = !useProxies
                                activeClip?.let { clip ->
                                    val target = if (useProxies) proxyFor(clip) else clip.uri
                                    player.setMediaItem(MediaItem.fromUri(target))
                                    player.prepare()
                                    player.seekTo(positionMs)
                                    player.pause()
                                }
                            }, enabled = activeClip != null, label = { Text("Use proxies") })
                        }
                        if (proxyGenerating) LinearProgressIndicator(progress = { proxyProgress }, modifier = Modifier.fillMaxWidth())
                        Text(proxyMessage, color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall)
                    }
                    "Effects" -> {
                        Text("Effects catalog", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(if (activeClip == null) "Download effects now; add a video before applying them." else "Choose an effect and tap Apply to see it on the video preview. Applied effects are also included in Export.", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.bodySmall)
                        if (effectCatalog.isEmpty() && effectCatalogError != null) Text("Catalog: $effectCatalogError", color = Color(0xFFFFB4AB), style = MaterialTheme.typography.bodySmall)
                        val categories = effectCatalog.map { it.category }.distinct().sorted()
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = effectCategory == null, onClick = { effectCategory = null }, label = { Text("All") })
                            categories.forEach { category -> FilterChip(selected = effectCategory == category, onClick = { effectCategory = category }, label = { Text(category) }) }
                        }
                        val visibleEffects = effectCatalog.filter { effectCategory == null || it.category == effectCategory }
                        if (visibleEffects.isEmpty() && effectCatalogError == null) Text("Loading catalog…", color = Color(0xFFB9BBC4))
                        visibleEffects.forEach { entry ->
                            Surface(color = Color(0xFF171920), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Box(Modifier.fillMaxWidth().height(74.dp).background(Color(0xFF20232B), RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
                                        Canvas(Modifier.fillMaxSize()) {
                                            val center = Offset(size.width / 2f, size.height / 2f)
                                            drawCircle(Color(0xFF42E5CF).copy(alpha = 0.75f), size.minDimension * 0.28f, center)
                                            drawCircle(Color(0xFF816BFF).copy(alpha = 0.65f), size.minDimension * 0.18f, Offset(center.x + size.width * 0.12f, center.y - size.height * 0.04f))
                                            drawRect(Color.White.copy(alpha = 0.08f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()))
                                        }
                                        Text("${entry.name} preview", color = Color.White, style = MaterialTheme.typography.labelMedium)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(entry.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text("${entry.category} · v${entry.version}", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                                        }
                                        if (entry.id in installedEffectIds) {
                                            OutlinedButton(onClick = {
                                                effectStack = if (entry.id in effectStack) effectStack - entry.id else effectStack + entry.id
                                            }, enabled = activeClip != null) { Text(if (activeClip == null) "Add video first" else if (entry.id in effectStack) "Applied ✓" else "Apply to video") }
                                            Spacer(Modifier.width(6.dp))
                                            OutlinedButton(onClick = {
                                                effectStore.delete(entry.id)
                                                installedEffectIds = effectStore.installedIds()
                                                effectStack = effectStack - entry.id
                                                effectSettings = effectSettings - entry.id
                                                effectParameterValues = effectParameterValues - entry.id
                                            }, enabled = effectBusyId != entry.id) { Text("Delete") }
                                        } else {
                                            Button(onClick = {
                                                effectBusyId = entry.id
                                                effectDownloadProgress = effectDownloadProgress + (entry.id to 0f)
                                                effectScope.launch {
                                                    try {
                                                        effectStore.download(entry) { value ->
                                                            Handler(Looper.getMainLooper()).post { effectDownloadProgress = effectDownloadProgress + (entry.id to value) }
                                                        }
                                                        installedEffectIds = effectStore.installedIds()
                                                        val settings = effectStore.readSettings(entry.id)
                                                        effectSettings = effectSettings + (entry.id to settings)
                                                        effectParameterValues = effectParameterValues + (entry.id to settings.parameters.associate { it.id to it.default })
                                                        effectCatalogError = null
                                                    } catch (error: Exception) {
                                                        effectCatalogError = "${entry.name}: ${error.message ?: "download failed"}"
                                                    } finally { effectBusyId = null }
                                                }
                                            }, enabled = effectBusyId == null) { Text(if (effectBusyId == entry.id) "Downloading…" else "Download") }
                                        }
                                    }
                                    if (effectBusyId == entry.id) LinearProgressIndicator(progress = { effectDownloadProgress[entry.id] ?: 0f }, modifier = Modifier.fillMaxWidth())
                                    if (entry.id in installedEffectIds) Text(when { activeClip == null -> "Downloaded and ready offline · add a video to apply"; entry.id in effectStack -> "Applied to preview and export"; else -> "Downloaded and ready offline · tap Apply to video" }, color = if (entry.id in effectStack && activeClip != null) Color(0xFF8AD9C8) else Color(0xFFB9BBC4), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if (effectStack.isNotEmpty()) {
                            Text("Applied effect stack", color = Color.White, fontWeight = FontWeight.SemiBold)
                            effectStack.forEachIndexed { index, id ->
                                val settings = effectSettings[id]
                                Surface(color = Color(0xFF20232B), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(settings?.name ?: id, color = Color.White, modifier = Modifier.weight(1f))
                                            TextButton(onClick = { if (index > 0) effectStack = effectStack.toMutableList().also { val v = it.removeAt(index); it.add(index - 1, v) } }, enabled = index > 0) { Text("↑") }
                                            TextButton(onClick = { if (index < effectStack.lastIndex) effectStack = effectStack.toMutableList().also { val v = it.removeAt(index); it.add(index + 1, v) } }, enabled = index < effectStack.lastIndex) { Text("↓") }
                                            TextButton(onClick = { effectStack = effectStack - id }) { Text("Remove") }
                                        }
                                        settings?.parameters?.filterNot { it.hidden }?.forEach { parameter ->
                                            val value = effectParameterValues[id]?.get(parameter.id) ?: parameter.default
                                            Text("${parameter.label} · ${"%.2f".format(value)}", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelMedium)
                                            Slider(value = value, onValueChange = { v -> effectParameterValues = effectParameterValues + (id to ((effectParameterValues[id] ?: emptyMap()) + (parameter.id to v))) }, valueRange = parameter.min..parameter.max)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    "Split" -> {
                        Text("Edit clip", color = Color.White, fontWeight = FontWeight.SemiBold)
                        activeClip?.let { clip ->
                            val segmentEnd = clip.endMs.takeIf { it > clip.startMs } ?: durationMs
                            Text("Selected segment: ${formatTime(clip.startMs)}–${formatTime(segmentEnd)}  ·  ${formatTime((segmentEnd - clip.startMs).coerceAtLeast(0L))}", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.bodySmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { saveClipRange(positionMs, endMs.takeIf { it > positionMs } ?: durationMs) }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Text("Set start") }
                            OutlinedButton(onClick = { saveClipRange(startMs, positionMs) }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Text("Set end") }
                            OutlinedButton(onClick = { splitAtPlayhead() }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Icon(Icons.Default.ContentCut, null); Text("Split") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { saveClipRange(0L, durationMs) }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Text("Reset trim") }
                            OutlinedButton(onClick = { if (activeClip != null) { rememberEdit(); clips = clips.toMutableList().also { it.add(selected + 1, activeClip.copy()) } } }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Icon(Icons.Default.ContentCopy, null); Text("Duplicate") }
                        }
                    }
                    else -> {
                        Text("Edit your video", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Select a clip in the timeline and choose an editing tool from the bar.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (exporting) {
                    LinearProgressIndicator(progress = { exportProgress }, modifier = Modifier.fillMaxWidth(), color = Color(0xFF35D8C4))
                    Text("Exporting video… ${(exportProgress * 100).toInt()}%", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelSmall)
                }
            }

            // Multi-clip timeline.
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF101116)).padding(top = 14.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Timeline", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.weight(1f))
                    Text("${clips.size} clips", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                    IconButton(onClick = { videoPicker.launch(arrayOf("video/*")) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Add, "Add clips", tint = Color(0xFF35D8C4))
                    }
                }
                if (clips.isEmpty()) {
                    Text("＋  Add a video to begin", color = Color(0xFF9295A1), modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
                } else {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        clips.forEachIndexed { index, clip ->
                            Surface(
                                onClick = { loadClip(index) },
                                modifier = Modifier
                                    .graphicsLayer { translationX = if (draggingClipIndex == index) timelineDragOffset else 0f }
                                    .pointerInput(index, clips, selected) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                draggingClipIndex = index
                                                timelineDragOffset = 0f
                                            },
                                            onDragEnd = {
                                                val step = (timelineDragOffset / (121.dp.toPx())).roundToInt()
                                                timelineDragOffset = 0f
                                                draggingClipIndex = -1
                                                if (step != 0) moveClip(index, (index + step).coerceIn(clips.indices))
                                            },
                                            onDragCancel = {
                                                timelineDragOffset = 0f
                                                draggingClipIndex = -1
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                timelineDragOffset += amount.x
                                            }
                                        )
                                    },
                                color = if (index == selected) Color(0xFF173B38) else Color(0xFF24262E),
                                shape = RoundedCornerShape(5.dp),
                                border = if (index == selected) androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFF42E5CF)) else androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF343742))
                            ) {
                                Column(Modifier.width(116.dp).height(82.dp).padding(7.dp), verticalArrangement = Arrangement.SpaceBetween) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Movie, null, tint = Color(0xFFB9BBC4), modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Clip ${index + 1}", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                    }
                                    Text(formatTime(clip.length().takeIf { it > 0 } ?: 0L), color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelSmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                                        IconButton(onClick = { moveClip(index, index - 1) }, enabled = index > 0, modifier = Modifier.size(22.dp)) {
                                            Icon(Icons.Default.ChevronLeft, "Move earlier", tint = Color.White, modifier = Modifier.size(17.dp))
                                        }
                                        IconButton(onClick = { moveClip(index, index + 1) }, enabled = index < clips.lastIndex, modifier = Modifier.size(22.dp)) {
                                            Icon(Icons.Default.ChevronRight, "Move later", tint = Color.White, modifier = Modifier.size(17.dp))
                                        }
                                        IconButton(onClick = {
                                            rememberEdit()
                                            clips = clips.toMutableList().also { it.removeAt(index) }
                                            if (clips.isEmpty()) { selected = 0; player.clearMediaItems() }
                                            else loadClip((if (index < selected) selected - 1 else selected).coerceAtMost(clips.lastIndex))
                                        }, modifier = Modifier.size(22.dp)) {
                                            Icon(Icons.Default.Delete, "Delete clip", tint = Color(0xFFFF8A80), modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                // Timeline ruler keeps clip positions readable while the tracks scroll horizontally.
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 3.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("TIME", color = Color(0xFF777B88), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(48.dp))
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.SpaceBetween) {
                        (0..10).forEach { tick ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(if (durationMs > 0L) formatTime(durationMs * tick / 10L) else "—", color = Color(0xFF777B88), style = MaterialTheme.typography.labelSmall)
                                Box(Modifier.width(1.dp).height(5.dp).background(Color(0xFF555965)))
                            }
                        }
                    }
                }
                // Stacked editing tracks for video, text, overlays and audio.
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("TIMELINE", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            if (lastSplitNotice != null) Text(lastSplitNotice!!, color = Color(0xFFFFD166), style = MaterialTheme.typography.labelSmall)
                        }
                        Text("${clips.size} clips", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall)
                    }
                    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).background(Color(0xFF12141B), RoundedCornerShape(7.dp)).border(1.dp, Color(0xFF242731), RoundedCornerShape(7.dp)).padding(horizontal = 7.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("VIDEO", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(48.dp))
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            clips.forEachIndexed { index, clip ->
                                val splitFromPrevious = index > 0 && clips[index - 1].uri == clip.uri && clips[index - 1].endMs == clip.startMs
                                val splitToNext = index < clips.lastIndex && clips[index + 1].uri == clip.uri && clip.endMs == clips[index + 1].startMs
                                TimelineClipCard(clip = clip, index = index, selected = index == selected, splitFromPrevious = splitFromPrevious, splitToNext = splitToNext, onClick = { loadClip(index) })
                            }
                        }
                    }
                    if (overlayText.isNotBlank() && durationMs > 0L) {
                        TimedOverlayTrack("TEXT", textTiming ?: com.framevideoeditor.domain.TimelineRange(startMs, endMs.takeIf { it > startMs } ?: durationMs), durationMs, activeTool == "Text", { activeTool = "Text" }, { rememberEdit(); textTiming = it })
                    }
                    captions.forEachIndexed { index, cue ->
                        if (durationMs > 0L) TimedOverlayTrack("CAPTION ${index + 1}", com.framevideoeditor.domain.TimelineRange(cue.startMs, cue.endMs), durationMs, activeTool == "Captions", { activeTool = "Captions" }, { range ->
                            rememberEdit()
                            captions = captions.toMutableList().also { it[index] = cue.copy(startMs = range.startMs, endMs = range.endMs) }
                        })
                    }
                    stickerUris.forEachIndexed { index, _ ->
                        if (durationMs > 0L) TimedOverlayTrack("IMAGE ${index + 1}", stickerTimings.getOrNull(index) ?: com.framevideoeditor.domain.TimelineRange(startMs, endMs.takeIf { it > startMs } ?: durationMs), durationMs, activeTool == "Stickers" && selectedStickerIndex == index, { selectedStickerIndex = index; activeTool = "Stickers" }, { range ->
                            rememberEdit()
                            stickerTimings = stickerTimings.toMutableList().also { while (it.size <= index) it.add(com.framevideoeditor.domain.TimelineRange(startMs, durationMs)); it[index] = range }
                        })
                    }
                    if (nullCreated) {
                        Surface(onClick = { activeTool = "3D/Null" }, color = Color(0xFF273042), shape = RoundedCornerShape(5.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(horizontal = 9.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("NULL 1", color = Color(0xFFB9D5FF), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(52.dp))
                                Text("Controls ${listOfNotNull(if (nullGroups.video) "Video" else null, if (nullGroups.text) "Text" else null).plus(nullGroups.stickerIndices.map { "Image ${it + 1}" }).joinToString().ifBlank { "no grouped layers" }}", color = Color(0xFFB9D5FF), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("AUDIO", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(48.dp))
                        Surface(onClick = { activeTool = "Audio" }, color = if (musicUri != null) Color(0xFF214A3A) else Color(0xFF202B27), shape = RoundedCornerShape(4.dp)) {
                            Text(if (musicUri != null) "♫  Background music" else "+ Add audio", color = Color(0xFF9BE7B8), style = MaterialTheme.typography.labelSmall, modifier = Modifier.widthIn(min = 104.dp).padding(horizontal = 8.dp, vertical = 7.dp))
                        }
                    }
                }
                if (activeClip != null && durationMs > 0) {
                    TimelineScrubber(
                        durationMs = durationMs,
                        positionMs = positionMs,
                        range = com.framevideoeditor.domain.TimelineRange(startMs, endMs.takeIf { it > startMs } ?: durationMs),
                        onDragStart = { player.pause() },
                        onPositionChange = { positionMs = it; player.seekTo(it) },
                        onRangeChange = { saveClipRange(it.startMs, it.endMs, seekToStart = false) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)
                    )
                }
                Slider(
                    value = if (durationMs > 0) positionMs.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f,
                    onValueChange = { positionMs = it.toLong(); player.seekTo(positionMs) },
                    valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                    enabled = activeClip != null && durationMs > 0,
                    modifier = Modifier.padding(horizontal = 10.dp).height(28.dp),
                    colors = SliderDefaults.colors(thumbColor = Color(0xFF35D8C4), activeTrackColor = Color(0xFF35D8C4))
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatTime(positionMs), color = Color(0xFF35D8C4), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Text("TOTAL  ${formatTime(durationMs)}", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelSmall)
                }
            }


            }
        }
    }
}

private fun applyTextEffect(source: String, mode: String, timeMs: Long, durationMs: Long): String {
    if (source.isEmpty()) return ""
    val progress = (timeMs.toFloat() / durationMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    return when (mode) {
        "Count Up" -> (timeMs.coerceAtLeast(0L) / 1000L).toString()
        "Count Down" -> ((durationMs - timeMs).coerceAtLeast(0L) / 1000L).toString()
        "Drawing Progress" -> source.take((source.length * progress).roundToInt()).let { if (progress < 1f) "$it▏" else it }
        "Text Progress" -> source.take((source.length * progress).roundToInt().coerceAtLeast(1)) + if (progress < 1f) "…" else ""
        "Text Transform" -> if ((timeMs / 500L) % 2L == 0L) source.uppercase() else source.lowercase()
        "Text Randomizer" -> {
            val visible = (source.length * progress).roundToInt()
            val glyphs = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
            source.mapIndexed { index, char ->
                if (index < visible || char.isWhitespace()) char
                else glyphs[((index * 31 + timeMs / 80L).toInt().absoluteValue) % glyphs.length]
            }.joinToString("")
        }
        "Text Spacing" -> source.toList().joinToString(" ")
        "Timecode" -> {
            val totalFrames = (timeMs.coerceAtLeast(0L) * 30L / 1000L)
            val frames = (totalFrames % 30L).toString().padStart(2, '0')
            val seconds = (timeMs.coerceAtLeast(0L) / 1000L) % 60L
            val minutes = (timeMs.coerceAtLeast(0L) / 60_000L) % 60L
            val hours = timeMs.coerceAtLeast(0L) / 3_600_000L
            "%02d:%02d:%02d:%s".format(hours, minutes, seconds, frames)
        }
        else -> source
    }
}

private fun formatTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000L
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
