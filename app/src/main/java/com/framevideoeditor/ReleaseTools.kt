package com.framevideoeditor

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private const val support = "businesshikaru5@gmail.com"

@Composable
internal fun HelpPanel(page: String, close: () -> Unit) {
    val context = LocalContext.current
    var message by remember(page) { mutableStateOf("") }
    var error by remember(page) { mutableStateOf(false) }
    val feedback = page == "Feedback"
    AlertDialog(onDismissRequest = close, title = { Text(page) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (page) {
                "Privacy policy" -> Text(remember { context.assets.open("privacy.txt").bufferedReader().use { it.readText() } })
                "Feedback" -> {
                    Text("Email hikaru at $support. Your email app will open for review.")
                    OutlinedTextField(message, { message = it.take(2000) }, label = { Text("Feedback or bug report") },
                        placeholder = { Text("What happened? What did you expect?") }, minLines = 4)
                    Text("Includes PulseSplice ${BuildConfig.VERSION_NAME} and Android ${Build.VERSION.RELEASE}. No clips or logs are attached.")
                    if (error) Text("No email app found. Send your message to $support.", color = MaterialTheme.colorScheme.error)
                }
                else -> {
                    Text("1   Start a project", style = MaterialTheme.typography.titleMedium)
                    Text("Choose New project, then pick clips or try Stock. Use the timeline to move between shots.")
                    Text("2   Make an edit", style = MaterialTheme.typography.titleMedium)
                    Text("Select a clip to trim or split it. Open Adjust → Curves to change tones. Add points with a tap and drag to shape the curve.")
                    Text("3   Save and share", style = MaterialTheme.typography.titleMedium)
                    Text("Drafts save automatically. Keep the original files. Choose Export to save a video in Movies/PulseSplice.")
                    Text("Effects and Adjust each offer one rewarded unlock per project. Export offers one per video. If ads are unavailable, access is temporary.")
                    Text("From a project’s menu, back up its edits or recover the previous save as a new copy. Backups need the original media and permissions.")
                }
            }
        }
    }, confirmButton = {
        if (feedback) TextButton(enabled = message.isNotBlank(), onClick = {
            val uri = Uri.parse("mailto:$support?subject=PulseSplice%20feedback&body=" +
                Uri.encode("$message\n\nPulseSplice ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE}"))
            try { context.startActivity(Intent(Intent.ACTION_SENDTO, uri)) }
            catch (_: android.content.ActivityNotFoundException) { error = true }
        }) { Text("Open email") }
        else TextButton(onClick = close) { Text("Done") }
    }, dismissButton = { if (feedback) TextButton(onClick = close) { Text("Cancel") } })
}

@Composable
internal fun DiagnosticsChoice() {
    if (!CrashReports.available) return
    var enabled by remember { mutableStateOf(CrashReports.enabled()) }
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text("Share crash reports")
            Text("Send crash details, device information and installation identifiers to Firebase. Changes take full effect on restart.",
                style = MaterialTheme.typography.bodySmall)
        }
        Switch(enabled, { CrashReports.setEnabled(it); enabled = it })
    }
}
