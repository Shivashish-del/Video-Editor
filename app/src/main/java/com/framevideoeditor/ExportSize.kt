package com.framevideoeditor

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaMetadataRetriever
import java.io.File
import kotlin.math.roundToInt

internal data class ExportSize(val width: Int, val height: Int) {
    override fun toString() = "$width × $height"

    companion object {
        fun forCanvas(resolution: Int, aspect: Float): ExportSize {
            require(resolution > 0 && aspect.isFinite() && aspect > 0)
            // Keep the preset on the short edge, including rotated phone footage.
            val longEdge = (resolution * maxOf(aspect, 1f / aspect) / 2f).roundToInt() * 2
            return if (aspect < 1f) ExportSize(resolution, longEdge) else ExportSize(longEdge, resolution)
        }
    }

    fun accepts(encodedWidth: Int, encodedHeight: Int, rotation: Int): Boolean =
        if (rotation % 180 == 0) width == encodedWidth && height == encodedHeight
        else width == encodedHeight && height == encodedWidth

    fun verify(file: File) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(file.absolutePath)
            val w = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val h = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val rotation = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            check(w != null && h != null) { "Could not verify the exported resolution." }
            check(accepts(w, h, rotation)) {
                val actual = if (rotation % 180 == 0) ExportSize(w, h) else ExportSize(h, w)
                "Requested $this but the encoder produced $actual. Choose another codec or resolution."
            }
        } finally {
            reader.release()
        }
    }
}

internal fun videoEncoders(): List<MediaCodecInfo> =
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }

internal fun List<MediaCodecInfo>.supporting(size: ExportSize, mime: String): List<MediaCodecInfo> {
    // Media3 feeds portrait video to a landscape encoder and rotates it in the MP4.
    val width = maxOf(size.width, size.height)
    val height = minOf(size.width, size.height)
    return filter { info ->
        info.supportedTypes.any { it.equals(mime, ignoreCase = true) } && runCatching {
            val caps = info.getCapabilitiesForType(mime)
            MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface in caps.colorFormats &&
                caps.videoCapabilities?.isSizeSupported(width, height) == true
        }.getOrDefault(false)
    }
}

// Restrict alignment to the long edge. Never silently step down a resolution tier.
internal fun ExportSize.compatibleSize(supported: (ExportSize) -> Boolean): ExportSize? {
    if (supported(this)) return this
    val long = maxOf(width, height)
    val short = minOf(width, height)
    val tolerance = minOf(64, long / 50)
    val candidates = (2..tolerance step 2).flatMap { delta -> listOf(long + delta, long - delta) }
    for (edge in candidates) {
        if (edge < short) continue
        val candidate = if (height > width) ExportSize(short, edge) else ExportSize(edge, short)
        if (supported(candidate)) return candidate
    }
    return null
}
