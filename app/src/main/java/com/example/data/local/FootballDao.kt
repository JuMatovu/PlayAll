package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface FootballDao {

    @Query("SELECT * FROM football_competitions ORDER BY sortOrder ASC, name ASC")
    fun observeCompetitions(): Flow<List<FootballCompetitionEntity>>

    @Transaction
    @Query(
        """
        SELECT * FROM football_matches
        WHERE (:competitionCode = 'ALL' OR competitionCode = :competitionCode)
        ORDER BY
          CASE status
            WHEN 'LIVE' THEN 0
            WHEN 'HALFTIME' THEN 1
            WHEN 'SCHEDULED' THEN 2
            WHEN 'FINISHED' THEN 3
            ELSE 4
          END,
          kickoffEpochMs ASC
        """
    )
    fun observeMatches(competitionCode: String): Flow<List<MatchWithBroadcasts>>

    @Transaction
    @Query("SELECT * FROM football_matches WHERE matchId = :matchId LIMIT 1")
    suspend fun getMatchWithBroadcasts(matchId: String): MatchWithBroadcasts?

    @Query("SELECT * FROM football_matches")
    suspend fun getAllMatchesSnapshot(): List<FootballMatchEntity>

    @Query("UPDATE football_matches SET detailJson = :detailJson, broadcasterSummary = COALESCE(:broadcasterSummary, broadcasterSummary) WHERE matchId = :matchId")
    suspend fun updateMatchDetails(matchId: String, detailJson: String?, broadcasterSummary: String?)

    @Query("SELECT * FROM football_sync_state WHERE scopeKey = :scopeKey LIMIT 1")
    fun observeSyncState(scopeKey: String = "all_matches"): Flow<FootballSyncStateEntity?>

    @Query("SELECT * FROM football_sync_state WHERE scopeKey = :scopeKey LIMIT 1")
    suspend fun getSyncState(scopeKey: String = "all_matches"): FootballSyncStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncState(state: FootballSyncStateEntity)

    @Query(
        """
        SELECT * FROM league_standings
        WHERE competitionCode = :competitionCode
        ORDER BY position ASC
        """
    )
    fun observeStandings(competitionCode: String): Flow<List<LeagueStandingEntity>>

    @Query("SELECT * FROM match_highlights ORDER BY publishedEpochMs DESC")
    fun observeHighlights(): Flow<List<MatchHighlightEntity>>

    @Query("SELECT * FROM sports_channel_health")
    fun observeChannelHealth(): Flow<List<SportsChannelHealthEntity>>

    @Query("SELECT * FROM favorite_teams ORDER BY addedAt DESC")
    fun observeFavoriteTeams(): Flow<List<FavoriteTeamEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorite_teams WHERE teamId = :teamId)")
    suspend fun isFavoriteTeam(teamId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavoriteTeam(team: FavoriteTeamEntity)

    @Query("DELETE FROM favorite_teams WHERE teamId = :teamId")
    suspend fun removeFavoriteTeam(teamId: String)

    @Query("SELECT * FROM match_reminders WHERE isEnabled = 1 ORDER BY kickoffEpochMs ASC")
    fun observeReminders(): Flow<List<MatchReminderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReminder(reminder: MatchReminderEntity)

    @Query("DELETE FROM match_reminders WHERE matchId = :matchId")
    suspend fun removeReminder(matchId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCompetitions(items: List<FootballCompetitionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMatches(items: List<FootballMatchEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMatchStreams(items: List<MatchStreamEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStandings(items: List<LeagueStandingEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHighlights(items: List<MatchHighlightEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannelHealth(items: List<SportsChannelHealthEntity>)

    @Query("DELETE FROM football_matches")
    suspend fun clearMatches()

    @Query("DELETE FROM match_streams")
    suspend fun clearMatchStreams()

    @Query("DELETE FROM league_standings WHERE competitionCode = :competitionCode")
    suspend fun clearStandingsForCompetition(competitionCode: String)

    @Query("DELETE FROM match_highlights")
    suspend fun clearHighlights()

    @Transaction
    suspend fun replaceFixturesSnapshot(
        competitions: List<FootballCompetitionEntity>,
        matches: List<FootballMatchEntity>,
        streams: List<MatchStreamEntity>,
        highlights: List<MatchHighlightEntity>
    ) {
        if (competitions.isNotEmpty()) insertCompetitions(competitions)
        if (matches.isNotEmpty()) {
            val existingDetails = getAllMatchesSnapshot()
                .filter { !it.detailJson.isNullOrBlank() }
                .associate { it.matchId to (it.detailJson to it.broadcasterSummary) }
            val mergedWithCachedDetails = matches.map { m ->
                val cached = existingDetails[m.matchId]
                if (cached != null && m.detailJson.isNullOrBlank()) {
                    m.copy(
                        detailJson = cached.first,
                        broadcasterSummary = m.broadcasterSummary ?: cached.second
                    )
                } else m
            }
            clearMatchStreams()
            clearMatches()
            mergedWithCachedDetails.chunked(300).forEach { insertMatches(it) }
            if (streams.isNotEmpty()) streams.chunked(300).forEach { insertMatchStreams(it) }
        } else if (streams.isNotEmpty()) {
            clearMatchStreams()
            streams.chunked(300).forEach { insertMatchStreams(it) }
        }
        if (highlights.isNotEmpty()) {
            clearHighlights()
            insertHighlights(highlights)
        }
    }

    @Transaction
    suspend fun replaceStandings(competitionCode: String, rows: List<LeagueStandingEntity>) {
        clearStandingsForCompetition(competitionCode)
        if (rows.isNotEmpty()) insertStandings(rows)
    }
}
