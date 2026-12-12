package com.puretube.app.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "watch_history")
data class WatchHistoryEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val channelTitle: String,
    val thumbnailUrl: String,
    val durationFormatted: String,
    val playbackPositionMillis: Long = 0L,
    val durationMillis: Long = 0L,
    val lastWatchedTimestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_videos")
data class SavedVideoEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val channelTitle: String,
    val thumbnailUrl: String,
    val durationFormatted: String,
    val savedTimestamp: Long = System.currentTimeMillis(),
    val isLiked: Boolean = true
)

@Entity(tableName = "video_interactions")
data class VideoInteractionEntity(
    @PrimaryKey val videoId: String,
    val isLiked: Boolean = false,
    val isDisliked: Boolean = false,
    val isSaved: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey val channelId: String,
    val channelTitle: String,
    val avatarUrl: String? = null,
    val isSubscribed: Boolean = true,
    val subscribedTimestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Dao
interface WatchHistoryDao {
    @Query("SELECT * FROM watch_history ORDER BY lastWatchedTimestamp DESC")
    fun getAllHistory(): Flow<List<WatchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(history: WatchHistoryEntity)

    @Query("UPDATE watch_history SET playbackPositionMillis = :positionMillis, durationMillis = :durationMillis, lastWatchedTimestamp = :timestamp WHERE videoId = :videoId")
    suspend fun updatePlaybackPosition(videoId: String, positionMillis: Long, durationMillis: Long, timestamp: Long): Int

    @Query("DELETE FROM watch_history WHERE videoId = :videoId")
    suspend fun delete(videoId: String): Int

    @Query("DELETE FROM watch_history")
    suspend fun clearAll(): Int
}

@Dao
interface SavedVideoDao {
    @Query("SELECT * FROM saved_videos ORDER BY savedTimestamp DESC")
    fun getAllSavedVideos(): Flow<List<SavedVideoEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveVideo(video: SavedVideoEntity)

    @Query("DELETE FROM saved_videos WHERE videoId = :videoId")
    suspend fun removeVideo(videoId: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM saved_videos WHERE videoId = :videoId)")
    fun isSaved(videoId: String): Flow<Boolean>

    @Query("DELETE FROM saved_videos")
    suspend fun clearAll(): Int
}

@Dao
interface VideoInteractionDao {
    @Query("SELECT * FROM video_interactions WHERE videoId = :videoId LIMIT 1")
    suspend fun getInteraction(videoId: String): VideoInteractionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(interaction: VideoInteractionEntity)

    @Query("SELECT * FROM video_interactions WHERE isLiked = 1 ORDER BY updatedAt DESC")
    fun getAllLikedVideos(): Flow<List<VideoInteractionEntity>>

    @Query("DELETE FROM video_interactions WHERE videoId = :videoId")
    suspend fun delete(videoId: String): Int

    @Query("DELETE FROM video_interactions")
    suspend fun clearAll(): Int
}

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions WHERE isSubscribed = 1 ORDER BY subscribedTimestamp DESC")
    fun getAllSubscriptions(): Flow<List<SubscriptionEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM subscriptions WHERE channelId = :channelId AND isSubscribed = 1)")
    fun isSubscribed(channelId: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(subscription: SubscriptionEntity)

    @Query("DELETE FROM subscriptions WHERE channelId = :channelId")
    suspend fun delete(channelId: String): Int

    @Query("DELETE FROM subscriptions")
    suspend fun clearAll(): Int
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY timestamp DESC LIMIT :limit")
    fun getRecentSearches(limit: Int): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(search: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE `query` = :query")
    suspend fun delete(query: String): Int

    @Query("DELETE FROM search_history")
    suspend fun clearAll(): Int
}

@Database(
    entities = [
        WatchHistoryEntity::class,
        SavedVideoEntity::class,
        VideoInteractionEntity::class,
        SubscriptionEntity::class,
        SearchHistoryEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class PureTubeDatabase : RoomDatabase() {
    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun savedVideoDao(): SavedVideoDao
    abstract fun videoInteractionDao(): VideoInteractionDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun searchHistoryDao(): SearchHistoryDao
}
