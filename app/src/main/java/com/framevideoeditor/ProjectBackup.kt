package com.framevideoeditor

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

private const val limit = 8 * 1024 * 1024

internal fun Context.writeBackup(target: Uri, name: String, edit: EditorSnapshot) {
    val bytes = JSONObject().put("pulseSplice", 1).put("name", name)
        .put("snapshot", edit.toJson()).toString().toByteArray()
    require(bytes.size <= limit)
    requireNotNull(contentResolver.openOutputStream(target, "wt")).use { it.write(bytes) }
}

internal fun Context.readBackup(source: Uri): Pair<String, EditorSnapshot> {
    val data = ByteArrayOutputStream()
    requireNotNull(contentResolver.openInputStream(source)).use { stream ->
        val chunk = ByteArray(16384)
        while (true) {
            val n = stream.read(chunk)
            if (n < 0) break
            require(data.size() + n <= limit)
            data.write(chunk, 0, n)
        }
    }
    val text = data.toString("UTF-8")
    // Reject deeply nested input before Android's recursive JSON parser runs.
    var quoted = false
    var escape = false
    var depth = 0
    for (c in text) {
        when {
            escape -> escape = false
            quoted && c == '\\' -> escape = true
            c == '"' -> quoted = !quoted
            !quoted && (c == '[' || c == '{') -> { depth++; require(depth <= 26) }
            !quoted && (c == ']' || c == '}') -> { depth--; require(depth >= 0) }
        }
    }
    require(!quoted && depth == 0)
    val root = JSONObject(text)
    require(root.getInt("pulseSplice") == 1)
    val body = root.getJSONObject("snapshot")
    require(body.getJSONArray("clips").length() in 1..1000)
    val allowed = contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }.toSet()
    val stock = File(filesDir, "frame-stock")
    fun validateUri(raw: String) {
        if (raw.isBlank()) return
        val media = Uri.parse(raw)
        require(when (media.scheme) {
            "content" -> media in allowed
            "file" -> {
                val file = File(requireNotNull(media.path)).canonicalFile
                if (file.parentFile == File(filesDir,"extracted-audio").canonicalFile)
                    file.isFile && file.name.matches(Regex("[0-9a-f-]{36}[.]m4a"))
                else file.parentFile == stock.canonicalFile && file.name in setOf(
                    "tidal-light.mp4", "tidal-light.jpg", "afterglow.mp4", "afterglow.jpg") && file.isFile
            }
            else -> false
        })
    }
    fun validate(value: Any?, depth: Int) {
        require(depth <= 24)
        when (value) {
            is JSONObject -> for (key in value.keys()) {
                when (key) {
                    "uri", "musicUri", "backdrop" -> validateUri(value.getString(key))
                    "stickerUris" -> value.getJSONArray(key).let { items ->
                        repeat(items.length()) { validateUri(items.getString(it)) }
                    }
                    else -> validate(value.get(key), depth+1)
                }
            }
            is JSONArray -> repeat(value.length()) { validate(value.get(it), depth+1) }
            is Number -> require(value.toFloat().isFinite())
        }
    }
    validate(body,0)
    val snapshot = body.editorSnapshot()
    require(snapshot.exportResolution in exportResolutions)
    require(snapshot.clips.all { clip ->
        clip.startMs >= 0 && clip.endMs in clip.startMs..(Long.MAX_VALUE / 1_000_000L) &&
            clip.speed in .25f..4f && clip.speedPoints.all { it.progress in 0f..1f && it.speed in .25f..4f }
    })
    return root.getString("name") to snapshot
}
