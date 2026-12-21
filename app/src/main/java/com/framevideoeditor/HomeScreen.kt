package com.framevideoeditor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorRoot() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { ProjectStore(context) }
    var projects by remember { mutableStateOf(store.list()) }
    var open by remember { mutableStateOf(false) }
    if (open) {
        Column {
            SmallTopAppBar(title = { Text("Editor") }, navigationIcon = { IconButton(onClick = { open = false }) { Icon(Icons.Default.ArrowBack, "Back") } })
            Box(Modifier.weight(1f)) { FrameEditorScreen() }
        }
    } else {
        Scaffold(topBar = { TopAppBar(title = { Text("Your projects") }) }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                Button(onClick = { store.create(); projects = store.list(); open = true }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("New project")
                }
                Spacer(Modifier.height(20.dp))
                Text("Recent projects", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(projects, key = { it.id }) { p ->
                        ElevatedCard(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Movie, null, modifier = Modifier.size(42.dp))
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                                    Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(p.updatedAt)))
                                }
                                IconButton(onClick = { store.duplicate(p.id); projects = store.list() }) { Icon(Icons.Default.ContentCopy, "Duplicate") }
                                IconButton(onClick = { store.delete(p.id); projects = store.list() }) { Icon(Icons.Default.Delete, "Delete") }
                            }
                        }
                    }
                }
                if (projects.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Create a project to start editing") }
            }
        }
    }
}