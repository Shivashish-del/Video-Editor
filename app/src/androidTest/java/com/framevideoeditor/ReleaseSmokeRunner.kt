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
    private var coverage = ""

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
            finish(Activity.RESULT_OK, Bundle().apply { putString("stream", "\n$coverage\nLIGHTCUT_RELEASE_SMOKE_PASS\n") })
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
        val activity = startActivitySync(
            Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        try {
            for (placement in RewardPlacement.entries) {
                val finished = CountDownLatch(1)
                var success = false
                runOnMainSync {
                    activity.rewardedAds.preload(placement) {
                        success = it
                        finished.countDown()
                    }
                }
                check(finished.await(45, TimeUnit.SECONDS)) { "AdMob demo load timed out for $placement" }
                check(success) { "AdMob demo preload unavailable for $placement" }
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
            coverage = checkKeyframeChannels(source)
            coverage += "\n" + checkPictureKeyframes(targetContext)
            val pcm = runBlocking { requireNotNull(decodeWaveform(targetContext, source)) }
            check(pcm.peak(200_000, 500_000) < .04f)
            check(pcm.peak(1_000_000, 1_250_000) > .3f)
            check(pcm.peak(2_250_000, 2_500_000) < .04f)

            val clip = Clip(source, startMs = 250L, endMs = 2250L,
                speedPoints = listOf(SpeedPoint(0f, 1f, KeyEasing.Smooth), SpeedPoint(1f, 1.4f)),
                mask = ClipMask(MaskShape.Oval),
                join = TransitionJoin(ClipTransition.Dip, 500),
                look = VideoLook().withValue(EditChannel.Vignette, .25f),
                curves = mapOf(
                    EditChannel.Opacity to listOf(EditKeyframe(250L, 0f), EditKeyframe(950L, 1f)),
                    EditChannel.Scale to listOf(EditKeyframe(250L, .8f), EditKeyframe(1050L, 1f)),
                    EditChannel.MaskSize to listOf(EditKeyframe(250L, .5f), EditKeyframe(1450L, 1.5f)),
                    EditChannel.Vignette to listOf(EditKeyframe(250L, .1f), EditKeyframe(1800L, .6f)),
                    EditChannel.PositionX to listOf(EditKeyframe(250L, -.2f, KeyEasing.Smooth), EditKeyframe(1800L, .3f))),
                textLayers = listOf(TimedTextLayer("smoke", "Light Cut", 500L, 1800L,
                    curves = mapOf(EditChannel.TextOpacity to listOf(EditKeyframe(500L, .1f), EditKeyframe(900L, 1f)))))
            )
            val second = clip.withTrim(250L, 1_250L).copy(join = TransitionJoin(), textLayers = emptyList())
            val draft = JSONObject().editorSnapshot().copy(clips = listOf(clip, second), exportResolution = 360,
                startMs = clip.startMs, endMs = clip.endMs)
            val restored = draft.toJson().editorSnapshot()
            check(restored.clips.first().curves[EditChannel.PositionX]?.first()?.easing == KeyEasing.Smooth)
            val saved = restored.clips.first()
            check(saved.speedCurves()[EditChannel.Speed]?.first()?.easing == KeyEasing.Smooth)
            check(abs(saved.speedAt(.25f) - 1.0625f) < .001f)
            check(saved.mask.at(saved.curves, 850L).size == 1f)
            check(saved.transform.at(saved.curves, 650L).scale == .9f)
            check(saved.look?.at(saved.curves, 600L)?.opacity == .5f)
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
