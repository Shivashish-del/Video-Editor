package com.framevideoeditor

import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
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

internal val LocalRewardedAds = compositionLocalOf<RewardedAds> { error("Ad controller unavailable") }

internal class RewardedAds(private val activity: ComponentActivity) {
    private val consent = UserMessagingPlatform.getConsentInformation(activity)
    private var updatingConsent = false
    private var consentUpdated = false
    private val consentWaiters = mutableListOf<(Boolean) -> Unit>()
    private var request: RewardCallback? = null
    private var closed = false
    private var sdkInitialized = false
    private val main = Handler(Looper.getMainLooper())
    private var timeout: Runnable? = null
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
        consent.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(),
            { finishConsentUpdate(true) }, { finishConsentUpdate(false) })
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
        if (closed || busy || !needsPrivacyOptions) return
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
            if (closed) return@showPrivacyOptionsForm
            updatePrivacyOptions()
            if (error != null) onError()
        }
    }

    fun watch(placement: RewardPlacement, onResult: (RewardResult) -> Unit) {
        if (closed || busy) return
        val attempt = RewardCallback()
        request = attempt
        busy = true
        loading = true
        fun finish(unavailable: Boolean = false) {
            if (closed || request !== attempt) return
            val result = attempt.finish(unavailable) ?: return
            request = null
            clearTimeout()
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
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                if (closed || request !== attempt) return@loadAndShowConsentFormIfRequired
                updatePrivacyOptions()
                if (!consent.canRequestAds()) {
                    finish(unavailable = true)
                    return@loadAndShowConsentFormIfRequired
                }
                val deadline = Runnable { finish(unavailable = true) }
                timeout = deadline
                main.postDelayed(deadline, 30_000L)
                fun load() {
                    if (closed || request !== attempt) return
                    try {
                        val extras = android.os.Bundle().apply { putString("npa", "1") }
                        val adRequest = AdRequest.Builder().addNetworkExtrasBundle(AdMobAdapter::class.java, extras).build()
                        RewardedAd.load(activity, adUnit(placement), adRequest, object : RewardedAdLoadCallback() {
                            override fun onAdFailedToLoad(error: LoadAdError) = finish(unavailable = true)

                            override fun onAdLoaded(ad: RewardedAd) {
                                if (closed || request !== attempt) return
                                if (!activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                                    finish(unavailable = true)
                                    return
                                }
                                clearTimeout()
                                loading = false
                                ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                                    override fun onAdDismissedFullScreenContent() = finish()
                                    override fun onAdFailedToShowFullScreenContent(error: AdError) = finish(unavailable = true)
                                }
                                try {
                                    ad.show(activity) { if (request === attempt) attempt.earned() }
                                } catch (_: RuntimeException) {
                                    finish(unavailable = true)
                                }
                            }
                        })
                    } catch (_: RuntimeException) {
                        finish(unavailable = true)
                    }
                }
                try {
                    if (sdkInitialized) load()
                    else {
                        MobileAds.setRequestConfiguration(RequestConfiguration.Builder()
                            .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_G).build())
                        MobileAds.initialize(activity.applicationContext) {
                            activity.runOnUiThread {
                                sdkInitialized = true
                                load()
                            }
                        }
                    }
                } catch (_: RuntimeException) {
                    finish(unavailable = true)
                }
            }
        }
    }

    private fun adUnit(placement: RewardPlacement): String = activity.getString(when (placement) {
        RewardPlacement.Effects -> R.string.admob_rewarded_effects
        RewardPlacement.Export -> R.string.admob_rewarded_export
        RewardPlacement.Adjust -> R.string.admob_rewarded_adjust
    })

    private fun clearTimeout() {
        timeout?.let(main::removeCallbacks)
        timeout = null
    }

    fun cancelLoading() {
        if (!loading) return
        clearTimeout()
        request = null
        loading = false
        busy = false
    }

    fun close() {
        closed = true
        clearTimeout()
        request = null
        consentWaiters.clear()
        busy = false
        loading = false
    }
}
