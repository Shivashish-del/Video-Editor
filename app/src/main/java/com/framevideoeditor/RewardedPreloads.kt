package com.framevideoeditor

/** Main-thread cache. The SDK serves each loaded ad at most once. */
internal class RewardedPreloads<T : Any>(private val nowMillis: () -> Long) {
    private data class Loaded<T>(val ad: T, val at: Long)
    private val loaded = mutableMapOf<RewardPlacement, Loaded<T>>()
    private val loading = mutableMapOf<RewardPlacement, MutableList<(Boolean) -> Unit>>()

    fun warm(
        placement: RewardPlacement,
        load: ((T?) -> Unit) -> Unit,
        ready: (Boolean) -> Unit = {}
    ) {
        if (validAd(placement) != null) {
            ready(true)
            return
        }
        loading[placement]?.let { callbacks ->
            callbacks += ready
            return
        }
        val callbacks = mutableListOf(ready)
        loading[placement] = callbacks
        load { ad ->
            if (loading[placement] === callbacks) {
                loading.remove(placement)
                if (ad != null) loaded[placement] = Loaded(ad, nowMillis())
                callbacks.forEach { it(ad != null) }
            }
        }
    }

    fun hasReady(placement: RewardPlacement): Boolean = validAd(placement) != null

    fun take(placement: RewardPlacement): T? {
        val ad = validAd(placement)
        loaded.remove(placement)
        return ad
    }

    fun clear() {
        loaded.clear()
        val callbacks = loading.values.flatten()
        loading.clear()
        callbacks.forEach { it(false) }
    }

    private fun validAd(placement: RewardPlacement): T? {
        val cached = loaded[placement] ?: return null
        if (nowMillis() - cached.at < 55 * 60_000L) return cached.ad
        loaded.remove(placement)
        return null
    }
}
