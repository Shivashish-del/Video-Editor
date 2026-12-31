package com.framevideoeditor

import android.app.ActivityManager
import android.content.Context
import android.text.format.Formatter

internal fun Context.exportResourceWarning(durationUs: Long, bitrate: Int): String? {
    val status = ActivityManager.MemoryInfo()
    (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(status)
    if (status.lowMemory) return "Memory is low. Close other apps and try again."
    // The gallery copy and the temporary MP4 coexist until publication completes.
    val bytes = (durationUs.coerceAtLeast(0L) / 8_000_000.0 * (bitrate + 256_000) * 2.1).toLong()
    val required = bytes.coerceAtMost(Long.MAX_VALUE / 2) + 32L * 1024 * 1024
    val free = cacheDir.usableSpace
    return if (free in 1L until required)
        "Free up space or lower the bitrate. Estimated space needed is ${Formatter.formatFileSize(this, required)}. Available space is ${Formatter.formatFileSize(this, free)}."
    else null
}
