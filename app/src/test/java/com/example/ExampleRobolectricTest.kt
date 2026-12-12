package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.iptv.M3uParser
import com.example.data.iptv.XmltvParser
import com.example.data.local.FavoriteChannelEntity
import com.example.data.local.PlayAllDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: PlayAllDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = androidx.room.Room.inMemoryDatabaseBuilder(context, PlayAllDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `app branding strings match exact PlayAll requirements`() {
        assertEquals("PlayAll", context.getString(R.string.app_name))
        assertEquals("PlayAll Media+ Streaming Live TV", context.getString(R.string.brand_full_title))
        assertEquals(
            "Play your music and videos offline. Watch live TV online.",
            context.getString(R.string.brand_subtitle)
        )
    }

    @Test
    fun `room catalog replacement preserves favorites across disappear and return`() = runBlocking {
        val dao = db.liveTvDao()
        val m3uInitial = """
            #EXTM3U
            #EXTINF:-1 tvg-id="UBC.ug" tvg-country="UG" group-title="News;Entertainment",UBC TV Uganda
            https://stream.example.ug/ubc.m3u8
            #EXTINF:-1 tvg-id="KidsNet.ug" tvg-country="UG" group-title="Kids",Kids Zone
            https://stream.example.ug/kids.m3u8
        """.trimIndent()

        val parsed1 = M3uParser.parse(m3uInitial)
        dao.replaceNamespaceCatalog("builtin", parsed1.channels, parsed1.streams, parsed1.categories, parsed1.crossRefs)

        val ubc = parsed1.channels.first { it.tvgId == "UBC.ug" }
        dao.upsertFavorite(
            FavoriteChannelEntity(
                channelKey = ubc.channelKey,
                addedAt = 1000L,
                channelNameSnapshot = ubc.name,
                logoSnapshot = ubc.logoUrl,
                countrySnapshot = ubc.countryCode
            )
        )

        // Simulate a directory refresh where UBC temporarily disappears
        val m3uWithoutUbc = """
            #EXTM3U
            #EXTINF:-1 tvg-id="KidsNet.ug" tvg-country="UG" group-title="Kids",Kids Zone
            https://stream.example.ug/kids.m3u8
        """.trimIndent()
        val parsed2 = M3uParser.parse(m3uWithoutUbc)
        dao.replaceNamespaceCatalog("builtin", parsed2.channels, parsed2.streams, parsed2.categories, parsed2.crossRefs)

        // Favorite record must still exist
        val favsAfterDrop = dao.observeFavorites().first()
        assertEquals(1, favsAfterDrop.size)
        assertEquals(ubc.channelKey, favsAfterDrop.first().channelKey)

        // UBC returns with updated name & URL -> favorite reconnects automatically with zero duplicates
        val m3uReturned = """
            #EXTM3U
            #EXTINF:-1 tvg-id="UBC.ug" tvg-country="UG" group-title="News",UBC TV HD
            https://stream.example.ug/ubc_hd.m3u8
            #EXTINF:-1 tvg-id="KidsNet.ug" tvg-country="UG" group-title="Kids",Kids Zone
            https://stream.example.ug/kids.m3u8
        """.trimIndent()
        val parsed3 = M3uParser.parse(m3uReturned)
        dao.replaceNamespaceCatalog("builtin", parsed3.channels, parsed3.streams, parsed3.categories, parsed3.crossRefs)

        val favChannels = dao.observeFilteredChannels("ALL", "FAVORITES", "", "UG").first()
        assertEquals(1, favChannels.size)
        assertEquals("UBC TV HD", favChannels.first().channel.name)
        assertEquals("https://stream.example.ug/ubc_hd.m3u8", favChannels.first().streams.first().url)
    }

    @Test
    fun `xmltv parser extracts programs and normalizes timezone`() {
        val xml = """
            <tv>
              <programme start="20261212180000 +0300" stop="20261212190000 +0300" channel="UBC.ug">
                <title>Evening News</title>
                <desc>Top stories from Kampala.</desc>
              </programme>
            </tv>
        """.trimIndent()
        val programs = XmltvParser.parse(xml, sourceId = "test_src")
        assertEquals(1, programs.size)
        assertEquals("UBC.ug", programs.first().channelId)
        assertEquals("Evening News", programs.first().title)
        assertTrue(programs.first().endEpochMs > programs.first().startEpochMs)
        assertNotNull(programs.first().description)
    }
}
