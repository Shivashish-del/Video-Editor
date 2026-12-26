package com.framevideoeditor

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Run on the I/O dispatcher. Only publish the video after all bytes are written. */
internal suspend fun publishExport(context: Context, source: File, onProgress: (Float) -> Unit): Uri {
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "PulseSplice_${System.currentTimeMillis()}.mp4")
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/PulseSplice")
        put(MediaStore.Video.Media.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val size = source.length()
    check(size > 0) { "The encoded video is empty." }
    val destination = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        ?: error("Could not create gallery file.")
    try {
        resolver.openOutputStream(destination)?.use { output ->
            source.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                var written = 0L
                var lastProgress = -1
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    written += count
                    val percent = (written.toDouble() * 100 / size).toInt().coerceIn(0, 100)
                    if (percent != lastProgress) {
                        lastProgress = percent
                        onProgress(percent / 100f)
                    }
                }
            }
        } ?: error("Could not open gallery output.")
        currentCoroutineContext().ensureActive()
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        check(resolver.update(destination, values, null, null) > 0) { "Could not publish the gallery video." }
        return destination
    } catch (error: Exception) {
        runCatching { resolver.delete(destination, null, null) }
        throw error
    }
}
