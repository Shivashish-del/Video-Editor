package com.framevideoeditor

import androidx.compose.foundation.layout.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.launch
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.compose.foundation.Image
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorRoot() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { ProjectStore(context) }
    val rewardedAds = LocalRewardedAds.current
    var privacyError by remember { mutableStateOf(false) }
    var projects by remember { mutableStateOf(store.list()) }
    var projectId by rememberSaveable { mutableStateOf<String?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var settings by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<SavedProject?>(null) }
    var name by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var help by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingBackup by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<SavedProject?>(null) }
    fun notifyUser(message: String) = android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val item = projects.firstOrNull { it.id == pendingBackup }
        pendingBackup = null
        if (uri != null && item != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val edit = requireNotNull(store.readEdit(item.id))
                    require(edit.clips.isNotEmpty())
                    context.writeBackup(uri, item.name, edit)
                }
            }
            notifyUser(if (result.isSuccess) "Edits backed up. Keep the original media." else
                "Couldn’t back up edits. Check the project and available space.")
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val data = withContext(Dispatchers.IO) { runCatching { context.readBackup(uri) }.getOrNull() }
            if (data != null && runCatching { store.restoreCopy(data.first, data.second) }.isSuccess) {
                projects = store.list()
                tab = 0
                notifyUser("Restored as a new project.")
            } else notifyUser("Cannot restore this backup. Use a PulseSplice file under 8 MB with access to the original media.")
        }
    }
    fun closeProject() { projectId = null }
    val project = projects.firstOrNull { it.id == projectId }
    BackHandler(project != null) { closeProject() }
    LaunchedEffect(projectId) { if (projectId == null) projects = store.list() }
    if (project != null) {
        key(project.id) { FrameEditorScreen(project, store, onBack = ::closeProject) }
    } else {
        Scaffold(topBar = { TopAppBar(title = { Text(listOf(stringResource(R.string.app_name), "Templates", "Profile")[tab]) },
            actions = { IconButton(onClick = { settings = true }) { Icon(Icons.Default.Settings, "Settings") } }) },
            bottomBar = {
                NavigationBar {
                    listOf("Home" to Icons.Default.Home, "Templates" to Icons.Default.Dashboard, "Profile" to Icons.Default.Person).forEachIndexed { index, item ->
                        NavigationBarItem(selected = tab == index, onClick = { tab = index }, icon = { Icon(item.second, item.first) }, label = { Text(item.first) })
                    }
                }
            }) { padding ->
            if (tab != 0) {
                Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(if (tab == 1) "Template library is not connected yet." else "${projects.size} project entries stored on this device.")
                }
            } else {
            Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                Button(onClick = { projectId = store.create().id; projects = store.list() }, modifier = Modifier.fillMaxWidth().height(96.dp)) {
                    Icon(Icons.Default.Add, null, Modifier.size(30.dp)); Spacer(Modifier.width(12.dp))
                    Column { Text("New project", style = MaterialTheme.typography.titleLarge); Text("Create your next story", style = MaterialTheme.typography.bodySmall) }
                }
                Spacer(Modifier.height(20.dp))
                Text("Recent projects", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                LazyVerticalGrid(columns = GridCells.Adaptive(155.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(projects, key = { it.id }) { p ->
                        var menu by remember { mutableStateOf(false) }
                        ElevatedCard(onClick = { projectId = p.id }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().aspectRatio(1.4f)) {
                                    ProjectThumbnail(p, store)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(top = 10.dp)) {
                                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                                    Text(DateFormat.getDateInstance(DateFormat.SHORT).format(Date(p.updatedAt)), style = MaterialTheme.typography.labelSmall)
                                    if (p.durationMs > 0) Text(formatTime(p.durationMs), style = MaterialTheme.typography.labelSmall)
                                }
                                Box {
                                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Project options") }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; name = p.name; renaming = p })
                                        DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; store.duplicate(p.id); projects = store.list() })
                                        DropdownMenuItem(text = { Text("Back up edits") }, onClick = {
                                            menu = false
                                            pendingBackup = p.id
                                            saveBackup.launch("PulseSplice-${p.id.take(8)}.json")
                                        })
                                        if (store.hasPrevious(p.id)) DropdownMenuItem(text = { Text("Recover previous save") }, onClick = {
                                            menu = false
                                            runCatching { store.recover(p.id) }.onSuccess { projects = store.list() }
                                                .onFailure { notifyUser("Couldn’t recover the previous save.") }
                                        })
                                        DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; deleting = p })
                                    }
                                }
                                }
                            }
                        }
                    }
                }
                if (projects.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { TextButton(onClick = { help = "Quick start" }) { Text("First project? Open quick start") } }
            }
            }
        }
    }
    deleting?.let { item ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete ${item.name}?") },
            text = { Text("This removes the draft and its previous save. Original media and exported videos are kept.") },
            confirmButton = { TextButton(onClick = { store.delete(item.id); projects = store.list(); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
    help?.let { HelpPanel(it) { help = null } }
    if (settings) ModalBottomSheet(onDismissRequest = { settings = false }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Settings", style = MaterialTheme.typography.headlineSmall)
            listOf("Quick start", "Privacy policy", "Feedback").forEach { page ->
                TextButton(onClick = { settings = false; help = page }) { Text(page) }
            }
            DiagnosticsChoice()
            TextButton(onClick = {
                settings = false
                restore.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
            }) { Text("Restore backup") }
            Text("Backups contain edits and file references. Keep the original media accessible on this device.")
            Text("Storage · Drafts on this device")
            if (rewardedAds.needsPrivacyOptions) {
                TextButton(onClick = { rewardedAds.showPrivacyOptions { privacyError = true } }) {
                    Text("Ad privacy choices")
                }
            }
            if (privacyError) Text("Ad privacy choices couldn’t load. Try again.", color = MaterialTheme.colorScheme.error)
            Text("${stringResource(R.string.app_name)} · ${BuildConfig.VERSION_NAME}")
        }
    }
    renaming?.let { project ->
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Rename project") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Project name") }) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { store.rename(project.id, name); projects = store.list(); renaming = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } })
    }
}

private val thumbnailDispatcher = Dispatchers.IO.limitedParallelism(2)

@Composable
private fun ProjectThumbnail(project: SavedProject, store: ProjectStore) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val image by produceState<Bitmap?>(null, project.id, project.updatedAt) {
        value = withContext(thumbnailDispatcher) {
            val clip = store.readEdit(project.id)?.clips?.firstOrNull() ?: return@withContext null
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, clip.uri)
                val timeUs = clip.startMs * 1_000L
                if (Build.VERSION.SDK_INT >= 27) {
                    retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 228)
                } else {
                    val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toLongOrNull()
                    val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toLongOrNull()
                    if (width == null || height == null || width * height > 2_100_000) null
                    else retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { frame ->
                        Bitmap.createScaledBitmap(frame, 320, 228, true).also { if (it !== frame) frame.recycle() }
                    }
                }
            } catch (_: OutOfMemoryError) {
                null
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val thumbnail = image
        if (thumbnail == null) {
            Icon(Icons.Default.Movie, "Preview unavailable", modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
        } else {
            Image(thumbnail.asImageBitmap(), "Project preview", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
