package com.framevideoeditor

import android.net.ConnectivityManager
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.ads.mediation.admob.AdMobAdapter
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val LocalRewardedAds = compositionLocalOf<RewardedAds> { error("Ad controller unavailable") }

internal class RewardedAds(private val activity: ComponentActivity) {
    private val consent = UserMessagingPlatform.getConsentInformation(activity)
    private var updatingConsent = false
    private var consentUpdated = false
    private val consentWaiters = mutableListOf<(Boolean) -> Unit>()
    private var request: RewardCallback? = null
    private var closed = false
    private var sdkInitialized = false
    private var privacyFormOpen = false
    private val sdkWaiters = mutableListOf<(Boolean) -> Unit>()
    private val preloads = RewardedPreloads<RewardedAd>(SystemClock::elapsedRealtime)
    var busy by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var needsPrivacyOptions by mutableStateOf(false)
        private set

    fun refreshConsent(afterUpdate: (Boolean) -> Unit = {}) {
        if (closed) return
        if (consentUpdated) {
            afterUpdate(true)
            return
        }
        consentWaiters += afterUpdate
        if (updatingConsent) return
        updatingConsent = true
        try {
            consent.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(),
                { finishConsentUpdate(true) }, { finishConsentUpdate(false) })
        } catch (_: RuntimeException) {
            finishConsentUpdate(false)
        }
    }

    private fun finishConsentUpdate(succeeded: Boolean) {
        if (closed) return
        consentUpdated = succeeded
        updatingConsent = false
        updatePrivacyOptions()
        val callbacks = consentWaiters.toList()
        consentWaiters.clear()
        callbacks.forEach { it(succeeded) }
    }

    private fun updatePrivacyOptions() {
        needsPrivacyOptions = consent.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    fun showPrivacyOptions(onError: () -> Unit) {
        if (closed || busy || privacyFormOpen || !needsPrivacyOptions) return
        privacyFormOpen = true
        preloads.clear()
        try {
            UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
                if (closed) return@showPrivacyOptionsForm
                privacyFormOpen = false
                updatePrivacyOptions()
                if (error != null) onError()
            }
        } catch (_: RuntimeException) {
            privacyFormOpen = false
            onError()
        }
    }

    // Missing connectivity is a no-fill only when there is no usable cached ad.
    // Let the SDK decide on networks with uncertain validation or captive portals.
    private fun offlineWithoutAd(placement: RewardPlacement): Boolean {
        if (preloads.hasReady(placement)) return false
        val manager = activity.getSystemService(ConnectivityManager::class.java) ?: return false
        return try {
            manager.activeNetwork == null
        } catch (_: SecurityException) {
            false
        }
    }

    fun watch(placement: RewardPlacement, onResult: (RewardResult) -> Unit) {
        if (closed || busy) return
        if (privacyFormOpen || offlineWithoutAd(placement)) {
            onResult(RewardResult.Unavailable)
            return
        }
        val attempt = RewardCallback()
        request = attempt
        busy = true
        loading = true
        fun finish(unavailable: Boolean = false) {
            if (closed || request !== attempt) return
            val result = attempt.finish(unavailable) ?: return
            request = null
            busy = false
            loading = false
            onResult(result)
        }

        refreshConsent { updated ->
            if (closed || request !== attempt) return@refreshConsent
            if (!updated && !consent.canRequestAds()) {
                finish(unavailable = true)
                return@refreshConsent
            }
            if (consent.consentStatus == ConsentInformation.ConsentStatus.REQUIRED) preloads.clear()
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                if (closed || request !== attempt) return@loadAndShowConsentFormIfRequired
                updatePrivacyOptions()
                if (!consent.canRequestAds()) {
                    finish(unavailable = true)
                    return@loadAndShowConsentFormIfRequired
                }
                // A missing SDK response must not indefinitely block an editing action.
                activity.lifecycleScope.launch {
                    delay(15_000)
                    if (closed || request !== attempt || !loading) return@launch
                    android.util.Log.w("LightCutAds", "Rewarded load timed out: ${placement.name}")
                    finish(unavailable = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                    preloads.clear()
                }
                preloads.warm(placement, { loadAd(placement, it) }) ready@{ ready ->
                    if (closed || request !== attempt) return@ready
                    if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        finish()
                        return@ready
                    }
                    if (!ready) {
                        finish(unavailable = true)
                        return@ready
                    }
                    val ad = preloads.take(placement)
                    if (ad == null) {
                        finish(unavailable = true)
                        return@ready
                    }
                    loading = false
                    ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                        override fun onAdDismissedFullScreenContent() = finish()
                        override fun onAdFailedToShowFullScreenContent(error: AdError) {
                            android.util.Log.w("LightCutAds", "Rewarded show failed (${placement.name}): ${error.domain}/${error.code} ${error.message}")
                            finish(unavailable = true)
                        }
                    }
                    try {
                        ad.show(activity) { if (request === attempt) attempt.earned() }
                    } catch (_: RuntimeException) {
                        finish(unavailable = true)
                    }
                }
            }
        }
    }

    // Invoked while the user reads the confirmation. It never displays an ad or a consent form.
    fun preload(placement: RewardPlacement, ready: (Boolean) -> Unit = {}) {
        if (closed || offlineWithoutAd(placement)) {
            ready(false)
            return
        }
        refreshConsent {
            if (closed || privacyFormOpen || !consent.canRequestAds() ||
                consent.consentStatus == ConsentInformation.ConsentStatus.REQUIRED
            ) {
                ready(false)
            } else {
                preloads.warm(placement, { loadAd(placement, it) }, ready)
            }
        }
    }

    private fun loadAd(placement: RewardPlacement, onLoaded: (RewardedAd?) -> Unit) {
        initializeSdk { initialized ->
            if (closed || privacyFormOpen || !initialized || !consent.canRequestAds()) {
                onLoaded(null)
                return@initializeSdk
            }
            try {
                val extras = android.os.Bundle().apply { putString("npa", "1") }
                val adRequest = AdRequest.Builder().addNetworkExtrasBundle(AdMobAdapter::class.java, extras).build()
                RewardedAd.load(activity.applicationContext, adUnit(placement), adRequest, object : RewardedAdLoadCallback() {
                    override fun onAdFailedToLoad(error: LoadAdError) {
                        android.util.Log.w("LightCutAds", "Rewarded load failed (${placement.name}): ${error.domain}/${error.code} ${error.message}")
                        onLoaded(null)
                    }
                    override fun onAdLoaded(ad: RewardedAd) = onLoaded(ad)
                })
            } catch (_: RuntimeException) {
                onLoaded(null)
            }
        }
    }

    private fun initializeSdk(ready: (Boolean) -> Unit) {
        if (sdkInitialized) {
            ready(true)
            return
        }
        sdkWaiters += ready
        if (sdkWaiters.size > 1) return
        try {
            MobileAds.setRequestConfiguration(RequestConfiguration.Builder()
                .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_G).build())
        } catch (_: RuntimeException) {
            finishInitialization(false)
            return
        }
        activity.lifecycleScope.launch(Dispatchers.IO) {
            try {
                MobileAds.initialize(activity.applicationContext) {
                    activity.runOnUiThread { finishInitialization(true) }
                }
            } catch (_: RuntimeException) {
                activity.runOnUiThread { finishInitialization(false) }
            }
        }
    }

    private fun finishInitialization(success: Boolean) {
        if (closed) return
        sdkInitialized = success
        val callbacks = sdkWaiters.toList()
        sdkWaiters.clear()
        callbacks.forEach { it(success) }
    }

    private fun adUnit(placement: RewardPlacement): String = activity.getString(when (placement) {
        RewardPlacement.Effects -> R.string.admob_rewarded_effects
        RewardPlacement.Export -> R.string.admob_rewarded_export
        RewardPlacement.Adjust -> R.string.admob_rewarded_adjust
    })

    fun cancelLoading() {
        if (!loading) return
        request = null
        loading = false
        busy = false
    }

    fun close() {
        closed = true
        request = null
        consentWaiters.clear()
        sdkWaiters.clear()
        preloads.clear()
        busy = false
        loading = false
    }
}
