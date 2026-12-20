package com.example

import com.example.data.iptv.M3uParser
import com.example.data.media.LrcParser
import com.example.data.media.isMatchingMediaFile
import com.example.data.media.resolveFolderFromPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayAllParsersTest {

    @Test
    fun `m3u parser handles BOM, CRLF, quoted commas, multi-groups, feed variants, and NSFW filtering`() {
        val sample = "\uFEFF#EXTM3U\r\n" +
            "# Comment line\r\n" +
            "#EXTINF:-1 tvg-id=\"NTV.ug@SD\" tvg-logo=\"https://img.example/ntv.png\" group-title=\"News;Entertainment\",NTV, Uganda\r\n" +
            "https://live.example.ug/ntv_sd.m3u8\r\n" +
            "#EXTINF:-1 tvg-id=\"NTV.ug@HD\" group-title=\"News\",NTV Uganda HD\r\n" +
            "https://live.example.ug/ntv_hd.m3u8\r\n" +
            "#EXTINF:-1 tvg-id=\"NTV.ug@SD\" group-title=\"News\",NTV Duplicate URL\r\n" +
            "https://live.example.ug/ntv_sd.m3u8\r\n" +
            "#EXTINF:-1 tvg-id=\"Adult.xx\" nsfw=\"1\" group-title=\"XXX\",Adult Channel\r\n" +
            "https://adult.example/stream.m3u8\r\n" +
            "#EXTINF:-1 tvg-id=\"BadScheme\",Unsafe File Stream\r\n" +
            "file:///etc/passwd\r\n"

        val result = M3uParser.parse(sample)
        assertFalse(result.isHlsMediaPlaylist)
        assertFalse(result.isInvalidHtmlOrEmpty)
        assertEquals(2, result.channels.size) // SD and HD preserved as distinct feed variants
        assertEquals(1, result.adultExcludedCount)
        assertEquals(2, result.skippedCount) // 1 duplicate URL + 1 unsafe file:// URL

        val sd = result.channels.first { it.feedId == "SD" }
        assertEquals("NTV, Uganda", sd.name)
        assertEquals("UG", sd.countryCode)
        val sdCategories = result.crossRefs.filter { it.channelKey == sd.channelKey }.map { it.categoryId }.toSet()
        assertTrue(sdCategories.contains("news"))
        assertTrue(sdCategories.contains("entertainment"))
    }

    @Test
    fun `m3u parser rejects HLS media manifest and HTML error pages`() {
        val hlsManifest = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:100
            segment100.ts
        """.trimIndent()
        val hlsRes = M3uParser.parse(hlsManifest)
        assertTrue(hlsRes.isHlsMediaPlaylist)
        assertTrue(hlsRes.channels.isEmpty())

        val htmlError = "<!DOCTYPE html><html><body>502 Bad Gateway</body></html>"
        val htmlRes = M3uParser.parse(htmlError)
        assertTrue(htmlRes.isInvalidHtmlOrEmpty)
    }

    @Test
    fun `synthetic 10000 entry catalog parses cleanly within budget`() {
        val sb = StringBuilder(600_000)
        sb.append("#EXTM3U\n")
        for (i in 1..10_000) {
            sb.append("#EXTINF:-1 tvg-id=\"Chan$i.ug\" group-title=\"News\",Station $i\n")
            sb.append("https://cdn.example.com/live/chan_$i/index.m3u8\n")
        }
        val start = System.currentTimeMillis()
        val res = M3uParser.parse(sb.toString())
        val elapsed = System.currentTimeMillis() - start
        assertEquals(10_000, res.channels.size)
        assertTrue("10k parse took ${elapsed}ms", elapsed < 5000L)
    }

    @Test
    fun `lrc parser handles multi-timestamps, offset, fractional seconds, and binary search`() {
        val lrc = """
            [ar:Test Artist]
            [offset:500]
            [00:05.00]First line
            [00:10.50][00:30.00]Chorus line
            [00:20.250]Bridge line
        """.trimIndent()

        val parsed = LrcParser.parse(lrc)
        assertTrue(parsed.isTimed)
        assertEquals(4, parsed.lines.size)
        // 5000ms + 500ms offset = 5500ms
        assertEquals(5500L, parsed.lines[0].timeMs)
        assertEquals(0, LrcParser.binarySearchActiveLineIndex(parsed.lines, 6000L))
        assertEquals(1, LrcParser.binarySearchActiveLineIndex(parsed.lines, 15000L))
        assertEquals(2, LrcParser.binarySearchActiveLineIndex(parsed.lines, 25000L))
        assertEquals(3, LrcParser.binarySearchActiveLineIndex(parsed.lines, 35000L))
    }

    @Test
    fun `lrc parser preserves plain lyrics without fake timing`() {
        val plain = "Line one without timing\nLine two without timing"
        val parsed = LrcParser.parse(plain)
        assertFalse(parsed.isTimed)
        assertEquals(2, parsed.lines.size)
        assertEquals(null, parsed.lines.first().timeMs)
    }

    @Test
    fun `media folder extractor and extension filter structure device files accurately`() {
        assertEquals("Downloads", resolveFolderFromPath("Download/Downloads/", isRelativePath = true, fallback = "Device Audio"))
        assertEquals("Movies", resolveFolderFromPath("/storage/emulated/0/Movies/trailer.mp4", isRelativePath = false, fallback = "Device Videos"))
        assertEquals("Device Audio", resolveFolderFromPath("", isRelativePath = true, fallback = "Device Audio"))

        assertTrue(isMatchingMediaFile("application/octet-stream", "track01.mp3", isVideo = false))
        assertTrue(isMatchingMediaFile("audio/flac", "lossless.bin", isVideo = false))
        assertFalse(isMatchingMediaFile("image/jpeg", "cover.jpg", isVideo = false))

        assertTrue(isMatchingMediaFile("", "holiday_clip.mkv", isVideo = true))
        assertTrue(isMatchingMediaFile("video/mp4", "clip", isVideo = true))
        assertFalse(isMatchingMediaFile("audio/mpeg", "song.mp3", isVideo = true))
    }
}
