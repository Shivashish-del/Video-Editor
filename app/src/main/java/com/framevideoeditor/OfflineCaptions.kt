package com.framevideoeditor

import android.content.Context
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlinx.coroutines.*
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer

internal enum class SpeechPack(val label: String, val id: String, val mb: Int, val sha: String) {
    English("English", "en-us-0.15", 42, "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498"),
    Hindi("Hindi", "hi-0.22", 45, "7c50a10866889f0ac21d912c20537a055a597ed09fc1d3e5bcd798f9f0017e48");

    fun directory(context: Context) = File(context.noBackupFilesDir, "vosk-model-small-$id")

    suspend fun install(context: Context, status: (String) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = directory(context)
        if (dir.isDirectory) return@withContext dir
        val zip = File.createTempFile("speech-", ".zip", context.cacheDir)
        val stage = File(dir.parentFile, zip.name + ".part")
        try {
            check(dir.parentFile!!.usableSpace > 150_000_000) { "Free 150 MB to install the speech pack." }
            val hash = MessageDigest.getInstance("SHA-256")
            val connection = URL("https://alphacephei.com/vosk/models/${dir.name}.zip").openConnection()
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.getInputStream().use { input ->
                zip.outputStream().use { out ->
                    val buffer = ByteArray(65536)
                    var bytes = 0
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        if ((bytes+n)/1000000 != bytes/1000000) withContext(Dispatchers.Main) {
                            status("Downloading $label · ${(bytes+n)/1000000} MB")
                        }
                        bytes += n
                        check(bytes <= mb * 1000000) { "Unexpected speech pack size." }
                        hash.update(buffer,0,n)
                        out.write(buffer,0,n)
                    }
                }
            }
            check(hash.digest().joinToString("") { "%02x".format(it) } == sha) { "Incomplete speech pack. Retry the download." }
            ZipInputStream(zip.inputStream().buffered()).use { stream ->
                while (true) {
                    ensureActive()
                    val entry = stream.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val file = File(stage,entry.name.removePrefix(dir.name + "/"))
                    check(file.canonicalPath.startsWith(stage.canonicalPath + "/"))
                    file.parentFile!!.mkdirs()
                    file.outputStream().use { stream.copyTo(it) }
                }
            }
            check(File(stage,"am/final.mdl").isFile && (stage.renameTo(dir) || dir.isDirectory)) { "Speech pack installation failed." }
            dir
        } finally {
            zip.delete()
            stage.deleteRecursively()
        }
    }
}

internal suspend fun offlineCaptions(context: Context, clip: Clip, pack: SpeechPack,
    status: (String) -> Unit, progress: (Int, Int) -> Unit): List<CaptionCue> {
    val sections = subtitleSections(clip.startMs,clip.endMs)
    val dir = pack.install(context,status)
    progress(0,sections.size)
    return withContext(Dispatchers.IO) {
        val words = mutableListOf<TimedWord>()
        val pcm = File.createTempFile("offline-", ".pcm", context.cacheDir)
        try {
            Model(dir.absolutePath).use { model ->
                for ((index, section) in sections.withIndex()) {
                    val format = withTimeoutOrNull(45000) {
                        decodeSpeechAudio(context,clip.copy(startMs=section.audioStartMs,endMs=section.audioEndMs),pcm)
                    } ?: error("Audio decoding timed out.")
                    fun collect(json: String) {
                        val result = JSONObject(json).optJSONArray("result") ?: return
                        for (i in 0 until result.length()) {
                            val item = result.getJSONObject(i)
                            val at = section.sourceTime((item.getDouble("start")*1000).toLong()) ?: continue
                            words.add(TimedWord(at,item.getString("word")))
                        }
                    }
                    Recognizer(model,16000f).use { recognizer ->
                        recognizer.setWords(true)
                        val samples = ShortArray(4000)
                        var count = 0
                        var phase = 0
                        var sum = 0
                        var frames = 0
                        fun flush() {
                            if (count > 0 && recognizer.acceptWaveForm(samples,count)) collect(recognizer.result)
                            count = 0
                        }
                        pcm.inputStream().buffered().use { input ->
                            val frameBytes = format.channels*2
                            repeat((pcm.length()/frameBytes).toInt()) { frame ->
                                if (frame % 4096 == 0) ensureActive()
                                repeat(format.channels) {
                                    sum += (input.read() or (input.read() shl 8)).toShort().toInt()
                                }
                                frames++
                                phase += 16000
                                if (phase >= format.sampleRate) {
                                    val value = (sum/(frames*format.channels)).toShort()
                                    while (phase >= format.sampleRate) {
                                        samples[count++] = value
                                        phase -= format.sampleRate
                                        if (count == samples.size) flush()
                                    }
                                    sum = 0
                                    frames = 0
                                }
                            }
                        }
                        flush()
                        collect(recognizer.finalResult)
                    }
                    withContext(Dispatchers.Main) { progress(index+1,sections.size) }
                }
            }
            words.toCaptionCues(clip.endMs)
        } finally {
            pcm.delete()
        }
    }
}
