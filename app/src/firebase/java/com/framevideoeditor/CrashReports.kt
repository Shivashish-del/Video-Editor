package com.framevideoeditor

import com.google.firebase.crashlytics.FirebaseCrashlytics

internal object CrashReports {
    val available = true
    private val sdk get() = FirebaseCrashlytics.getInstance()
    fun enabled() = sdk.isCrashlyticsCollectionEnabled
    fun setEnabled(enabled: Boolean) {
        sdk.setCrashlyticsCollectionEnabled(enabled)
        if (!enabled) sdk.deleteUnsentReports()
    }
}
