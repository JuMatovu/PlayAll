package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LiveTvDao {

    @Transaction
    @Query(
        """
        SELECT c.* FROM channels c
        WHERE c.isAdult = 0
          AND (:countryCode = 'ALL' OR c.countryCode = :countryCode)
          AND (:searchQuery = '' OR c.name LIKE '%' || :searchQuery || '%' OR c.countryName LIKE '%' || :searchQuery || '%')
          AND (:categoryId = 'ALL' OR (
                :categoryId = 'FAVORITES' AND EXISTS (
                    SELECT 1 FROM favorite_channels f
                    WHERE f.channelKey = c.channelKey
                       OR (f.canonicalStationId IS NOT NULL AND f.canonicalStationId != '' AND f.canonicalStationId = c.canonicalStationId)
                )
          ) OR (
                :categoryId != 'FAVORITES' AND EXISTS (
                    SELECT 1 FROM channel_category_cross_ref r
                    WHERE r.channelKey = c.channelKey AND r.categoryId = :categoryId
                )
          ))
        ORDER BY
          CASE WHEN c.countryCode = :preferredCountry THEN 0 ELSE 1 END,
          c.name COLLATE NOCASE ASC
        """
    )
    fun observeFilteredChannels(
        countryCode: String,
        categoryId: String,
        searchQuery: String,
        preferredCountry: String
    ): Flow<List<ChannelWithStreams>>

    @Transaction
    @Query(
        """
        SELECT c.* FROM channels c
        WHERE c.isAdult = 0 AND c.name LIKE '%' || :query || '%'
        ORDER BY c.name COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    suspend fun searchChannels(query: String, limit: Int = 25): List<ChannelWithStreams>

    @Transaction
    @Query("SELECT * FROM channels WHERE channelKey = :channelKey LIMIT 1")
    suspend fun getChannelByKey(channelKey: String): ChannelWithStreams?

    @Transaction
    @Query("SELECT * FROM channels WHERE canonicalStationId = :canonicalStationId AND canonicalStationId != ''")
    suspend fun getChannelsByCanonicalId(canonicalStationId: String): List<ChannelWithStreams>

    @Transaction
    @Query("SELECT * FROM channels WHERE isAdult = 0 ORDER BY name COLLATE NOCASE ASC LIMIT :limit")
    suspend fun getTopChannels(limit: Int = 60): List<ChannelWithStreams>

    @Query("SELECT url FROM stream_sources WHERE sourceNamespace != :excludeNamespace")
    suspend fun getAllStreamUrlsExcludingNamespace(excludeNamespace: String): List<String>

    @Query(
        """
        SELECT countryCode, countryName, COUNT(*) as channelCount
        FROM channels
        WHERE isAdult = 0 AND countryCode != ''
        GROUP BY countryCode
        ORDER BY CASE WHEN countryCode = :preferredCountry THEN 0 ELSE 1 END, countryName COLLATE NOCASE ASC
        """
    )
    fun observeCountries(preferredCountry: String): Flow<List<CountryOption>>

    @Query("SELECT COUNT(*) FROM channels WHERE isAdult = 0")
    fun observeTotalChannelCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM channels WHERE sourceNamespace = :namespace AND isAdult = 0")
    suspend fun countChannelsInNamespace(namespace: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM channel_category_cross_ref r
        INNER JOIN channels c ON c.channelKey = r.channelKey
        WHERE r.categoryId = :categoryId AND c.isAdult = 0
        """
    )
    suspend fun countChannelsInCategory(categoryId: String): Int

    @Query("SELECT * FROM favorite_channels ORDER BY addedAt DESC")
    fun observeFavorites(): Flow<List<FavoriteChannelEntity>>

    @Query("SELECT channelKey FROM favorite_channels")
    fun observeFavoriteKeys(): Flow<List<String>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorite_channels WHERE channelKey = :channelKey)")
    suspend fun isFavorite(channelKey: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorite(favorite: FavoriteChannelEntity)

    @Query("DELETE FROM favorite_channels WHERE channelKey = :channelKey")
    suspend fun removeFavorite(channelKey: String)

    @Query("DELETE FROM favorite_channels")
    suspend fun clearAllFavorites()

    @Query("SELECT * FROM watch_history ORDER BY watchedAt DESC LIMIT 20")
    fun observeWatchHistory(): Flow<List<WatchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchHistory(entry: WatchHistoryEntity)

    @Query("DELETE FROM watch_history")
    suspend fun clearWatchHistory()

    @Query("SELECT * FROM directory_sync_state WHERE sourceKey = :sourceKey LIMIT 1")
    fun observeSyncState(sourceKey: String): Flow<DirectorySyncStateEntity?>

    @Query("SELECT * FROM directory_sync_state WHERE sourceKey = :sourceKey LIMIT 1")
    suspend fun getSyncState(sourceKey: String): DirectorySyncStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncState(state: DirectorySyncStateEntity)

    // Multi-source IPTV config
    @Query("SELECT * FROM iptv_source_configs ORDER BY sourceId ASC")
    fun observeIptvSourceConfigs(): Flow<List<IptvSourceConfigEntity>>

    @Query("SELECT * FROM iptv_source_configs ORDER BY sourceId ASC")
    suspend fun getIptvSourceConfigs(): List<IptvSourceConfigEntity>

    @Query("SELECT * FROM iptv_source_configs WHERE sourceId = :sourceId LIMIT 1")
    suspend fun getIptvSourceConfig(sourceId: String): IptvSourceConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIptvSourceConfig(config: IptvSourceConfigEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIptvSourceConfigsIfAbsent(configs: List<IptvSourceConfigEntity>)

    // Weighted endpoint ranking & Remember this source
    @Query("SELECT * FROM stream_endpoint_metrics WHERE channelKey = :channelKey OR (canonicalStationId != '' AND canonicalStationId = :canonicalStationId)")
    suspend fun getEndpointMetrics(channelKey: String, canonicalStationId: String): List<StreamEndpointMetricEntity>

    @Query("SELECT * FROM stream_endpoint_metrics WHERE sourceUrlHash = :urlHash LIMIT 1")
    suspend fun getEndpointMetricByHash(urlHash: String): StreamEndpointMetricEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEndpointMetric(metric: StreamEndpointMetricEntity)

    @Query("UPDATE stream_endpoint_metrics SET isUserPreferred = 0 WHERE channelKey = :channelKey")
    suspend fun clearPreferredEndpointForChannel(channelKey: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannels(channels: List<ChannelEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStreams(streams: List<StreamSourceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(categories: List<CategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategoryCrossRefs(refs: List<ChannelCategoryCrossRef>)

    @Query("DELETE FROM stream_sources WHERE sourceNamespace = :namespace")
    suspend fun deleteStreamsByNamespace(namespace: String)

    @Query("DELETE FROM channel_category_cross_ref WHERE channelKey IN (SELECT channelKey FROM channels WHERE sourceNamespace = :namespace)")
    suspend fun deleteCrossRefsByNamespace(namespace: String)

    @Query("DELETE FROM channels WHERE sourceNamespace = :namespace")
    suspend fun deleteChannelsByNamespace(namespace: String)

    @Query("SELECT channelKey FROM channels WHERE tvgId = :tvgId")
    suspend fun findChannelKeysByTvgId(tvgId: String): List<String>

    @Query("SELECT channelKey FROM stream_sources WHERE url = :url")
    suspend fun findChannelKeysByStreamUrl(url: String): List<String>

    @Transaction
    suspend fun replaceNamespaceCatalog(
        namespace: String,
        channels: List<ChannelEntity>,
        streams: List<StreamSourceEntity>,
        categories: List<CategoryEntity>,
        crossRefs: List<ChannelCategoryCrossRef>
    ) {
        deleteCrossRefsByNamespace(namespace)
        deleteStreamsByNamespace(namespace)
        deleteChannelsByNamespace(namespace)
        if (categories.isNotEmpty()) insertCategories(categories)
        channels.chunked(500).forEach { insertChannels(it) }
        streams.chunked(500).forEach { insertStreams(it) }
        crossRefs.chunked(500).forEach { insertCategoryCrossRefs(it) }
    }

    @Transaction
    suspend fun mergeSportsCatalog(
        namespace: String = "sports_m3u",
        channels: List<ChannelEntity>,
        streams: List<StreamSourceEntity>,
        categories: List<CategoryEntity>,
        crossRefs: List<ChannelCategoryCrossRef>
    ) {
        if (channels.isNotEmpty()) {
            deleteCrossRefsByNamespace(namespace)
            deleteStreamsByNamespace(namespace)
            deleteChannelsByNamespace(namespace)
        }
        if (categories.isNotEmpty()) insertCategories(categories)
        channels.chunked(500).forEach { insertChannels(it) }
        streams.chunked(500).forEach { insertStreams(it) }
        crossRefs.chunked(500).forEach { insertCategoryCrossRefs(it) }
    }

    @Query("SELECT * FROM user_playlists ORDER BY lastSyncedAt DESC")
    fun observeUserPlaylists(): Flow<List<UserPlaylistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUserPlaylist(playlist: UserPlaylistEntity)

    @Query("DELETE FROM user_playlists WHERE id = :id")
    suspend fun deleteUserPlaylist(id: String)

    @Query("SELECT * FROM xmltv_sources ORDER BY lastSyncedAt DESC")
    fun observeXmltvSources(): Flow<List<XmltvSourceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertXmltvSource(source: XmltvSourceEntity)

    @Query("DELETE FROM xmltv_sources WHERE id = :id")
    suspend fun deleteXmltvSource(id: String)

    @Query("DELETE FROM xmltv_programs WHERE sourceId = :sourceId")
    suspend fun deleteProgramsBySource(sourceId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrograms(programs: List<XmltvProgramEntity>)

    @Transaction
    suspend fun replaceXmltvPrograms(source: XmltvSourceEntity, programs: List<XmltvProgramEntity>) {
        deleteProgramsBySource(source.id)
        upsertXmltvSource(source)
        programs.chunked(500).forEach { insertPrograms(it) }
    }

    @Query(
        """
        SELECT * FROM xmltv_programs
        WHERE channelId = :channelId AND endEpochMs > :nowEpochMs
        ORDER BY startEpochMs ASC
        LIMIT 2
        """
    )
    suspend fun getCurrentAndNextPrograms(channelId: String, nowEpochMs: Long): List<XmltvProgramEntity>

    @Query(
        """
        SELECT * FROM xmltv_programs
        WHERE channelId IN (:channelIds) AND endEpochMs >= :rangeStartMs AND startEpochMs <= :rangeEndMs
        ORDER BY startEpochMs ASC
        """
    )
    suspend fun getProgramsForChannelsInRange(
        channelIds: List<String>,
        rangeStartMs: Long,
        rangeEndMs: Long
    ): List<XmltvProgramEntity>

    @Query(
        """
        SELECT * FROM xmltv_programs
        WHERE endEpochMs >= :rangeStartMs AND startEpochMs <= :rangeEndMs
        ORDER BY channelId ASC, startEpochMs ASC
        LIMIT 2000
        """
    )
    suspend fun getAllProgramsInRange(rangeStartMs: Long, rangeEndMs: Long): List<XmltvProgramEntity>

    @Query("SELECT * FROM xmltv_reminders ORDER BY startEpochMs ASC")
    fun observeXmltvReminders(): Flow<List<XmltvProgramReminderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertXmltvReminder(reminder: XmltvProgramReminderEntity)

    @Query("DELETE FROM xmltv_reminders WHERE programReminderKey = :key")
    suspend fun removeXmltvReminder(key: String)
}

@Dao
interface LocalMediaDao {

    @Query("SELECT * FROM video_progress WHERE isPrivateVault = 0 AND positionMs > 3000 AND durationMs > 0 ORDER BY updatedAt DESC LIMIT 12")
    fun observeContinueWatching(): Flow<List<VideoProgressEntity>>

    @Query("SELECT * FROM video_progress")
    fun observeAllVideoProgress(): Flow<List<VideoProgressEntity>>

    @Query("SELECT * FROM video_progress WHERE mediaUri = :uri LIMIT 1")
    suspend fun getVideoProgress(uri: String): VideoProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVideoProgress(progress: VideoProgressEntity)

    @Query("DELETE FROM video_progress WHERE mediaUri = :uri")
    suspend fun deleteVideoProgress(uri: String)

    @Query("DELETE FROM video_progress WHERE isPrivateVault = 0")
    suspend fun clearPublicVideoProgress()

    @Query("SELECT * FROM audio_track_stats ORDER BY lastPlayedAt DESC")
    fun observeAllAudioStats(): Flow<List<AudioTrackStatEntity>>

    @Query("SELECT * FROM audio_track_stats WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT 15")
    fun observeRecentlyPlayedAudio(): Flow<List<AudioTrackStatEntity>>

    @Query("SELECT * FROM audio_track_stats WHERE playCount > 0 ORDER BY playCount DESC, lastPlayedAt DESC LIMIT 25")
    fun observeMostPlayedAudio(): Flow<List<AudioTrackStatEntity>>

    @Query("SELECT * FROM audio_track_stats WHERE isFavorite = 1 ORDER BY title COLLATE NOCASE ASC")
    fun observeFavoriteAudio(): Flow<List<AudioTrackStatEntity>>

    @Query("SELECT * FROM audio_track_stats WHERE mediaUri = :uri LIMIT 1")
    suspend fun getAudioStat(uri: String): AudioTrackStatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAudioStat(stat: AudioTrackStatEntity)

    @Query("DELETE FROM audio_track_stats")
    suspend fun clearAudioHistory()

    @Query("SELECT * FROM user_music_playlists ORDER BY createdAt DESC")
    fun observeMusicPlaylists(): Flow<List<UserMusicPlaylistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMusicPlaylist(playlist: UserMusicPlaylistEntity): Long

    @Query("DELETE FROM user_music_playlists WHERE id = :playlistId")
    suspend fun deleteMusicPlaylist(playlistId: Long)

    @Query("SELECT * FROM user_music_playlist_tracks WHERE playlistId = :playlistId ORDER BY sortOrder ASC")
    fun observePlaylistTracks(playlistId: Long): Flow<List<UserMusicPlaylistTrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTrack(track: UserMusicPlaylistTrackEntity)

    @Query("DELETE FROM user_music_playlist_tracks WHERE playlistId = :playlistId AND mediaUri = :mediaUri")
    suspend fun removePlaylistTrack(playlistId: Long, mediaUri: String)

    @Query("SELECT * FROM persisted_media_folders ORDER BY addedAt DESC")
    fun observePersistedFolders(): Flow<List<PersistedMediaFolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPersistedFolder(folder: PersistedMediaFolderEntity)

    @Query("DELETE FROM persisted_media_folders WHERE treeUri = :treeUri")
    suspend fun deletePersistedFolder(treeUri: String)
}
