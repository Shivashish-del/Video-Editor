package com.framevideoeditor

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class AudioTrackItem(
    val uri: Uri,
    val name: String,
    val duration: Long,
    val id: String = UUID.randomUUID().toString(),
    val start: Long = 0,
    val from: Long = 0,
    val until: Long = duration,
    val gain: Float = 1f,
    val muted: Boolean = false,
    val fadeIn: Long = 0,
    val fadeOut: Long = 0,
    val loop: Boolean = false,
    val sourceClipId: String? = null
) {
    val length get() = until - from
    fun end(total: Long) = if (loop) total else minOf(total, start + length)
    fun level(localMs: Long, total: Long): Float {
        val remaining = end(total) - start - localMs
        if (muted || localMs < 0 || remaining <= 0) return 0f
        val enter = if (fadeIn > 0) minOf(1f, localMs.toFloat() / fadeIn) else 1f
        val exit = if (fadeOut > 0) minOf(1f, remaining.toFloat() / fadeOut) else 1f
        return gain * enter * exit
    }
    fun cut(time: Long): List<AudioTrackItem> {
        require(!loop && time > start && time < start + length)
        val middle = from + time - start
        return listOf(copy(until = middle, fadeOut = 0, fadeIn = minOf(fadeIn,time-start)),
            copy(id = UUID.randomUUID().toString(), start = time, from = middle,
                fadeIn = 0, fadeOut = minOf(fadeOut,until-middle)))
    }
    fun json() = JSONObject().put("id",id).put("name",name).put("uri",uri.toString())
        .put("duration",duration).put("start",start).put("from",from).put("until",until)
        .put("gain",gain.toDouble()).put("muted",muted).put("fadeIn",fadeIn)
        .put("fadeOut",fadeOut).put("loop",loop).put("sourceClipId",sourceClipId)
}

internal fun JSONObject.readAudioTracks(): List<AudioTrackItem> {
    val array = optJSONArray("audioTracks") ?: JSONArray()
    return List(array.length()) { index ->
        val o = array.getJSONObject(index)
        val item = AudioTrackItem(Uri.parse(o.getString("uri")), o.getString("name"), o.getLong("duration"),
            o.getString("id"),o.getLong("start"),o.getLong("from"),o.getLong("until"),
            o.optDouble("gain",1.0).toFloat().coerceIn(0f,1f),o.optBoolean("muted"),
            o.optLong("fadeIn"),o.optLong("fadeOut"),o.optBoolean("loop"),o.optString("sourceClipId").takeIf { it.isNotBlank() })
        require(item.start in 0L..(Long.MAX_VALUE/2000) && item.duration in 0L..(Long.MAX_VALUE/2000))
        require(item.from >= 0 && item.until <= item.duration && item.gain.isFinite())
        require(if (item.loop) item.start == 0L && item.from == 0L && item.until == item.duration else item.length > 0)
        item
    }.also { require(it.distinctBy { track -> track.id }.size == it.size) }
}

internal fun EditorSnapshot.soundtracks() = audioTracks.ifEmpty {
    listOfNotNull(musicUri?.let { AudioTrackItem(it, "Background music", 0, id = "legacy", loop = true) })
}

internal fun Context.readAudioTrack(uri: Uri): AudioTrackItem {
    val name = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "Audio"
    val reader = MediaMetadataRetriever()
    try {
        reader.setDataSource(this, uri)
        require(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes")
        val ms = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        require(ms > 0)
        return AudioTrackItem(uri,name,ms)
    } finally { runCatching { reader.release() } }
}
