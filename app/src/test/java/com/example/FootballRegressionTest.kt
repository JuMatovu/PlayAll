package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.football.DateTimeCompat
import com.example.data.football.FootballCanonicalMerger
import com.example.data.football.FootballProviderHttpException
import com.example.data.football.FootballRepository
import com.example.data.football.MatchDetailParser
import com.example.data.football.OpenFootballJsonProvider
import com.example.data.football.OpenMatchdayCsvProvider
import com.example.data.football.OpenPublicFootballFixtureProvider
import com.example.data.football.parseIso8601Utc
import com.example.data.local.FootballMatchEntity
import com.example.data.local.PlayAllDatabase
import com.example.data.preferences.SettingsRepository
import com.example.ui.viewmodel.FootballSectionTab
import com.example.ui.viewmodel.FootballViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FootballRegressionTest {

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
    fun `espn provider uses single-day YYYYMMDD queries and resolves INT all scoreboard league slugs`() = runBlocking {
        val observedPaths = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                observedPaths.add(path)
                return if (path.contains("/all/scoreboard?dates=20261213")) {
                    MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "leagues": [{"id": "23", "slug": "eng.1", "name": "Premier League"}],
                          "events": [
                            {
                              "id": "77001",
                              "date": "2026-12-13T14:00:00Z",
                              "league": {"id": "23", "slug": "eng.1", "name": "Premier League"},
                              "competitions": [
                                {
                                  "venue": {"fullName": "Anfield"},
                                  "status": {"displayClock": "22'", "type": {"state": "in", "shortDetail": "22'"}},
                                  "competitors": [
                                    {"homeAway": "home", "score": "1", "team": {"id": "364", "displayName": "Liverpool"}},
                                    {"homeAway": "away", "score": "0", "team": {"id": "363", "displayName": "Chelsea"}}
                                  ]
                                }
                              ]
                            }
                          ]
                        }
                        """.trimIndent()
                    )
                } else {
                    MockResponse().setResponseCode(200).setBody("""{"leagues":[],"events":[]}""")
                }
            }
        }

        val base = server.url("/").toString()
        val provider = OpenPublicFootballFixtureProvider(
            httpClient = OkHttpClient(),
            baseUrl = base,
            openFootballProvider = OpenFootballJsonProvider(OkHttpClient(), baseRawUrl = base.trimEnd('/')),
            openMatchdayProvider = OpenMatchdayCsvProvider(OkHttpClient(), baseRawUrl = base.trimEnd('/'))
        )
        val snapshot = provider.fetchCompetitionsAndMatches(
            targetDateYyyyMmDd = "2026-12-13",
            timeZone = TimeZone.getTimeZone("UTC")
        ).getOrThrow()

        val allScoreboardReqs = observedPaths.filter { it.contains("/all/scoreboard") }
        assertTrue(allScoreboardReqs.any { it.contains("dates=20261213") })
        assertFalse(
            "Must never issue multi-day hyphenated date range query",
            allScoreboardReqs.any { Regex("dates=\\d{8}-\\d{8}").containsMatchIn(it) }
        )
        assertEquals(1, snapshot.matches.size)
        // Crucial: "all" request must resolve event competitionCode to real league slug, not "INT"
        assertEquals("eng.1", snapshot.matches.first().competitionCode)
        assertEquals("Premier League", snapshot.matches.first().competitionName)
    }

    @Test
    fun `espn summary parser extracts timeline events, lineups, venue, and broadcasters`() {
        val summaryJson = """
            {
              "header": {
                "competitions": [{
                  "competitors": [
                    {"id": "359", "homeAway": "home", "team": {"id": "359", "displayName": "Arsenal"}},
                    {"id": "363", "homeAway": "away", "team": {"id": "363", "displayName": "Chelsea"}}
                  ],
                  "broadcasts": [{"media": {"shortName": "SuperSport Premier League"}}]
                }]
              },
              "gameInfo": {
                "venue": {"fullName": "Emirates Stadium"}
              },
              "keyEvents": [
                {
                  "type": {"text": "Goal"},
                  "clock": {"displayValue": "34'"},
                  "team": {"id": "359"},
                  "shortText": "Bukayo Saka",
                  "text": "Bukayo Saka left footed shot"
                }
              ],
              "rosters": [
                {
                  "homeAway": "home",
                  "team": {"id": "359", "displayName": "Arsenal"},
                  "roster": [
                    {"athlete": {"displayName": "David Raya"}, "position": {"abbreviation": "GK"}, "jersey": "22", "starter": true}
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsed = MatchDetailParser.fromEspnSummaryJson(summaryJson)
        assertNotNull(parsed)
        assertEquals("Emirates Stadium", parsed!!.venue)
        assertEquals(listOf("SuperSport Premier League"), parsed.broadcasters)
        assertEquals(1, parsed.events.size)
        assertEquals("34'", parsed.events.first().minute)
        assertNotNull(parsed.homeLineup)
        val starters = parsed.homeLineup!!.players.filter { it.isStarter }
        assertEquals("David Raya", starters.first().name)
    }

    @Test
    fun `football provider surfaces 401, 403, 429 retry-after, html errors, and 200 error envelopes`() = runBlocking {
        val base = server.url("/").toString()
        val provider = OpenPublicFootballFixtureProvider(
            httpClient = OkHttpClient(),
            baseUrl = base,
            openFootballProvider = OpenFootballJsonProvider(OkHttpClient(), baseRawUrl = base.trimEnd('/')),
            openMatchdayProvider = OpenMatchdayCsvProvider(OkHttpClient(), baseRawUrl = base.trimEnd('/'))
        )

        // 1. HTTP 429 with Retry-After on every scoreboard endpoint -> failure preserves code 429 & Retry-After
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path.orEmpty()
                return if (p.contains("/scoreboard")) {
                    MockResponse().setResponseCode(429).addHeader("Retry-After", "45").setBody("rate limit")
                } else {
                    MockResponse().setResponseCode(404)
                }
            }
        }
        val res429 = provider.fetchCompetitionsAndMatches("2026-12-13", TimeZone.getTimeZone("UTC"))
        assertTrue(res429.isFailure)
        val ex429 = res429.exceptionOrNull() as? FootballProviderHttpException
        assertNotNull(ex429)
        assertEquals(429, ex429!!.statusCode)
        assertEquals(45, ex429.retryAfterSeconds)

        // 2. HTTP 200 carrying JSON error envelope
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path.orEmpty()
                return if (p.contains("/scoreboard")) {
                    MockResponse().setResponseCode(200).setBody("""{"code":403,"error":"Upstream quota exceeded"}""")
                } else {
                    MockResponse().setResponseCode(404)
                }
            }
        }
        val resEnv = provider.fetchCompetitionsAndMatches("2026-12-13", TimeZone.getTimeZone("UTC"))
        assertTrue(resEnv.isFailure)
        val exEnv = resEnv.exceptionOrNull() as? FootballProviderHttpException
        assertNotNull(exEnv)
        assertEquals(403, exEnv!!.statusCode)

        // 3. HTTP 200 carrying HTML error page is rejected with diagnostic warning (never crashes or inserts garbage)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path.orEmpty()
                return if (p.contains("/scoreboard")) {
                    MockResponse().setResponseCode(200).setBody("<!DOCTYPE html><html>502 Bad Gateway</html>")
                } else {
                    MockResponse().setResponseCode(404)
                }
            }
        }
        val resHtml = provider.fetchCompetitionsAndMatches("2026-12-13", TimeZone.getTimeZone("UTC")).getOrThrow()
        assertEquals(0, resHtml.matches.size)
        assertTrue(resHtml.warnings.any { it.contains("HTML", ignoreCase = true) })
    }

    @Test
    fun `openfootball json provider parses current dynamic season plus array and ft scores`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path.orEmpty()
                if (request.method == "HEAD" && p.endsWith("/2026-27/en.1.json")) {
                    return MockResponse().setResponseCode(200)
                }
                if (request.method == "GET" && p.endsWith("/2026-27/en.1.json")) {
                    return MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "name": "Premier League 2026/27",
                          "matches": [
                            {
                              "round": "Matchday 16",
                              "date": "2026-12-13",
                              "time": "16:30",
                              "team1": "Arsenal FC",
                              "team2": "Everton FC",
                              "score": {"ft": [2, 0]}
                            },
                            {
                              "round": "Matchday 17",
                              "date": "2026-12-20",
                              "time": "15:00",
                              "team1": "Chelsea",
                              "team2": "Aston Villa",
                              "score": [1, 1]
                            }
                          ]
                        }
                        """.trimIndent()
                    )
                }
                return MockResponse().setResponseCode(404)
            }
        }
        val base = server.url("/").toString().trimEnd('/')
        val provider = OpenFootballJsonProvider(OkHttpClient(), baseRawUrl = base)
        val winStart = parseIso8601Utc("2026-12-01T00:00:00Z")
        val winEnd = parseIso8601Utc("2026-12-31T23:59:59Z")
        val matches = provider.fetchSeasonMatches(winStart, winEnd)
        assertEquals(2, matches.size)
        assertEquals(2, matches[0].homeScore)
        assertEquals(0, matches[0].awayScore)
        assertEquals("FINISHED", matches[0].status)
        assertEquals(1, matches[1].homeScore)
        assertEquals(1, matches[1].awayScore)
    }

    @Test
    fun `openmatchday csv provider uses build_summary skips errored competitions and parses quoted csv commas`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path.orEmpty()
                return when {
                    p.endsWith("/build_summary.json") -> MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "season": "2026-27",
                          "leagues": [
                            {"folder": "eng.1", "league": "Premier League", "errors": [], "results": 1, "fixtures": 0},
                            {"folder": "esp.1", "league": "La Liga", "errors": ["upstream 500"], "results": 0, "fixtures": 0}
                          ]
                        }
                        """.trimIndent()
                    )
                    p.endsWith("/eng.1/results_2026-27.csv") -> MockResponse().setResponseCode(200).setBody(
                        """
                        date,time,home_team,away_team,home_goals,away_goals,venue
                        2026-12-13,17:00,"Brighton, Hove",Crystal Palace,3,1,"Amex Stadium, Brighton"
                        """.trimIndent()
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val base = server.url("/").toString().trimEnd('/')
        val provider = OpenMatchdayCsvProvider(OkHttpClient(), baseRawUrl = base)
        val winStart = parseIso8601Utc("2026-12-01T00:00:00Z")
        val winEnd = parseIso8601Utc("2026-12-31T23:59:59Z")
        val matches = provider.fetchHealthyLeagues(winStart, winEnd)
        assertEquals(1, matches.size)
        assertEquals("Brighton, Hove", matches.first().homeTeamName)
        assertEquals("Amex Stadium, Brighton", matches.first().venue)
        assertEquals(3, matches.first().homeScore)
        assertEquals("FINISHED", matches.first().status)
    }

    @Test
    fun `canonical merger deduplicates cross-provider fixtures without downgrading live scores`() {
        val espnLive = FootballMatchEntity(
            matchId = "espn_500",
            competitionCode = "eng.1",
            competitionName = "Premier League",
            homeTeamId = "ars",
            homeTeamName = "Arsenal",
            awayTeamId = "che",
            awayTeamName = "Chelsea",
            kickoffEpochMs = 1_797_180_000_000L,
            status = "LIVE",
            matchMinute = "68'",
            homeScore = 2,
            awayScore = 1,
            canonicalKey = "eng.1|2026-12-13|arsenal|chelsea",
            providerSource = "ESPN",
            updatedAt = 2000L
        )
        val staleCsv = FootballMatchEntity(
            matchId = "csv_500",
            competitionCode = "eng.1",
            competitionName = "Premier League",
            homeTeamId = "arsfc",
            homeTeamName = "Arsenal FC",
            awayTeamId = "chefc",
            awayTeamName = "Chelsea FC",
            kickoffEpochMs = 1_797_180_000_000L,
            status = "SCHEDULED",
            matchMinute = null,
            homeScore = null,
            awayScore = null,
            canonicalKey = "eng.1|2026-12-13|arsenal|chelsea",
            providerSource = "OPEN_MATCHDAY",
            updatedAt = 3000L
        )

        val merged = FootballCanonicalMerger.mergeMatches(listOf(staleCsv, espnLive))
        assertEquals(1, merged.size)
        assertEquals("LIVE", merged.first().status)
        assertEquals(2, merged.first().homeScore)
        assertEquals(1, merged.first().awayScore)
        assertEquals("68'", merged.first().matchMinute)
    }

    @Test
    fun `africa kampala UTC+3 timezone handles late-night kickoff date rollover`() {
        // 2026-12-12 21:30:00 UTC == 2026-12-13 00:30:00 Africa/Kampala
        val utcMs = parseIso8601Utc("2026-12-12T21:30:00Z")
        val kampalaTz = TimeZone.getTimeZone("Africa/Kampala")
        val utcTz = TimeZone.getTimeZone("UTC")
        assertEquals("2026-12-12", DateTimeCompat.formatYyyyMmDd(utcMs, utcTz))
        assertEquals("2026-12-13", DateTimeCompat.formatYyyyMmDd(utcMs, kampalaTz))
    }

    @Test
    fun `football viewmodel results tab and resetFilters work predictably`() = runBlocking {
        val repo = FootballRepository(context, db.footballDao(), db.liveTvDao())
        val settings = SettingsRepository(context)
        val vm = FootballViewModel(repo, settings)

        vm.selectCompetition("eng.1")
        vm.updateSearchQuery("Arsenal")
        assertEquals("eng.1", vm.selectedCompetition.first())
        assertEquals("Arsenal", vm.sportsSearchQuery.first())

        vm.resetFilters()
        assertEquals("ALL", vm.selectedCompetition.first())
        assertEquals("", vm.sportsSearchQuery.first())

        vm.selectTab(FootballSectionTab.RESULTS)
        assertEquals(FootballSectionTab.RESULTS, vm.selectedTab.first())
    }
}
