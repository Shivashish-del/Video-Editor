package com.framevideoeditor

import android.graphics.Color
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

data class ImportedXmlText(val text: String, val startMs: Long, val endMs: Long)
data class ImportedXmlMedia(val title: String, val type: String, val startMs: Long, val endMs: Long)
data class ImportedXmlProject(
    val title: String,
    val width: Int,
    val height: Int,
    val backgroundColor: Int?,
    val texts: List<ImportedXmlText>,
    val media: List<ImportedXmlMedia>,
    val mediaLayerCount: Int,
    val shapeLayerCount: Int,
    val effectCount: Int
)

/** Safely reads the scene XML subset shared by Alight Motion project exports. */
object AlightXmlImporter {
    private const val MAX_XML_BYTES = 10 * 1024 * 1024

    fun parse(bytes: ByteArray): ImportedXmlProject {
        require(bytes.isNotEmpty() && bytes.size <= MAX_XML_BYTES) { "XML file is empty or larger than 10 MB" }
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isXIncludeAware = false
            isExpandEntityReferences = false
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            try { setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") } catch (_: IllegalArgumentException) {}
            try { setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "") } catch (_: IllegalArgumentException) {}
        }
        val builder = factory.newDocumentBuilder().apply { setEntityResolver { _, _ -> org.xml.sax.InputSource(ByteArrayInputStream(ByteArray(0))) } }
        val root = builder.parse(ByteArrayInputStream(bytes)).documentElement
        require(root.tagName == "scene" || root.tagName == "lightcut-project") { "Unsupported XML project root <${root.tagName}>" }
        val textNodes = root.getElementsByTagName("text")
        val texts = buildList {
            for (i in 0 until textNodes.length) {
                val element = textNodes.item(i) as? Element ?: continue
                val content = element.getElementsByTagName("content").item(0)?.textContent.orEmpty()
                if (content.isNotBlank()) {
                    val start = element.getAttribute("startTime").toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    val end = element.getAttribute("endTime").toLongOrNull()?.takeIf { it > start } ?: (start + 5_000L)
                    add(ImportedXmlText(content, start, end))
                }
            }
        }
        val mediaNodes = root.getElementsByTagName("media")
        val media = buildList {
            for (i in 0 until mediaNodes.length) {
                val element = mediaNodes.item(i) as? Element ?: continue
                if (!element.hasAttribute("startTime") && !element.hasAttribute("endTime")) continue
                val start = element.getAttribute("startTime").toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                val end = element.getAttribute("endTime").toLongOrNull()?.takeIf { it > start } ?: (start + 5_000L)
                add(ImportedXmlMedia(
                    title = element.getAttribute("title").ifBlank { element.getAttribute("filename") }.ifBlank { "Media layer ${size + 1}" },
                    type = element.getAttribute("type").lowercase(),
                    startMs = start,
                    endMs = end
                ))
            }
        }
        val shapeNodes = root.getElementsByTagName("shape").length
        val effects = root.getElementsByTagName("effect").length
        val rawColor = root.getAttribute("bgcolor").takeIf { it.isNotBlank() }
        val color = rawColor?.let { runCatching { Color.parseColor(it) }.getOrNull() }
        return ImportedXmlProject(
            title = root.getAttribute("title").ifBlank { root.getAttribute("name") }.ifBlank { "Imported XML project" },
            width = root.getAttribute("width").toIntOrNull()?.coerceIn(1, 16_384) ?: 0,
            height = root.getAttribute("height").toIntOrNull()?.coerceIn(1, 16_384) ?: 0,
            backgroundColor = color,
            texts = texts,
            media = media,
            mediaLayerCount = media.size,
            shapeLayerCount = shapeNodes,
            effectCount = effects
        )
    }
}
