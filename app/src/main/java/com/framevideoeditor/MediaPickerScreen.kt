package com.framevideoeditor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private data class StockItem(val uri: Uri, val name: String, val preview: String)

private fun stockItems(context: android.content.Context, imagesOnly: Boolean): List<StockItem> {
    val directory = File(context.filesDir, "frame-stock").apply { mkdirs() }
    val extension = if (imagesOnly) "jpg" else "mp4"
    return listOf("tidal-light" to "Tidal Light", "afterglow" to "Afterglow").mapNotNull { (slug, title) ->
        val filename = "$slug.$extension"
        val file = File(directory, filename)
        val ready = runCatching {
            if (!file.isFile) {
                val temp = File.createTempFile("stock-", ".part", directory)
                try {
                    context.assets.open("stock/$filename").use { input -> temp.outputStream().use { input.copyTo(it) } }
                    check(temp.renameTo(file))
                } finally {
                    temp.delete()
                }
            }
            file
        }.getOrNull() ?: return@mapNotNull null
        StockItem(Uri.fromFile(ready), title, "stock/$slug.jpg")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaPickerScreen(
    imagesOnly: Boolean,
    onDismiss: () -> Unit,
    single: Boolean = false,
    onAdd: (List<Uri>) -> Unit
) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val tabs = listOf("Recent", "Videos", "Photos", "Albums", "Stock")
    var tab by rememberSaveable { mutableIntStateOf(if (imagesOnly) 2 else 1) }
    var media by rememberSaveable { mutableStateOf(arrayListOf<Uri>()) }
    var selected by rememberSaveable { mutableStateOf(arrayListOf<Uri>()) }
    val mime = if (imagesOnly) "image/*" else "video/*"
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        media = ArrayList((media + files).distinct())
        selected = ArrayList((selected + files).distinct())
    }
    val singlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file != null) onAdd(listOf(file))
    }
    val stock by produceState<List<StockItem>?>(null, imagesOnly) {
        value = withContext(Dispatchers.IO) { stockItems(context, imagesOnly) }
    }
    val visible = when (tab) {
        0 -> media
        1 -> if (imagesOnly) emptyList() else media
        2 -> if (imagesOnly) media else emptyList()
        4 -> stock.orEmpty().map { it.uri }
        else -> emptyList()
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (imagesOnly) "Add image layers" else if (single) "Add video overlay" else "Import clips", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Close media picker") }
            }
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                tabs.forEachIndexed { index, title ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) })
                }
            }
            if (visible.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(if (imagesOnly) Icons.Default.Image else Icons.Default.VideoLibrary, null, Modifier.size(40.dp))
                        Text(when {
                            tab == 4 -> if (stock == null) "Loading stock media…" else "Stock media is unavailable."
                            tab == 1 && imagesOnly -> "Image layers use photos."
                            tab == 2 && !imagesOnly -> "Add photos from the Stickers tool."
                            tab == 3 -> "Browse device folders and albums."
                            else -> "Choose media from your device."
                        })
                    }
                }
            } else {
                LazyVerticalGrid(columns = GridCells.Adaptive(96.dp), modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(visible, key = { it.toString() }) { uri ->
                        val order = selected.indexOf(uri)
                        val sample = stock?.firstOrNull { it.uri == uri }
                        val bitmap by produceState<Bitmap?>(null, uri, sample) {
                            value = withContext(Dispatchers.IO) {
                                runCatching {
                                    if (sample != null) context.assets.open(sample.preview).use { BitmapFactory.decodeStream(it) }
                                    else if (Build.VERSION.SDK_INT >= 29) resolver.loadThumbnail(uri, Size(224, 224), null)
                                    else null
                                }.getOrNull()
                            }
                        }
                        Card(onClick = {
                            selected = ArrayList(if (order < 0) { if (single) listOf(uri) else selected + uri } else selected.filterNot { it == uri })
                        }) {
                            Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                                bitmap?.let { Image(it.asImageBitmap(), "Media preview", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                                    ?: Icon(if (imagesOnly) Icons.Default.Image else Icons.Default.Movie, "Media item")
                                if (sample != null) Surface(
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                ) {
                                    Text(sample.name, Modifier.padding(6.dp), style = MaterialTheme.typography.labelSmall)
                                }
                                if (order >= 0) Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                ) { Text("${order + 1}", Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                OutlinedButton(onClick = { if (single) singlePicker.launch(arrayOf(mime)) else picker.launch(arrayOf(mime)) }) { Text("Browse device") }
                Button(onClick = { onAdd(selected.toList()) }, enabled = selected.isNotEmpty()) { Text("Add (${selected.size})") }
            }
        }
    }
}
