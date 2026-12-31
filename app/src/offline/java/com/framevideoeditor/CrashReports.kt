package com.framevideoeditor

// Firebase is omitted entirely in builds without the publisher configuration.
internal object CrashReports {
    val available = false
    fun enabled() = false
    fun setEnabled(enabled: Boolean) = check(!enabled)
}
