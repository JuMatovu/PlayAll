package com.example.data.media

data class LyricLine(
    val timeMs: Long?, // null for plain untimed lyrics
    val text: String
)

data class ParsedLyrics(
    val lines: List<LyricLine>,
    val isTimed: Boolean
)

object LrcParser {

    private val tagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]""")
    private val offsetRegex = Regex("""\[offset:\s*([+-]?\d+)\s*\]""", RegexOption.IGNORE_CASE)

    fun parse(raw: String): ParsedLyrics {
        val cleaned = raw.removePrefix("\uFEFF")
        if (cleaned.isBlank()) return ParsedLyrics(emptyList(), isTimed = false)

        val rawLines = cleaned.split(Regex("\r\n|\n|\r"))
        var offsetMs = 0L
        val timedEntries = ArrayList<LyricLine>()
        val plainEntries = ArrayList<LyricLine>()

        for (rawLine in rawLines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            val offsetMatch = offsetRegex.matchEntire(line)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }

            // Skip non-time metadata tags like [ar:...], [ti:...], [al:...]
            if (line.startsWith("[") && !tagRegex.containsMatchIn(line) && line.endsWith("]")) {
                continue
            }

            val matches = tagRegex.findAll(line).toList()
            if (matches.isNotEmpty()) {
                val lyricText = tagRegex.replace(line, "").trim()
                val displayText = lyricText.ifEmpty { "♪" }
                for (m in matches) {
                    val minutes = m.groupValues[1].toLongOrNull() ?: 0L
                    val seconds = m.groupValues[2].toLongOrNull() ?: 0L
                    val fracStr = m.groupValues[3]
                    val millis = when (fracStr.length) {
                        0 -> 0L
                        1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                        else -> fracStr.take(3).toLongOrNull() ?: 0L
                    }
                    val totalMs = ((minutes * 60L + seconds) * 1000L + millis + offsetMs).coerceAtLeast(0L)
                    timedEntries.add(LyricLine(timeMs = totalMs, text = displayText))
                }
            } else {
                plainEntries.add(LyricLine(timeMs = null, text = line))
            }
        }

        return if (timedEntries.isNotEmpty()) {
            timedEntries.sortBy { it.timeMs ?: 0L }
            ParsedLyrics(lines = timedEntries, isTimed = true)
        } else {
            ParsedLyrics(lines = plainEntries, isTimed = false)
        }
    }

    /**
     * Binary search for the active lyric line at [positionMs].
     * Returns -1 if position is before the first timestamp or lyrics are untimed.
     */
    fun binarySearchActiveLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty() || lines.first().timeMs == null) return -1
        var low = 0
        var high = lines.lastIndex
        var best = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val t = lines[mid].timeMs ?: Long.MAX_VALUE
            if (t <= positionMs) {
                best = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return best
    }
}
