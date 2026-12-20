package com.teleflix.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChannelDao {
    @Query("SELECT * FROM channels WHERE blocked = 0 ORDER BY enabled DESC, title COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels WHERE blocked = 1 ORDER BY title COLLATE NOCASE ASC")
    fun observeBlocked(): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels WHERE enabled = 1 AND blocked = 0 ORDER BY title COLLATE NOCASE ASC")
    suspend fun getEnabled(): List<ChannelEntity>

    @Query("SELECT * FROM channels WHERE chatId = :chatId LIMIT 1")
    suspend fun getById(chatId: Long): ChannelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(channels: List<ChannelEntity>)

    @Query("UPDATE channels SET enabled = :enabled WHERE chatId = :chatId")
    suspend fun setEnabled(chatId: Long, enabled: Boolean)

    @Query("UPDATE channels SET category = :category WHERE chatId = :chatId")
    suspend fun setCategory(chatId: Long, category: String)

    @Query("UPDATE channels SET blocked = :blocked, enabled = CASE WHEN :blocked = 1 THEN 0 ELSE enabled END WHERE chatId = :chatId")
    suspend fun setBlocked(chatId: Long, blocked: Boolean)

    @Query("UPDATE channels SET lastSyncedMessageId = :lastMsgId, lastSyncedAt = :syncedAt, videoCount = :videoCount WHERE chatId = :chatId")
    suspend fun updateSyncMeta(chatId: Long, lastMsgId: Long, syncedAt: Long, videoCount: Int)
}

@Dao
interface CatalogDao {
    @Query("SELECT * FROM catalog_titles ORDER BY updatedAt DESC")
    fun observeAllTitles(): Flow<List<CatalogTitleEntity>>

    @Query("SELECT * FROM catalog_titles WHERE id = :titleId LIMIT 1")
    fun observeTitleById(titleId: String): Flow<CatalogTitleEntity?>

    @Query("SELECT * FROM catalog_titles WHERE id = :titleId LIMIT 1")
    suspend fun getTitleById(titleId: String): CatalogTitleEntity?

    @Query("SELECT * FROM catalog_titles WHERE isFavorite = 1 ORDER BY updatedAt DESC")
    fun observeFavorites(): Flow<List<CatalogTitleEntity>>

    @Query("SELECT * FROM catalog_titles WHERE mediaType = :mediaType ORDER BY updatedAt DESC")
    fun observeByType(mediaType: String): Flow<List<CatalogTitleEntity>>

    @Query(
        """
        SELECT DISTINCT t.* FROM catalog_titles t
        LEFT JOIN media_sources s ON s.titleId = t.id
        WHERE t.title LIKE '%' || :query || '%'
           OR COALESCE(t.originalTitle, '') LIKE '%' || :query || '%'
           OR t.genresCsv LIKE '%' || :query || '%'
           OR COALESCE(s.fileName, '') LIKE '%' || :query || '%'
        ORDER BY t.rating DESC, t.updatedAt DESC
        """,
    )
    fun search(query: String): Flow<List<CatalogTitleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTitle(title: CatalogTitleEntity)

    @Query("UPDATE catalog_titles SET isFavorite = :favorite WHERE id = :titleId")
    suspend fun setFavorite(titleId: String, favorite: Boolean)

    @Query("UPDATE catalog_titles SET telegramPosterPath = :localPath WHERE id = :titleId")
    suspend fun updateTelegramPosterPath(titleId: String, localPath: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSource(source: MediaSourceEntity)

    @Query("SELECT * FROM media_sources WHERE id = :sourceId LIMIT 1")
    suspend fun getSourceById(sourceId: String): MediaSourceEntity?

    @Query("SELECT * FROM media_sources WHERE chatId = :chatId AND messageId = :messageId LIMIT 1")
    suspend fun getSourceByMessage(chatId: Long, messageId: Long): MediaSourceEntity?

    @Query("SELECT * FROM media_sources WHERE titleId = :titleId ORDER BY seasonNumber ASC, episodeNumber ASC, messageDate DESC")
    suspend fun getSourcesForTitle(titleId: String): List<MediaSourceEntity>

    @Query(
        """
        SELECT s.*, w.positionMs AS positionMs, w.durationMs AS durationMs, w.completed AS completed
        FROM media_sources s
        LEFT JOIN watch_progress w ON w.sourceId = s.id
        WHERE s.titleId = :titleId
        ORDER BY s.seasonNumber ASC, s.episodeNumber ASC, s.messageDate DESC
        """,
    )
    fun observeSourcesWithProgress(titleId: String): Flow<List<MediaSourceWithProgress>>

    @Query("SELECT COUNT(*) FROM media_sources WHERE chatId = :chatId")
    suspend fun countSourcesInChannel(chatId: Long): Int

    @Query("UPDATE media_sources SET telegramFileId = :fileId WHERE id = :sourceId")
    suspend fun updateTelegramFileId(sourceId: String, fileId: Int)

    @Query("DELETE FROM media_sources WHERE chatId = :chatId")
    suspend fun deleteSourcesForChannel(chatId: Long)

    @Query("DELETE FROM media_sources WHERE chatId = :chatId AND contentKind = 'VIDEO' AND durationSec > 0 AND durationSec < :minDurationSec")
    suspend fun deleteShortVideosForChannel(chatId: Long, minDurationSec: Int)

    @Query("DELETE FROM catalog_titles WHERE id = :titleId")
    suspend fun deleteTitleById(titleId: String)

    @Query("DELETE FROM media_sources")
    suspend fun deleteAllSources()

    @Query("DELETE FROM catalog_titles")
    suspend fun deleteAllTitles()

    @Query("DELETE FROM catalog_titles WHERE id NOT IN (SELECT DISTINCT titleId FROM media_sources)")
    suspend fun pruneOrphanTitles()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(progress: WatchProgressEntity)

    @Query("SELECT * FROM watch_progress WHERE sourceId = :sourceId LIMIT 1")
    suspend fun getProgress(sourceId: String): WatchProgressEntity?

    @Query(
        """
        SELECT
            w.sourceId AS p_sourceId, w.titleId AS p_titleId, w.positionMs AS p_positionMs,
            w.durationMs AS p_durationMs, w.updatedAt AS p_updatedAt, w.completed AS p_completed,
            t.id AS t_id, t.mediaType AS t_mediaType, t.title AS t_title, t.originalTitle AS t_originalTitle,
            t.synopsis AS t_synopsis, t.year AS t_year, t.tmdbId AS t_tmdbId, t.rating AS t_rating,
            t.genresCsv AS t_genresCsv, t.posterUrl AS t_posterUrl, t.backdropUrl AS t_backdropUrl,
            t.telegramPosterFileId AS t_telegramPosterFileId, t.telegramPosterPath AS t_telegramPosterPath,
            t.isFavorite AS t_isFavorite, t.addedAt AS t_addedAt, t.updatedAt AS t_updatedAt,
            s.id AS s_id, s.titleId AS s_titleId, s.chatId AS s_chatId, s.messageId AS s_messageId,
            s.topicId AS s_topicId, s.seasonNumber AS s_seasonNumber, s.episodeNumber AS s_episodeNumber,
            s.episodeName AS s_episodeName, s.episodeOverview AS s_episodeOverview, s.episodeStillUrl AS s_episodeStillUrl,
            s.telegramFileId AS s_telegramFileId, s.telegramRemoteFileId AS s_telegramRemoteFileId,
            s.fileName AS s_fileName, s.mimeType AS s_mimeType, s.fileSize AS s_fileSize,
            s.durationSec AS s_durationSec, s.quality AS s_quality, s.audioTagsCsv AS s_audioTagsCsv,
            s.messageDate AS s_messageDate, s.contentKind AS s_contentKind, s.moduleName AS s_moduleName
        FROM watch_progress w
        INNER JOIN catalog_titles t ON t.id = w.titleId
        INNER JOIN media_sources s ON s.id = w.sourceId
        WHERE w.completed = 0 AND w.positionMs > 10000 AND s.contentKind = 'VIDEO'
        ORDER BY w.updatedAt DESC
        LIMIT 20
        """,
    )
    fun observeContinueWatching(): Flow<List<ContinueWatchingItem>>

    @Query(
        """
        SELECT
            w.sourceId AS p_sourceId, w.titleId AS p_titleId, w.positionMs AS p_positionMs,
            w.durationMs AS p_durationMs, w.updatedAt AS p_updatedAt, w.completed AS p_completed,
            t.id AS t_id, t.mediaType AS t_mediaType, t.title AS t_title, t.originalTitle AS t_originalTitle,
            t.synopsis AS t_synopsis, t.year AS t_year, t.tmdbId AS t_tmdbId, t.rating AS t_rating,
            t.genresCsv AS t_genresCsv, t.posterUrl AS t_posterUrl, t.backdropUrl AS t_backdropUrl,
            t.telegramPosterFileId AS t_telegramPosterFileId, t.telegramPosterPath AS t_telegramPosterPath,
            t.isFavorite AS t_isFavorite, t.addedAt AS t_addedAt, t.updatedAt AS t_updatedAt,
            s.id AS s_id, s.titleId AS s_titleId, s.chatId AS s_chatId, s.messageId AS s_messageId,
            s.topicId AS s_topicId, s.seasonNumber AS s_seasonNumber, s.episodeNumber AS s_episodeNumber,
            s.episodeName AS s_episodeName, s.episodeOverview AS s_episodeOverview, s.episodeStillUrl AS s_episodeStillUrl,
            s.telegramFileId AS s_telegramFileId, s.telegramRemoteFileId AS s_telegramRemoteFileId,
            s.fileName AS s_fileName, s.mimeType AS s_mimeType, s.fileSize AS s_fileSize,
            s.durationSec AS s_durationSec, s.quality AS s_quality, s.audioTagsCsv AS s_audioTagsCsv,
            s.messageDate AS s_messageDate, s.contentKind AS s_contentKind, s.moduleName AS s_moduleName
        FROM watch_progress w
        INNER JOIN catalog_titles t ON t.id = w.titleId
        INNER JOIN media_sources s ON s.id = w.sourceId
        WHERE s.contentKind = 'DOCUMENT' AND w.positionMs > 0
        ORDER BY w.updatedAt DESC
        LIMIT 20
        """,
    )
    fun observeContinueReading(): Flow<List<ContinueWatchingItem>>
}
