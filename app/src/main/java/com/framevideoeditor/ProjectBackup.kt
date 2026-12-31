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
    val root = JSONObject(data.toString("UTF-8"))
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
                file.parentFile == stock.canonicalFile && file.name in setOf(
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
    require(snapshot.clips.all { it.startMs >= 0 && it.endMs >= it.startMs && it.speed > 0f })
    return root.getString("name") to snapshot
}
