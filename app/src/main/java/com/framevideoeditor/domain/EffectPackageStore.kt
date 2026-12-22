package com.framevideoeditor.domain

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Metadata for an independently downloadable effect package. */
data class EffectPackageEntry(
    val id: String,
    val name: String,
    val category: String,
    val version: Int,
    val packagePath: String,
    val catalogBaseUrl: String
) {
    fun fileUrl(name: String): String = catalogBaseUrl.trimEnd('/') + "/" + packagePath.trim('/') + "/" + name
}

data class EffectParameterDefinition(val id: String, val label: String, val min: Float, val max: Float, val default: Float, val hidden: Boolean)
data class EffectPackageSettings(val id: String, val name: String, val category: String, val parameters: List<EffectParameterDefinition>)

/** Owns catalog retrieval and atomic private-storage installation of offline effect packages. */
class EffectPackageStore(context: Context, private val catalogUrl: String) {
    private val appContext = context.applicationContext
    private val root = File(context.filesDir, "effect-packages")

    suspend fun fetchCatalog(): List<EffectPackageEntry> = withContextIo {
        val source = try { requireHttps(catalogUrl); readUrl(catalogUrl) } catch (_: Exception) {
            appContext.assets.open("effects/catalog.json").bufferedReader().use { it.readText() }
        }
        parseCatalog(source)
    }

    private fun parseCatalog(source: String): List<EffectPackageEntry> {
        val json = JSONObject(source)
        val base = catalogUrl.substringBeforeLast('/')
        val array = json.getJSONArray("effects")
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val id = item.getString("id")
                require(id.matches(Regex("[a-z0-9][a-z0-9-]{0,63}"))) { "Invalid effect id" }
                val path = item.getString("package")
                require(!path.startsWith('/') && !path.split('/').contains("..")) { "Invalid package path" }
                add(EffectPackageEntry(id, item.getString("name"), item.getString("category"), item.optInt("version", 1), path, base))
            }
        }
    }

    fun installedIds(): Set<String> = root.listFiles()?.filter { it.isDirectory && File(it, "settings.json").isFile && File(it, "shader.glsl").isFile && File(it, "thumbnail.svg").isFile }?.map { it.name }?.toSet() ?: emptySet()
    fun packageDirectory(id: String): File = File(root, safeId(id))
    fun delete(id: String): Boolean = packageDirectory(id).deleteRecursively()
    fun readSettings(id: String): EffectPackageSettings {
        val json = JSONObject(File(packageDirectory(id), "settings.json").readText())
        require(json.getString("id") == id) { "Package id does not match" }
        val parameters = json.getJSONArray("parameters")
        return EffectPackageSettings(id, json.getString("name"), json.getString("category"), buildList {
            for (i in 0 until parameters.length()) {
                val item = parameters.getJSONObject(i)
                add(EffectParameterDefinition(item.getString("id"), item.optString("label", item.getString("id")), item.getDouble("min").toFloat(), item.getDouble("max").toFloat(), item.getDouble("default").toFloat(), item.optBoolean("hidden", false)))
            }
        })
    }

    suspend fun download(entry: EffectPackageEntry, onProgress: (Float) -> Unit = {}): File = withContextIo {
        val destination = packageDirectory(entry.id)
        val staging = File(root, ".${entry.id}.download")
        root.mkdirs()
        staging.deleteRecursively()
        staging.mkdirs()
        try {
            listOf("shader.glsl", "settings.json", "thumbnail.svg").forEachIndexed { fileIndex, filename ->
                val bundledPath = "effects/${entry.packagePath.trim('/')}/$filename"
                val bundled = try { appContext.assets.open(bundledPath) } catch (_: java.io.FileNotFoundException) { null }
                if (bundled != null) {
                    bundled.use { input -> File(staging, filename).outputStream().use { output -> input.copyTo(output) } }
                } else {
                    val url = entry.fileUrl(filename)
                    requireHttps(url)
                    val connection = URL(url).openConnection() as HttpURLConnection
                    connection.connectTimeout = 15000
                    connection.readTimeout = 30000
                    connection.instanceFollowRedirects = false
                    try {
                        connection.connect()
                        requireHttps(connection.url.toString())
                        check(connection.responseCode in 200..299) { "Download failed (${connection.responseCode})" }
                        val total = connection.contentLength.toLong().coerceAtLeast(0L)
                        var copied = 0L
                        connection.inputStream.use { input -> File(staging, filename).outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            copied += count
                            onProgress((fileIndex + if (total > 0) copied.toFloat() / total.toFloat() else 0f) / 3f)
                        }
                        } }
                    } finally { connection.disconnect() }
                }
                onProgress((fileIndex + 1f) / 3f)
            }
            val settings = JSONObject(File(staging, "settings.json").readText())
            require(settings.getString("id") == entry.id) { "Package id does not match catalog" }
            require(File(staging, "shader.glsl").length() in 1..256_000L) { "Invalid shader size" }
            require(File(staging, "thumbnail.svg").length() in 1..256_000L) { "Invalid thumbnail size" }
            destination.deleteRecursively()
            check(staging.renameTo(destination)) { "Could not install package" }
            onProgress(1f)
            destination
        } catch (error: Exception) {
            staging.deleteRecursively()
            throw error
        }
    }

    private fun safeId(id: String): String {
        require(id.matches(Regex("[a-z0-9][a-z0-9-]{0,63}"))) { "Invalid effect id" }
        return id
    }

    private fun requireHttps(address: String) {
        require(URL(address).protocol.equals("https", ignoreCase = true)) { "Effect catalog requires HTTPS" }
    }

    private fun readUrl(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.instanceFollowRedirects = false
        return try {
            connection.connect()
            check(connection.responseCode in 200..299) { "Catalog request failed (${connection.responseCode})" }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally { connection.disconnect() }
    }
}

private suspend fun <T> withContextIo(block: () -> T): T = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { block() }
