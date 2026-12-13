package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.football.OpenPublicFootballFixtureProvider
import com.example.data.football.buildUtcDateWindowParam
import com.example.data.football.parseIso8601Utc
import com.example.data.iptv.M3uParser
import com.example.data.local.CategoryEntity
import com.example.data.local.ChannelCategoryCrossRef
import com.example.data.local.FavoriteChannelEntity
import com.example.data.local.FavoriteTeamEntity
import com.example.data.local.FootballCompetitionEntity
import com.example.data.local.FootballMatchEntity
import com.example.data.local.MatchHighlightEntity
import com.example.data.local.MatchReminderEntity
import com.example.data.local.MatchStreamEntity
import com.example.data.local.PlayAllDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FootballProvidersTest {

    private lateinit var context: Context
    private lateinit var db: PlayAllDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PlayAllDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `scoreboard json parser maps live halftime and scheduled fixtures accurately`() {
        val sampleJson = """
            {
              "leagues": [
                {
                  "name": "Premier League",
                  "logos": [{"href": "https://cdn.example.com/epl.png"}]
                }
              ],
              "events": [
                {
                  "id": "1001",
                  "date": "2026-12-12T17:30:00Z",
                  "competitions": [
                    {
                      "venue": {"fullName": "Emirates Stadium"},
                      "status": {
                        "displayClock": "67'",
                        "type": {"state": "in", "shortDetail": "67'"}
                      },
                      "competitors": [
                        {
                          "homeAway": "home",
                          "score": "2",
                          "team": {"id": "359", "displayName": "Arsenal", "logo": "https://cdn.example.com/ars.png"}
                        },
                        {
                          "homeAway": "away",
                          "score": "1",
                          "team": {"id": "363", "displayName": "Chelsea", "logo": "https://cdn.example.com/che.png"}
                        }
                      ]
                    }
                  ]
                },
                {
                  "id": "1002",
                  "date": "2026-12-12T20:00:00Z",
                  "competitions": [
                    {
                      "status": {
                        "displayClock": "",
                        "type": {"state": "pre", "shortDetail": "12/12 - 8:00 PM"}
                      },
                      "competitors": [
                        {
                          "homeAway": "home",
                          "score": "0",
                          "team": {"id": "364", "displayName": "Liverpool"}
                        },
                        {
                          "homeAway": "away",
                          "score": "0",
                          "team": {"id": "360", "displayName": "Manchester United"}
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val provider = OpenPublicFootballFixtureProvider()
        val matches = provider.parseScoreboardJson(sampleJson, "eng.1", "Premier League", 12345L)
        assertEquals(2, matches.size)

        val live = matches[0]
        assertEquals("espn_1001", live.matchId)
        assertEquals("LIVE", live.status)
        assertEquals("67'", live.matchMinute)
        assertEquals(2, live.homeScore)
        assertEquals(1, live.awayScore)
        assertEquals("Arsenal", live.homeTeamName)
        assertEquals("Chelsea", live.awayTeamName)
        assertTrue(live.kickoffEpochMs > 0L)

        val upcoming = matches[1]
        assertEquals("SCHEDULED", upcoming.status)
        assertEquals(null, upcoming.homeScore)
        assertEquals(null, upcoming.awayScore)
    }

    @Test
    fun `standings json parser orders clubs by rank and extracts points`() {
        val sampleStandings = """
            {
              "name": "English Premier League",
              "children": [
                {
                  "standings": {
                    "entries": [
                      {
                        "team": {"id": "364", "displayName": "Liverpool"},
                        "stats": [
                          {"name": "rank", "value": 2},
                          {"name": "gamesPlayed", "value": 15},
                          {"name": "wins", "value": 10},
                          {"name": "ties", "value": 3},
                          {"name": "losses", "value": 2},
                          {"name": "pointDifferential", "value": 18},
                          {"name": "points", "value": 33}
                        ]
                      },
                      {
                        "team": {"id": "359", "displayName": "Arsenal"},
                        "stats": [
                          {"name": "rank", "value": 1},
                          {"name": "gamesPlayed", "value": 15},
                          {"name": "wins", "value": 11},
                          {"name": "ties", "value": 2},
                          {"name": "losses", "value": 2},
                          {"name": "pointDifferential", "value": 21},
                          {"name": "points", "value": 35}
                        ]
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val provider = OpenPublicFootballFixtureProvider()
        val rows = provider.parseStandingsJson(sampleStandings, "eng.1")
        assertEquals(2, rows.size)
        assertEquals("Arsenal", rows[0].teamName)
        assertEquals(1, rows[0].position)
        assertEquals(35, rows[0].points)
        assertEquals(21, rows[0].goalDiff)
        assertEquals("Liverpool", rows[1].teamName)
    }

    @Test
    fun `match verifiedStreams strictly blocks unauthorized unverified and non-http streams`() = runBlocking {
        val dao = db.footballDao()
        val match = FootballMatchEntity(
            matchId = "espn_999",
            competitionCode = "eng.1",
            competitionName = "Premier League",
            homeTeamId = "team_1",
            homeTeamName = "Team A",
            awayTeamId = "team_2",
            awayTeamName = "Team B",
            kickoffEpochMs = 1_800_000_000_000L,
            status = "LIVE",
            matchMinute = "45'",
            homeScore = 1,
            awayScore = 0,
            updatedAt = 100L
        )
        val streams = listOf(
            MatchStreamEntity("s1", "espn_999", "Bad Unauth", "HLS", "https://cdn.example.com/a.m3u8", isAuthorized = false, isVerified = true, priority = 0),
            MatchStreamEntity("s2", "espn_999", "Bad Unverified", "HLS", "https://cdn.example.com/b.m3u8", isAuthorized = true, isVerified = false, priority = 1),
            MatchStreamEntity("s3", "espn_999", "Bad Scheme", "HLS", "javascript:alert(1)", isAuthorized = true, isVerified = true, priority = 2),
            MatchStreamEntity("s4", "espn_999", "Official DASH", "MPEG_DASH", "https://cdn.example.com/live.mpd", qualityLabel = "1080p", isAuthorized = true, isVerified = true, priority = 3)
        )

        dao.replaceFixturesSnapshot(
            competitions = listOf(FootballCompetitionEntity("eng.1", "Premier League")),
            matches = listOf(match),
            streams = streams,
            highlights = listOf(MatchHighlightEntity("h1", "espn_999", "1st Half Highlights", "https://youtube.com/watch?v=abc", null, "Official", "3:12", 1000L))
        )

        val observed = dao.observeMatches("eng.1").first()
        assertEquals(1, observed.size)
        val verified = observed.first().verifiedStreams
        assertEquals(1, verified.size)
        assertEquals("s4", verified.first().streamId)
        assertEquals("MPEG_DASH", verified.first().streamType)
        assertEquals(1, observed.first().highlights.size)
    }

    @Test
    fun `merging iptv-org sports playlist preserves non-sports channels and favorites`() = runBlocking {
        val liveDao = db.liveTvDao()
        val initialNews = M3uParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="News.ug" tvg-country="UG" group-title="News",Uganda News
            https://news.example.ug/live.m3u8
            """.trimIndent()
        )
        liveDao.replaceNamespaceCatalog("builtin", initialNews.channels, initialNews.streams, initialNews.categories, initialNews.crossRefs)
        val newsCh = initialNews.channels.first()
        liveDao.upsertFavorite(FavoriteChannelEntity(newsCh.channelKey, 500L, newsCh.name, null, newsCh.countryCode))

        val sportsParsed = M3uParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="Sports1.int" tvg-country="GB" group-title="Sports",World Football TV
            https://sports.example.com/feed.m3u8
            """.trimIndent()
        )
        val refs = sportsParsed.channels.map { ChannelCategoryCrossRef(it.channelKey, "sports") }
        liveDao.mergeSportsCatalog(
            channels = sportsParsed.channels.map { it.copy(primaryGroup = "Sports") },
            streams = sportsParsed.streams,
            categories = listOf(CategoryEntity("sports", "Sports")),
            crossRefs = refs
        )

        val sportsList = liveDao.observeFilteredChannels("ALL", "sports", "", "UG").first()
        assertEquals(1, sportsList.size)
        assertEquals("World Football TV", sportsList.first().channel.name)

        // News channel & favorite must remain intact
        val favs = liveDao.observeFavorites().first()
        assertEquals(1, favs.size)
        assertEquals(newsCh.channelKey, favs.first().channelKey)
    }

    @Test
    fun `favorite teams and match reminders persist cleanly in FootballDao`() = runBlocking {
        val dao = db.footballDao()
        dao.upsertFavoriteTeam(FavoriteTeamEntity("team_359", "Arsenal", null, 100L))
        assertTrue(dao.isFavoriteTeam("team_359"))
        assertEquals(1, dao.observeFavoriteTeams().first().size)

        dao.upsertReminder(MatchReminderEntity("m1", "Arsenal vs Chelsea", "Premier League", 2000L, 1100L, true))
        assertEquals(1, dao.observeReminders().first().size)

        dao.removeFavoriteTeam("team_359")
        dao.removeReminder("m1")
        assertTrue(dao.observeFavoriteTeams().first().isEmpty())
        assertTrue(dao.observeReminders().first().isEmpty())
    }

    @Test
    fun `iso8601 utc parser handles Z, offset, minute-only, and fractional timestamps reliably`() {
        val zSecs = parseIso8601Utc("2026-12-12T17:30:00Z")
        val zMins = parseIso8601Utc("2026-12-12T17:30Z")
        val offset = parseIso8601Utc("2026-12-12T17:30:00+00:00")
        val micros = parseIso8601Utc("2026-12-12T17:30:00.123456+00:00")

        assertTrue(zSecs > 0L)
        assertEquals(zSecs, zMins)
        assertEquals(zSecs, offset)
        assertEquals(zSecs + 123L, micros)

        val window = buildUtcDateWindowParam(zSecs)
        assertTrue("Expected YYYYMMDD-YYYYMMDD format, got $window", Regex("\\d{8}-\\d{8}").matches(window))
    }

    @Test
    fun `sports_m3u namespace survives index_m3u builtin catalog refresh`() = runBlocking {
        val liveDao = db.liveTvDao()
        val sportsParsed = M3uParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="SportsTV.int" tvg-country="GB" group-title="Sports",Premier Sports
            https://sports.example.com/live.m3u8
            """.trimIndent(),
            sourceNamespace = "sports_m3u"
        )
        val refs = sportsParsed.channels.map { ChannelCategoryCrossRef(it.channelKey, "sports") }
        liveDao.mergeSportsCatalog(
            namespace = "sports_m3u",
            channels = sportsParsed.channels.map { it.copy(primaryGroup = "Sports", sourceNamespace = "sports_m3u") },
            streams = sportsParsed.streams.map { it.copy(sourceNamespace = "sports_m3u") },
            categories = listOf(CategoryEntity("sports", "Sports")),
            crossRefs = refs
        )

        // Simulate subsequent index.m3u ("builtin") catalog sync
        val builtinParsed = M3uParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="News.ug" tvg-country="UG" group-title="News",UBC TV
            https://news.example.ug/ubc.m3u8
            """.trimIndent(),
            sourceNamespace = "builtin"
        )
        liveDao.replaceNamespaceCatalog(
            namespace = "builtin",
            channels = builtinParsed.channels,
            streams = builtinParsed.streams,
            categories = builtinParsed.categories,
            crossRefs = builtinParsed.crossRefs
        )

        val sportsList = liveDao.observeFilteredChannels("ALL", "sports", "", "UG").first()
        assertEquals(1, sportsList.size)
        assertEquals("Premier Sports", sportsList.first().channel.name)
    }

    @Test
    fun `empty remote fixture snapshot preserves previously cached matches`() = runBlocking {
        val dao = db.footballDao()
        val match = FootballMatchEntity(
            matchId = "espn_777",
            competitionCode = "eng.1",
            competitionName = "Premier League",
            homeTeamId = "team_1",
            homeTeamName = "Arsenal",
            awayTeamId = "team_2",
            awayTeamName = "Chelsea",
            kickoffEpochMs = 1_800_000_000_000L,
            status = "SCHEDULED",
            matchMinute = null,
            homeScore = null,
            awayScore = null,
            updatedAt = 100L
        )
        dao.replaceFixturesSnapshot(
            competitions = listOf(FootballCompetitionEntity("eng.1", "Premier League")),
            matches = listOf(match),
            streams = emptyList(),
            highlights = emptyList()
        )
        // Remote fetch returns empty match list
        dao.replaceFixturesSnapshot(
            competitions = OpenPublicFootballFixtureProvider.defaultEntities(),
            matches = emptyList(),
            streams = emptyList(),
            highlights = emptyList()
        )
        val cached = dao.observeMatches("eng.1").first()
        assertEquals(1, cached.size)
        assertEquals("espn_777", cached.first().match.matchId)
        assertTrue(dao.observeCompetitions().first().size >= 8)
    }
}
