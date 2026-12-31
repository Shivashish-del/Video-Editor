package com.framevideoeditor

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.media.MediaCodecInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.media3.common.MimeTypes
import java.util.Locale
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

internal enum class ExportPhase { Preparing, Encoding, Saving }

internal val exportResolutions = listOf(360, 480, 720, 1080, 1440, 2160)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ExportScreen(
    resolution: Int,
    aspect: Float,
    clipsReady: Boolean,
    sourceDurationMs: Long,
    exporting: Boolean,
    phase: ExportPhase,
    progress: Float?,
    error: String?,
    onCancel: () -> Unit,
    adBusy: Boolean,
    rewardRequired: Boolean,
    onDismiss: () -> Unit,
    onExport: (Int, Int, Int?, String, List<MediaCodecInfo>, ExportSize) -> Unit
) {
    var height by remember { mutableIntStateOf(resolution) }
    var bitrate by remember { mutableFloatStateOf(8f) }
    var fps by remember { mutableStateOf<Int?>(null) }
    var codec by remember { mutableStateOf(MimeTypes.VIDEO_H264) }
    val encoders by produceState<List<MediaCodecInfo>?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { videoEncoders() }.getOrDefault(emptyList()) }
    }
    val ideal = ExportSize.forCanvas(height, aspect)
    val size = remember(encoders, ideal, codec) {
        val devices = encoders
        if (devices == null) ideal else ideal.compatibleSize { devices.supporting(it, codec).isNotEmpty() } ?: ideal
    }
    val available = remember(encoders, size, codec) { encoders.orEmpty().supporting(size, codec) }
    val supportsHevc = encoders.orEmpty().any { MimeTypes.VIDEO_H265 in it.supportedTypes }
    val problem = when {
        !clipsReady -> "Waiting for clip duration. Check that the source is accessible."
        encoders == null -> "Checking encoder support…"
        available.isEmpty() -> {
            val format = if (codec == MimeTypes.VIDEO_H264) "H.264" else "HEVC"
            "This device cannot encode $size with $format. Choose a different codec or resolution."
        }
        else -> null
    }
    ModalBottomSheet(
        onDismissRequest = { if (!exporting) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        properties = ModalBottomSheetDefaults.properties(shouldDismissOnBackPress = !exporting && !adBusy)
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                exporting -> {
                    val title = when (phase) {
                        ExportPhase.Preparing -> "Preparing export"
                        ExportPhase.Encoding -> "Encoding video"
                        ExportPhase.Saving -> "Saving to gallery"
                    }
                    Text(title, style = MaterialTheme.typography.headlineSmall)
                    if (progress == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    else {
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        Text("${(progress * 100).toInt()}%")
                    }
                    if (phase != ExportPhase.Saving) TextButton(onClick = onCancel) { Text("Cancel export") }
                }
                else -> {
                    Text("Export settings", style = MaterialTheme.typography.headlineSmall)
                    Text("Resolution · $size")
                    if (size != ideal) Text("Adjusted to fit your encoder. The whole frame stays visible.",
                        style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        exportResolutions.forEach { value ->
                            FilterChip(selected = height == value, onClick = { height = value },
                                label = { Text(if (value == 2160) "4K" else "${value}p") })
                        }
                    }
                    Text("Target video bitrate · ${bitrate.toInt()} Mbps")
                    Slider(value = bitrate, onValueChange = { bitrate = it }, valueRange = 2f..40f, steps = 37)
                    Text("Frame rate limit")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(null, 24, 25, 30, 50, 60).forEach { value ->
                            FilterChip(selected = fps == value, onClick = { fps = value }, label = { Text(value?.let { "$it fps" } ?: "Source") })
                        }
                    }
                    Text("MP4 video codec")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = codec == MimeTypes.VIDEO_H264, onClick = { codec = MimeTypes.VIDEO_H264 }, label = { Text("H.264") })
                        FilterChip(selected = codec == MimeTypes.VIDEO_H265, onClick = { codec = MimeTypes.VIDEO_H265 }, enabled = supportsHevc, label = { Text("HEVC") })
                    }
                    if (sourceDurationMs > 0) {
                        val megabytes = bitrate * sourceDurationMs / 8_000.0
                        val estimate = String.format(Locale.getDefault(), "%.1f MB", megabytes)
                        Text("About $estimate for video", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    (problem ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(onClick = { onExport(height, bitrate.toInt() * 1_000_000, fps, codec, available, size) }, enabled = !adBusy && problem == null, modifier = Modifier.fillMaxWidth()) {
                        Text(if (rewardRequired) "Watch ad & export" else if (error == null) "Export" else "Try again")
                    }
                }
            }
        }
    }
}

// Completion follows the published URI, independent of the settings sheet's
// animation and window state as the encoder finishes.
@Composable
internal fun ExportConfirmation(savedVideo: Uri, onDone: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Video ready") },
        text = { Text("Saved to Movies/PulseSplice.") },
        confirmButton = {
            Button(onClick = {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "video/mp4"
                    putExtra(Intent.EXTRA_STREAM, savedVideo)
                    clipData = ClipData.newRawUri("Exported video", savedVideo)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Share video"))
            }) { Text("Share video") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Done") } }
    )
}
