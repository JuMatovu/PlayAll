package com.example.data.iptv

import com.example.data.local.XmltvProgramEntity
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Hardened, bounded XMLTV parser:
 * - Rejects XXE / DOCTYPE / ENTITY payloads before parsing and disables external entity processing.
 * - Bounds maximum XML byte/char payload size and parsed entry count.
 * - Parses timezone offsets cleanly (e.g., 20261212180000 +0300, ISO/UTC, overnight crossings)
 *   plus `<category>` metadata.
 */
object XmltvParser {

    const val MAX_XML_CHARS = 12_000_000

    private val formatPatterns = listOf(
        "yyyyMMddHHmmss Z",
        "yyyyMMddHHmmss ZZZZZ",
        "yyyyMMddHHmmss",
        "yyyyMMddHHmm Z",
        "yyyyMMddHHmm"
    )

    /**
     * Rejects XML documents containing `<!ENTITY` or `<!DOCTYPE` declarations to prevent XXE /
     * Billion Laughs expansion attacks.
     */
    fun containsUnsafeDtdOrEntity(xmlText: String): Boolean {
        val head = xmlText.take(65_536)
        return head.contains("<!ENTITY", ignoreCase = true) ||
            head.contains("<!DOCTYPE", ignoreCase = true)
    }

    fun parse(xmlText: String, sourceId: String, maxPrograms: Int = 15000): List<XmltvProgramEntity> {
        if (xmlText.isBlank() || xmlText.length > MAX_XML_CHARS) return emptyList()
        if (containsUnsafeDtdOrEntity(xmlText)) return emptyList()
        if (!xmlText.contains("<tv", ignoreCase = true)) return emptyList()

        val programs = ArrayList<XmltvProgramEntity>()
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
        }
        val parser = factory.newPullParser()
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false) }
        runCatching { parser.setFeature("http://xmlpull.org/v1/doc/features.html#process-docdecl", false) }
        parser.setInput(StringReader(xmlText))

        var currentChannelId: String? = null
        var currentStartMs = 0L
        var currentEndMs = 0L
        var currentTitle = ""
        var currentDesc: String? = null
        var currentCategory: String? = null
        var currentTag: String? = null

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT && programs.size < maxPrograms) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name?.lowercase(Locale.ROOT)
                    if (currentTag == "programme") {
                        currentChannelId = parser.getAttributeValue(null, "channel")?.trim()
                        currentStartMs = parseXmltvTime(parser.getAttributeValue(null, "start"))
                        currentEndMs = parseXmltvTime(parser.getAttributeValue(null, "stop"))
                        currentTitle = ""
                        currentDesc = null
                        currentCategory = null
                    }
                }
                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim().orEmpty()
                    if (text.isNotEmpty() && currentChannelId != null) {
                        when (currentTag) {
                            "title" -> if (currentTitle.isEmpty()) currentTitle = text
                            "desc" -> if (currentDesc == null) currentDesc = text
                            "category" -> if (currentCategory == null) currentCategory = text
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.equals("programme", ignoreCase = true)) {
                        val chId = currentChannelId
                        if (!chId.isNullOrBlank() &&
                            currentTitle.isNotBlank() &&
                            currentStartMs > 0L &&
                            currentEndMs >= currentStartMs
                        ) {
                            programs.add(
                                XmltvProgramEntity(
                                    sourceId = sourceId,
                                    channelId = chId,
                                    title = currentTitle,
                                    description = currentDesc,
                                    startEpochMs = currentStartMs,
                                    endEpochMs = currentEndMs,
                                    category = currentCategory
                                )
                            )
                        }
                        currentChannelId = null
                    }
                    currentTag = null
                }
            }
            eventType = parser.next()
        }
        return programs
    }

    fun parseXmltvTime(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val cleaned = raw.trim()
        for (pattern in formatPatterns) {
            val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                if (!pattern.contains("Z")) {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
            }
            val parsed = runCatching { fmt.parse(cleaned)?.time }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return 0L
    }
}
