package com.example.data.iptv

import android.util.Xml
import com.example.data.local.XmltvProgramEntity
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Bounded XMLTV parser supporting timezone offsets (e.g., 20261212180000 +0300)
 * and matching exact feed/channel IDs.
 */
object XmltvParser {

    private val formats = listOf(
        SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US),
        SimpleDateFormat("yyyyMMddHHmmss ZZZZZ", Locale.US),
        SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    )

    fun parse(xmlText: String, sourceId: String, maxPrograms: Int = 15000): List<XmltvProgramEntity> {
        if (xmlText.isBlank() || !xmlText.contains("<tv", ignoreCase = true)) return emptyList()
        val programs = ArrayList<XmltvProgramEntity>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xmlText))

        var currentChannelId: String? = null
        var currentStartMs = 0L
        var currentEndMs = 0L
        var currentTitle = ""
        var currentDesc: String? = null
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
                    }
                }
                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim().orEmpty()
                    if (text.isNotEmpty() && currentChannelId != null) {
                        when (currentTag) {
                            "title" -> if (currentTitle.isEmpty()) currentTitle = text
                            "desc" -> if (currentDesc == null) currentDesc = text
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.equals("programme", ignoreCase = true)) {
                        val chId = currentChannelId
                        if (!chId.isNullOrBlank() && currentTitle.isNotBlank() && currentStartMs > 0L && currentEndMs >= currentStartMs) {
                            programs.add(
                                XmltvProgramEntity(
                                    sourceId = sourceId,
                                    channelId = chId,
                                    title = currentTitle,
                                    description = currentDesc,
                                    startEpochMs = currentStartMs,
                                    endEpochMs = currentEndMs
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
        for (fmt in formats) {
            runCatching {
                synchronized(fmt) {
                    return fmt.parse(cleaned)?.time ?: 0L
                }
            }
        }
        return 0L
    }
}
