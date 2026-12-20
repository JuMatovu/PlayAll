package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.iptv.ChannelMetadataEnrichment
import com.example.data.iptv.IptvDirectoryRepository
import com.example.data.iptv.M3uParser
import com.example.data.iptv.StreamEndpointRanker
import com.example.data.local.PlayAllDatabase
import com.example.data.local.StreamEndpointMetricEntity
import com.example.data.local.StreamSourceEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveTvMultiSourceTest {

    private lateinit var context: Context
    private lateinit var db: PlayAllDatabase
    private lateinit var server: MockWebServer

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PlayAllDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer()
        server.start()
    }

    @After
    fun teardown() {
        runCatching { server.shutdown() }
        db.close()
    }

    @Test
    fun `m3u parser supports EXTGRP, romaxa country titles, cross-repo dedupe, and enrichment`() {
        val enrichment = mapOf(
            "UBCTV.ug@HD" to ChannelMetadataEnrichment(
                channelId = "UBCTV.ug",
                name = "UBC TV Uganda",
                country = "UG",
                isNsfw = false,
                categories = listOf("news", "general"),
                logoUrl = "https://img.example.com/ubc_official.png",
                feedLabel = "HD Feed",
                languageNames = "English",
                epgChannelId = "ubc.epg.ug"
            )
        )

        val romaxaM3u = """
            #EXTM3U
            #EXTGRP:Uganda
            #EXTINF:-1 tvg-id="UBCTV.ug@HD",UBC TV Kampala
            https://cdn.example.ug/ubc_hd.m3u8
            #EXTINF:-1 tvg-id="" group-title="Kenya",Citizen TV KE
            https://cdn.example.ke/citizen.m3u8
        """.trimIndent()

        val parsed = M3uParser.parse(
            rawText = romaxaM3u,
            sourceNamespace = "romaxa55",
            sourceLabel = "Romaxa55 World IPTV",
            enrichmentByChannelId = enrichment,
            existingUrlsToSkip = setOf("https://cdn.example.ke/citizen.m3u8")
        )

        // Citizen TV KE skipped by cross-repo URL deduplication
        assertEquals(1, parsed.channels.size)
        val ubc = parsed.channels.first()
        assertEquals("UG", ubc.countryCode)
        assertEquals("https://img.example.com/ubc_official.png", ubc.logoUrl)
        assertEquals("English", ubc.languageNames)
        assertEquals("ubc.epg.ug", ubc.epgChannelId)
        assertEquals("romaxa55", parsed.streams.first().repoId)
    }

    @Test
    fun `weighted endpoint ranker prioritizes user preferred then success stability speed bitrate`() {
        val chKey = "ubctv_ug"
        val slowFail = StreamSourceEntity("s1", chKey, "http://slow.example.com/1.m3u8", isHls = true, priority = 0)
        val fastGood = StreamSourceEntity("s2", chKey, "https://fast.example.com/2.m3u8", isHls = true, priority = 1)
        val pinned = StreamSourceEntity("s3", chKey, "https://pinned.example.com/3.m3u8", isHls = true, priority = 2)

        val metrics = mapOf(
            StreamEndpointRanker.urlHash(slowFail.url) to StreamEndpointMetricEntity(
                sourceUrlHash = StreamEndpointRanker.urlHash(slowFail.url),
                channelKey = chKey,
                canonicalStationId = "ubctv.ug",
                url = slowFail.url,
                successCount = 1,
                failureCount = 4,
                totalBufferEvents = 6,
                avgStartupMs = 4500L,
                stabilityScore = 0.3f,
                measuredBitrateKbps = 600,
                isUserPreferred = false
            ),
            StreamEndpointRanker.urlHash(fastGood.url) to StreamEndpointMetricEntity(
                sourceUrlHash = StreamEndpointRanker.urlHash(fastGood.url),
                channelKey = chKey,
                canonicalStationId = "ubctv.ug",
                url = fastGood.url,
                successCount = 12,
                failureCount = 0,
                totalBufferEvents = 0,
                avgStartupMs = 420L,
                stabilityScore = 0.98f,
                measuredBitrateKbps = 3500,
                isUserPreferred = false
            ),
            StreamEndpointRanker.urlHash(pinned.url) to StreamEndpointMetricEntity(
                sourceUrlHash = StreamEndpointRanker.urlHash(pinned.url),
                channelKey = chKey,
                canonicalStationId = "ubctv.ug",
                url = pinned.url,
                successCount = 5,
                failureCount = 1,
                isUserPreferred = true
            )
        )

        val ranked = StreamEndpointRanker.rankEndpoints(listOf(slowFail, fastGood, pinned), metrics)
        assertEquals(3, ranked.size)
        // Pinned explicit user preference comes first, then fastGood, then slowFail last
        assertEquals("s3", ranked[0].stream.sourceId)
        assertTrue(ranked[0].isUserPreferred)
        assertEquals("s2", ranked[1].stream.sourceId)
        assertEquals("s1", ranked[2].stream.sourceId)
        assertTrue(ranked[1].score > ranked[2].score)
    }

    @Test
    fun `iptv enrichment api fetches logos feeds guides and seeds all four repositories`() = runBlocking {
        // Order: channels.json, logos.json, feeds.json, guides.json
        server.enqueue(MockResponse().setResponseCode(200).setBody("""[{"id":"Chan.ug","name":"Uganda One","country":"UG","is_nsfw":false,"categories":["news"]}]"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""[{"channel":"Chan.ug","url":"https://img.example.com/u1.png"}]"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""[{"channel":"Chan.ug","id":"HD","name":"HD Feed","languages":["eng"]}]"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""[{"channel":"Chan.ug","feed":"HD","site_id":"chan.ug@HD"}]"""))

        val repo = IptvDirectoryRepository(
            context = context,
            liveTvDao = db.liveTvDao(),
            httpClient = OkHttpClient(),
            iptvApiBaseUrl = server.url("/").toString()
        )
        val enriched = repo.fetchFullIptvOrgEnrichmentSafe()
        val entry = enriched["Chan.ug@HD"]
        assertNotNull(entry)
        assertEquals("https://img.example.com/u1.png", entry!!.logoUrl)
        assertEquals("eng", entry.languageNames)
        assertEquals("chan.ug@HD", entry.epgChannelId)

        // Verify DEFAULT_SOURCES seeds cleanly with 4 sources (builtin, romaxa55, freetv, shovo)
        repo.ensureDefaultSourcesSeeded()
        val configs = db.liveTvDao().observeIptvSourceConfigs().first()
        assertEquals(4, configs.size)
    }
}
