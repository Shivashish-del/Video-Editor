package com.framevideoeditor

import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Filter
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock

private val thumbnailLock = kotlinx.coroutines.sync.Mutex()
private val thumbnails = object : android.util.LruCache<Pair<Uri,Long>,ImageBitmap>(6*1024*1024) {
    override fun sizeOf(key: Pair<Uri,Long>, value: ImageBitmap) = value.width*value.height*4
}

@Composable
internal fun rememberClipFrame(uri: Uri?, timeMs: Long): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    return key(uri, timeMs) {
        val image by produceState<ImageBitmap?>(null) {
            if (uri == null) return@produceState
            value = withContext(Dispatchers.IO) {
                thumbnailLock.withLock {
                    val key = uri to timeMs
                    thumbnails.get(key)?.let { return@withLock it }
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, uri)
                        val timeUs = timeMs * 1_000
                        val option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                        if (Build.VERSION.SDK_INT >= 27) retriever.getScaledFrameAtTime(timeUs, option, 256, 256)?.asImageBitmap()
                        else retriever.getFrameAtTime(timeUs, option)?.let { frame ->
                            val small = android.graphics.Bitmap.createScaledBitmap(frame,256,256,true)
                            if (frame !== small) frame.recycle()
                            small.asImageBitmap()
                        }
                    } catch (_: Exception) {
                        null
                    } finally {
                        runCatching { retriever.release() }
                    }?.also { thumbnails.put(key,it) }
                }
            }
        }
        image
    }
}

@Composable
internal fun FilterGallery(clip: Clip?, selected: VideoFilter, onSelect: (VideoFilter) -> Unit) {
    val frame = rememberClipFrame(clip?.uri, clip?.let { it.startMs + it.length() / 4 } ?: 0L)
    GalleryGrid(VideoFilter.entries) { filter, modifier ->
        val tint = remember(filter) {
            val (r, g, b) = listOf(filter.red, filter.green, filter.blue)
            ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
                r[0], r[1], r[2], 0f, r[3] * 255f,
                g[0], g[1], g[2], 0f, g[3] * 255f,
                b[0], b[1], b[2], 0f, b[3] * 255f,
                0f, 0f, 0f, 1f, 0f
            )))
        }
        GalleryCard(filter.label, frame, selected == filter, modifier, tint = tint) { onSelect(filter) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> GalleryGrid(items: List<T>, item: @Composable (T, Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 280.dp) 2 else 3
        val gap = 8.dp
        val cardWidth = (maxWidth - gap * (columns - 1)) / columns
        FlowRow(maxItemsInEachRow = columns, horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap)) {
            items.forEach { item(it, Modifier.width(cardWidth)) }
        }
    }
}

@Composable
internal fun GalleryCard(label: String, frame: ImageBitmap?, active: Boolean, modifier: Modifier = Modifier,
                         value: String? = null, tint: ColorFilter? = null, preview: (@Composable () -> Unit)? = null,
                         labelLines: Int = if (preview == null) 1 else 2, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(12.dp),
        color = if (active) Color(0xFF173639) else colors.surfaceVariant,
        border = BorderStroke(if (active) 2.dp else 1.dp, if (active) colors.primary else colors.outlineVariant)) {
        Column {
            Box(Modifier.fillMaxWidth().height(66.dp).background(colors.surface), contentAlignment = Alignment.Center) {
                if (preview != null) preview()
                else if (frame == null) Icon(Icons.Default.Filter, null, tint = colors.onSurfaceVariant)
                else Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = tint)
                if (active) Icon(Icons.Default.CheckCircle, "Selected", tint = colors.primary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(18.dp))
                if (value != null) Text(value, color = Color.White, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color(0xB90B1014), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 2.dp))
            }
            Text(label, Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                color = if (active) colors.primary else Color.White,
                style = MaterialTheme.typography.labelMedium, minLines = labelLines, maxLines = labelLines,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}
