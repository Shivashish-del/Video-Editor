package com.framevideoeditor

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.UserMessagingPlatform
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/** Device smoke test for the real decoder, saved project format and export composition. */
@UnstableApi
class ReleaseSmokeRunner : Instrumentation() {
    private var probeAds = false

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        probeAds = arguments?.getString("admob_probe") == "true"
        start()
    }

    override fun onStart() {
        try {
            rewardedPlacements()
            smoke()
            if (probeAds) liveDemoAdLoads()
            finish(Activity.RESULT_OK, Bundle().apply { putString("stream", "\nLIGHTCUT_RELEASE_SMOKE_PASS\n") })
        } catch (error: Throwable) {
            finish(Activity.RESULT_CANCELED, Bundle().apply {
                putString("stream", "\nLIGHTCUT_RELEASE_SMOKE_FAILED\n${Log.getStackTraceString(error)}")
            })
        }
    }

    private fun rewardedPlacements() {
        val store = ProjectStore(targetContext)
        val first = store.create("Reward smoke")
        val second = store.create("Reward isolation")
        fun reopen(project: SavedProject): ProjectRewards {
            val reopened = ProjectStore(targetContext)
            return ProjectRewards({ reopened.rewardUnlocked(project.id, it) }, { reopened.unlockReward(project.id, it) })
        }
        try {
            val before = JSONObject().editorSnapshot().copy(overlayText = "Draft reward checkpoint")
            store.saveEdit(first.id, before, before.toJson().toString())
            val gate = reopen(first)
            check(RewardPlacement.entries.all(gate::needsReward))
            for (placement in listOf(RewardPlacement.Effects, RewardPlacement.Adjust)) {
                val dismissed = RewardCallback()
                check(!gate.unlockIfEarned(placement, checkNotNull(dismissed.finish())))
                check(reopen(first).needsReward(placement))
                val earned = RewardCallback().apply { earned() }
                check(gate.unlockIfEarned(placement, checkNotNull(earned.finish())))
                check(!reopen(first).needsReward(placement))
                check(reopen(second).needsReward(placement))
            }
            check(!gate.unlockIfEarned(RewardPlacement.Export, RewardResult.Unavailable))
            check(gate.needsReward(RewardPlacement.Export))
            check(gate.unlockIfEarned(RewardPlacement.Export, RewardResult.Earned))
            repeat(3) { check(!gate.needsReward(RewardPlacement.Export)) }
            check(reopen(first).needsReward(RewardPlacement.Export))
            gate.exportSaved()
            check(gate.needsReward(RewardPlacement.Export))
            check(store.readEdit(first.id)?.overlayText == before.overlayText)
            val demo = "ca-app-pub-3940256099942544/5224354917"
            check(listOf(R.string.admob_rewarded_effects, R.string.admob_rewarded_export, R.string.admob_rewarded_adjust)
                .all { targetContext.getString(it) == demo })
        } finally {
            store.delete(first.id)
            store.delete(second.id)
        }
    }

    private fun liveDemoAdLoads() {
        val activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            val consent = UserMessagingPlatform.getConsentInformation(activity)
            val deadline = android.os.SystemClock.elapsedRealtime() + 20_000L
            while (!consent.canRequestAds() && android.os.SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(250)
            }
            check(consent.canRequestAds()) { "AdMob live probe requires valid consent or a region without a consent prompt" }
            val initialized = CountDownLatch(1)
            runOnMainSync { MobileAds.initialize(activity.applicationContext) { initialized.countDown() } }
            check(initialized.await(30, TimeUnit.SECONDS)) { "AdMob initialization timed out" }
            val units = listOf(
                "Effects" to R.string.admob_rewarded_effects,
                "Export" to R.string.admob_rewarded_export,
                "Adjust" to R.string.admob_rewarded_adjust
            )
            for ((placement, resource) in units) {
                val loaded = CountDownLatch(1)
                var error: String? = null
                runOnMainSync {
                    RewardedAd.load(activity, activity.getString(resource), AdRequest.Builder().build(),
                        object : RewardedAdLoadCallback() {
                            override fun onAdLoaded(ad: RewardedAd) = loaded.countDown()
                            override fun onAdFailedToLoad(problem: LoadAdError) {
                                error = "${problem.code}: ${problem.message}"
                                loaded.countDown()
                            }
                        })
                }
                check(loaded.await(30, TimeUnit.SECONDS)) { "AdMob demo load timed out for $placement" }
                check(error == null) { "AdMob demo load failed for $placement: $error" }
                println("LIGHTCUT_ADMOB_LOADED $placement")
            }
        } finally {
            runOnMainSync { activity.finish() }
        }
    }

    private fun smoke() {
        val input = File(targetContext.cacheDir, "lightcut-smoke-input.mp4")
        val output = File(targetContext.cacheDir, "lightcut-smoke-output.mp4")
        output.delete()
        context.assets.open("release-fixture.mp4").use { fixture ->
            input.outputStream().use { fixture.copyTo(it) }
        }
        try {
            val source = Uri.fromFile(input)
            val pcm = runBlocking { requireNotNull(decodeWaveform(targetContext, source)) }
            check(pcm.peak(200_000, 500_000) < .04f)
            check(pcm.peak(1_000_000, 1_250_000) > .3f)
            check(pcm.peak(2_250_000, 2_500_000) < .04f)

            val clip = Clip(source, startMs = 250L, endMs = 2250L,
                speedPoints = listOf(SpeedPoint(0f, 1f), SpeedPoint(1f, 1.4f)),
                join = TransitionJoin(ClipTransition.Dip, 500),
                look = VideoLook().withValue(EditChannel.Vignette, .25f),
                curves = mapOf(EditChannel.PositionX to listOf(EditKeyframe(250L, -.2f, KeyEasing.Smooth), EditKeyframe(1800L, .3f))),
                textLayers = listOf(TimedTextLayer("smoke", "Light Cut", 500L, 1800L,
                    curves = mapOf(EditChannel.TextOpacity to listOf(EditKeyframe(500L, .1f), EditKeyframe(900L, 1f)))))
            )
            val second = clip.withTrim(250L, 1_250L).copy(join = TransitionJoin(), textLayers = emptyList())
            val draft = JSONObject().editorSnapshot().copy(clips = listOf(clip, second), exportResolution = 360,
                startMs = clip.startMs, endMs = clip.endMs)
            val restored = draft.toJson().editorSnapshot()
            check(restored.clips.first().curves[EditChannel.PositionX]?.first()?.easing == KeyEasing.Smooth)
            val legacy = draft.toJson()
            legacy.getJSONArray("clips").getJSONObject(0).getJSONObject("curves")
                .getJSONArray("PositionX").getJSONObject(0).remove("easing")
            check(legacy.editorSnapshot().clips.first().curves[EditChannel.PositionX]?.first()?.easing == KeyEasing.Linear)

            val composition = runBlocking {
                prepareExport(targetContext, restored.clips, restored, LayerRig.Identity, VideoLook(), 16f / 9f, 30)
            }
            val done = CountDownLatch(1)
            var failure: Throwable? = null
            lateinit var transformer: Transformer
            runOnMainSync {
                transformer = Transformer.Builder(targetContext).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) = done.countDown()
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        failure = exportException
                        done.countDown()
                    }
                }).build()
                transformer.start(composition, output.absolutePath)
            }
            if (!done.await(90, TimeUnit.SECONDS)) {
                runOnMainSync { transformer.cancel() }
                error("Media3 export timed out")
            }
            failure?.let { throw it }
            check(output.length() > 4096)
            val expectedUs = restored.clips.sumOf { it.timeMap().durationUs }
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(output.absolutePath)
                val tracks = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                val audio = tracks.single { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                val video = tracks.single { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                val audioUs = audio.getLong(MediaFormat.KEY_DURATION)
                val videoUs = video.getLong(MediaFormat.KEY_DURATION)
                println("LIGHTCUT_TRACK_US audio=$audioUs video=$videoUs expected=$expectedUs")
                check(abs(audioUs - videoUs) < 125_000L) {
                    "Audio/video track duration drift: audio=$audioUs, video=$videoUs, expected=$expectedUs μs"
                }
                check(abs(videoUs - expectedUs) < 160_000L) { "Unexpected output duration: $videoUs vs $expectedUs" }
                check(video.getInteger(MediaFormat.KEY_HEIGHT) == 360)
            } finally {
                extractor.release()
            }
            val renderedAudio = runBlocking { requireNotNull(decodeWaveform(targetContext, Uri.fromFile(output))) }
            val toneAt = clip.timeMap().outputAt(850_000L)
            check(renderedAudio.peak(toneAt - 100_000L, toneAt + 100_000L) > .12f) { "Exported audio pulse misplaced" }
            check(renderedAudio.peak(30_000L, 180_000L) < .08f) { "Exported audio starts before the pulse" }
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(output.absolutePath)
                val bitmap = checkNotNull(retriever.getFrameAtTime(toneAt, MediaMetadataRetriever.OPTION_CLOSEST))
                check(bitmap.width >= 600 && bitmap.height == 360)
                var whitePixels = 0
                for (y in bitmap.height / 3 until bitmap.height * 2 / 3) {
                    for (x in bitmap.width / 4 until bitmap.width * 3 / 4) {
                        val pixel = bitmap.getPixel(x, y)
                        if ((pixel shr 16 and 255) > 200 && (pixel shr 8 and 255) > 200 && (pixel and 255) > 200) whitePixels++
                    }
                }
                bitmap.recycle()
                check(whitePixels >= 12) { "Timed text is missing from the exported frame" }
            } finally {
                retriever.release()
            }
        } finally {
            output.delete()
            input.delete()
        }
    }
}
