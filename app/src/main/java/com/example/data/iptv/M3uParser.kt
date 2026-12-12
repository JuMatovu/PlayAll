package com.example.data.iptv

import com.example.data.local.CategoryEntity
import com.example.data.local.ChannelCategoryCrossRef
import com.example.data.local.ChannelEntity
import com.example.data.local.StreamSourceEntity
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

data class ParsedPlaylistResult(
    val channels: List<ChannelEntity>,
    val streams: List<StreamSourceEntity>,
    val categories: List<CategoryEntity>,
    val crossRefs: List<ChannelCategoryCrossRef>,
    val skippedCount: Int,
    val adultExcludedCount: Int,
    val isHlsMediaPlaylist: Boolean,
    val isInvalidHtmlOrEmpty: Boolean
)

data class ChannelMetadataEnrichment(
    val channelId: String,
    val name: String,
    val country: String,
    val isNsfw: Boolean,
    val categories: List<String>
)

object OfficialCategories {
    val ordered = listOf(
        "news" to "News",
        "movies" to "Movies",
        "music" to "Music",
        "entertainment" to "Entertainment",
        "kids" to "Kids",
        "documentary" to "Documentary",
        "religious" to "Religious",
        "education" to "Education",
        "sports" to "Sports"
    )

    val officialIds = ordered.map { it.first }.toSet()

    fun normalizeGroupToCategoryId(group: String): String {
        val g = group.trim().lowercase(Locale.ROOT)
        return when {
            g.contains("news") -> "news"
            g.contains("movie") || g.contains("cinema") || g.contains("film") -> "movies"
            g.contains("music") || g.contains("radio") -> "music"
            g.contains("entertain") || g.contains("comedy") || g.contains("lifestyle") || g.contains("series") -> "entertainment"
            g == "kids" || g == "children" || g.contains("cartoon") || g.contains("animation") || g.contains("family/kids") -> "kids"
            g.contains("doc") || g.contains("history") || g.contains("science") || g.contains("nature") -> "documentary"
            g.contains("relig") || g.contains("faith") || g.contains("christian") || g.contains("islam") || g.contains("gospel") -> "religious"
            g.contains("edu") || g.contains("learn") || g.contains("school") -> "education"
            g.contains("sport") || g.contains("football") || g.contains("soccer") -> "sports"
            else -> "other"
        }
    }
}

object CountryNames {
    private val extraNames = mapOf(
        "UG" to "Uganda",
        "KE" to "Kenya",
        "TZ" to "Tanzania",
        "RW" to "Rwanda",
        "NG" to "Nigeria",
        "ZA" to "South Africa",
        "GH" to "Ghana",
        "EG" to "Egypt",
        "US" to "United States",
        "UK" to "United Kingdom",
        "GB" to "United Kingdom",
        "CA" to "Canada",
        "IN" to "India",
        "FR" to "France",
        "DE" to "Germany",
        "INT" to "International"
    )

    fun resolveName(code: String): String {
        val clean = code.trim().uppercase(Locale.ROOT)
        if (clean.isEmpty()) return "International"
        extraNames[clean]?.let { return it }
        val loc = Locale("", clean)
        val display = loc.getDisplayCountry(Locale.ENGLISH)
        return if (display.isNullOrBlank() || display == clean) clean else display
    }
}

object M3uParser {

    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)\s*=\s*"([^"]*)"""")
    private val adultKeywords = setOf("xxx", "adult", "porn", "nsfw", "18+", "erotic", "hentai")

    fun parse(
        rawText: String,
        sourceNamespace: String = "builtin",
        enrichmentByChannelId: Map<String, ChannelMetadataEnrichment> = emptyMap(),
        categoryNamesById: Map<String, String> = OfficialCategories.ordered.toMap() + ("other" to "Other")
    ): ParsedPlaylistResult {
        // Strip UTF-8 BOM if present
        val cleaned = rawText.removePrefix("\uFEFF")
        val trimmedStart = cleaned.trimStart()

        if (trimmedStart.isEmpty() ||
            trimmedStart.startsWith("<!DOCTYPE", ignoreCase = true) ||
            trimmedStart.startsWith("<html", ignoreCase = true) ||
            trimmedStart.startsWith("<?xml", ignoreCase = true)
        ) {
            return ParsedPlaylistResult(
                channels = emptyList(),
                streams = emptyList(),
                categories = emptyList(),
                crossRefs = emptyList(),
                skippedCount = 0,
                adultExcludedCount = 0,
                isHlsMediaPlaylist = false,
                isInvalidHtmlOrEmpty = true
            )
        }

        val lines = cleaned.split(Regex("\r\n|\n|\r"))
        var hasHlsTags = false
        var hasExtInf = false

        for (line in lines.take(80)) {
            val t = line.trim()
            if (t.startsWith("#EXT-X-TARGETDURATION") ||
                t.startsWith("#EXT-X-STREAM-INF") ||
                t.startsWith("#EXT-X-MEDIA-SEQUENCE")
            ) {
                hasHlsTags = true
            }
            if (t.startsWith("#EXTINF:")) {
                hasExtInf = true
            }
        }

        // Distinguish HLS playback manifest from station directory
        if (hasHlsTags && !hasExtInf) {
            return ParsedPlaylistResult(
                channels = emptyList(),
                streams = emptyList(),
                categories = emptyList(),
                crossRefs = emptyList(),
                skippedCount = 0,
                adultExcludedCount = 0,
                isHlsMediaPlaylist = true,
                isInvalidHtmlOrEmpty = false
            )
        }

        val channelMap = LinkedHashMap<String, ChannelEntity>()
        val streamMap = LinkedHashMap<String, StreamSourceEntity>()
        val crossRefSet = LinkedHashSet<ChannelCategoryCrossRef>()
        val usedCategories = LinkedHashMap<String, CategoryEntity>()

        var pendingExtInf: PendingExtInf? = null
        var pendingReferrer: String? = null
        var pendingUserAgent: String? = null
        var skippedCount = 0
        var adultExcludedCount = 0
        var streamOrder = 0

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#")) {
                when {
                    line.startsWith("#EXTM3U", ignoreCase = true) -> Unit
                    line.startsWith("#EXTINF:", ignoreCase = true) -> {
                        pendingExtInf = parseExtInfLine(line)
                        pendingReferrer = null
                        pendingUserAgent = null
                    }
                    line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                        val opt = line.substringAfter("#EXTVLCOPT:", "").trim()
                        if (opt.startsWith("http-referrer=", ignoreCase = true)) {
                            pendingReferrer = opt.substringAfter("=", "").trim().takeIf { isValidHttpUrl(it) }
                        } else if (opt.startsWith("http-user-agent=", ignoreCase = true)) {
                            pendingUserAgent = opt.substringAfter("=", "").trim().take(200)
                        }
                    }
                    else -> {
                        // Never execute directives like #KODIPROP, #EXTGRP, or comments
                    }
                }
                continue
            }

            // Stream URL line
            val extInf = pendingExtInf
            val referrer = pendingReferrer
            val userAgent = pendingUserAgent
            pendingExtInf = null
            pendingReferrer = null
            pendingUserAgent = null

            if (!isValidStreamUrl(line)) {
                skippedCount++
                continue
            }

            val tvgIdRaw = extInf?.tvgId?.trim().orEmpty()
            // Preserve feed variant (e.g., "Channel.ug@SD" -> base channelId "Channel.ug", feedId "SD")
            val baseChannelId = tvgIdRaw.substringBefore("@").trim()
            val feedId = if (tvgIdRaw.contains("@")) tvgIdRaw.substringAfter("@").trim().ifEmpty { null } else null

            val enriched = enrichmentByChannelId[baseChannelId] ?: enrichmentByChannelId[tvgIdRaw]

            val title = extInf?.title?.takeIf { it.isNotBlank() }
                ?: enriched?.name?.takeIf { it.isNotBlank() }
                ?: deriveNameFromUrl(line)

            val rawGroups = extInf?.groupTitle.orEmpty()
                .split(';')
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            val isExplicitAdult = (extInf?.isNsfw == true) ||
                (enriched?.isNsfw == true) ||
                rawGroups.any { g -> adultKeywords.any { kw -> g.lowercase(Locale.ROOT).contains(kw) } } ||
                (enriched?.categories?.any { it.equals("xxx", ignoreCase = true) || it.equals("adult", ignoreCase = true) } == true)

            if (isExplicitAdult) {
                adultExcludedCount++
                continue
            }

            val countryCode = resolveCountryCode(
                tvgCountry = extInf?.tvgCountry,
                enrichedCountry = enriched?.country,
                tvgId = baseChannelId
            )
            val countryName = CountryNames.resolveName(countryCode)

            val channelKey = buildStableChannelKey(
                sourceNamespace = sourceNamespace,
                tvgId = tvgIdRaw,
                name = title,
                countryCode = countryCode,
                streamUrl = line
            )

            // Categories: combine enriched categories + group-title mappings
            val catIds = LinkedHashSet<String>()
            var hasExplicitSafety = false

            if (enriched != null && enriched.categories.isNotEmpty()) {
                hasExplicitSafety = !enriched.isNsfw
                enriched.categories.forEach { rawCat ->
                    val norm = rawCat.trim().lowercase(Locale.ROOT)
                    if (norm in OfficialCategories.officialIds) {
                        catIds.add(norm)
                    } else {
                        catIds.add(OfficialCategories.normalizeGroupToCategoryId(norm))
                    }
                }
            }

            rawGroups.forEach { grp ->
                val mapped = OfficialCategories.normalizeGroupToCategoryId(grp)
                if (mapped == "kids") {
                    // Only treat explicit kids tag + non-nsfw context as valid Kids genre
                    if (enriched == null || !enriched.isNsfw) {
                        catIds.add("kids")
                    }
                } else {
                    catIds.add(mapped)
                }
            }

            if (catIds.isEmpty()) {
                catIds.add("other")
            }

            val existing = channelMap[channelKey]
            val resolvedLogo = extInf?.tvgLogo?.takeIf { isValidHttpUrl(it) } ?: existing?.logoUrl
            val primaryGroup = catIds.firstOrNull()?.let { categoryNamesById[it] ?: it.replaceFirstChar { c -> c.uppercase() } } ?: "Other"

            if (existing == null) {
                channelMap[channelKey] = ChannelEntity(
                    channelKey = channelKey,
                    tvgId = tvgIdRaw.ifEmpty { null },
                    feedId = feedId,
                    name = title,
                    countryCode = countryCode,
                    countryName = countryName,
                    logoUrl = resolvedLogo,
                    isAdult = false,
                    hasExplicitSafetyMetadata = hasExplicitSafety || (extInf?.isNsfw == false && rawGroups.any { it.equals("kids", true) }),
                    primaryGroup = primaryGroup,
                    sourceNamespace = sourceNamespace
                )
            } else if (existing.logoUrl == null && resolvedLogo != null) {
                channelMap[channelKey] = existing.copy(logoUrl = resolvedLogo)
            }

            // Deduplicate identical URLs per channel
            val streamId = sha256("$channelKey|$line")
            if (!streamMap.containsKey(streamId)) {
                streamMap[streamId] = StreamSourceEntity(
                    sourceId = streamId,
                    channelKey = channelKey,
                    url = line,
                    httpReferrer = referrer,
                    userAgent = userAgent,
                    qualityLabel = extInf?.qualityLabel,
                    isHls = looksLikeHlsUrl(line),
                    sourceNamespace = sourceNamespace,
                    priority = streamOrder++
                )
            }

            catIds.forEach { cid ->
                val cname = categoryNamesById[cid] ?: OfficialCategories.ordered.firstOrNull { it.first == cid }?.second ?: "Other"
                usedCategories.putIfAbsent(cid, CategoryEntity(cid, cname))
                crossRefSet.add(ChannelCategoryCrossRef(channelKey = channelKey, categoryId = cid))
            }
        }

        return ParsedPlaylistResult(
            channels = channelMap.values.toList(),
            streams = streamMap.values.toList(),
            categories = usedCategories.values.toList(),
            crossRefs = crossRefSet.toList(),
            skippedCount = skippedCount,
            adultExcludedCount = adultExcludedCount,
            isHlsMediaPlaylist = false,
            isInvalidHtmlOrEmpty = channelMap.isEmpty()
        )
    }

    private data class PendingExtInf(
        val tvgId: String?,
        val tvgLogo: String?,
        val tvgCountry: String?,
        val groupTitle: String?,
        val qualityLabel: String?,
        val isNsfw: Boolean?,
        val title: String
    )

    private fun parseExtInfLine(line: String): PendingExtInf {
        val afterPrefix = line.substringAfter("#EXTINF:", "")
        // Find the comma separating attributes/duration from the channel display title
        // Must respect quoted strings so commas inside attributes don't split the title!
        var inQuotes = false
        var titleSplitIndex = -1
        for (i in afterPrefix.indices) {
            val ch = afterPrefix[i]
            if (ch == '"') {
                inQuotes = !inQuotes
            } else if (ch == ',' && !inQuotes) {
                titleSplitIndex = i
                break
            }
        }

        val headerPart = if (titleSplitIndex >= 0) afterPrefix.substring(0, titleSplitIndex) else afterPrefix
        val rawTitle = if (titleSplitIndex >= 0) afterPrefix.substring(titleSplitIndex + 1).trim() else ""

        val attrs = HashMap<String, String>()
        attrRegex.findAll(headerPart).forEach { match ->
            attrs[match.groupValues[1].lowercase(Locale.ROOT)] = match.groupValues[2].trim()
        }

        val qualityMatch = Regex("""\((\d{3,4}p|4K|HD|SD|FHD)\)""", RegexOption.IGNORE_CASE).find(rawTitle)
        val cleanTitle = rawTitle.trim()

        val nsfwVal = attrs["nsfw"]?.lowercase(Locale.ROOT)
        val isNsfw = when (nsfwVal) {
            "1", "true", "yes" -> true
            "0", "false", "no" -> false
            else -> null
        }

        return PendingExtInf(
            tvgId = attrs["tvg-id"],
            tvgLogo = attrs["tvg-logo"],
            tvgCountry = attrs["tvg-country"],
            groupTitle = attrs["group-title"],
            qualityLabel = qualityMatch?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT),
            isNsfw = isNsfw,
            title = cleanTitle
        )
    }

    private fun resolveCountryCode(tvgCountry: String?, enrichedCountry: String?, tvgId: String): String {
        val fromTvg = tvgCountry?.trim()?.split(';')
            ?.firstOrNull { it.isNotBlank() }?.uppercase(Locale.ROOT)
        if (!fromTvg.isNullOrBlank() && fromTvg.length in 2..3) return fromTvg

        val fromEnriched = enrichedCountry?.trim()?.uppercase(Locale.ROOT)
        if (!fromEnriched.isNullOrBlank() && fromEnriched.length in 2..3) return fromEnriched

        // iptv-org tvg-ids look like "UBCTV.ug" or "BBCNews.uk@SD"
        val dotPart = tvgId.substringAfterLast('.', "").trim().uppercase(Locale.ROOT)
        if (dotPart.length == 2 && dotPart.all { it.isLetter() }) return dotPart

        return "INT"
    }

    fun buildStableChannelKey(
        sourceNamespace: String,
        tvgId: String,
        name: String,
        countryCode: String,
        streamUrl: String
    ): String {
        val prefix = if (sourceNamespace == "builtin") "" else "$sourceNamespace:"
        if (tvgId.isNotBlank()) {
            return "${prefix}id:${tvgId.lowercase(Locale.ROOT)}"
        }
        val host = runCatching { URI(streamUrl).host?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
        val normName = name.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
        return "${prefix}fb:${sha256("$normName|$countryCode|$host").take(16)}"
    }

    fun isValidStreamUrl(url: String): Boolean {
        val lower = url.trim().lowercase(Locale.ROOT)
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false
        return runCatching {
            val uri = URI(url.trim())
            !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    fun isValidHttpUrl(url: String): Boolean {
        val lower = url.trim().lowercase(Locale.ROOT)
        return lower.startsWith("https://") || lower.startsWith("http://")
    }

    fun looksLikeHlsUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.contains(".m3u8") || lower.contains("/hls/") || lower.contains("format=m3u8")
    }

    private fun deriveNameFromUrl(url: String): String {
        return runCatching {
            val uri = URI(url)
            val seg = uri.path?.trimEnd('/')?.substringAfterLast('/')?.substringBefore('.')
            if (!seg.isNullOrBlank()) seg else (uri.host ?: "Live Channel")
        }.getOrDefault("Live Channel")
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
