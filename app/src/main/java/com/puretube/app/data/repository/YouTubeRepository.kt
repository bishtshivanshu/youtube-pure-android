package com.puretube.app.data.repository

import com.puretube.app.core.security.SecureStorageManager
import com.puretube.app.core.shorts.ShortsFilterEngine
import com.puretube.app.data.api.YouTubeApiService
import com.puretube.app.data.db.PureTubeDatabase
import com.puretube.app.data.db.SavedVideoEntity
import com.puretube.app.data.db.SearchHistoryEntity
import com.puretube.app.data.db.SubscriptionEntity
import com.puretube.app.data.db.VideoInteractionEntity
import com.puretube.app.data.db.WatchHistoryEntity
import com.puretube.app.domain.model.ChannelItem
import com.puretube.app.domain.model.CommentItem
import com.puretube.app.domain.model.StreamInfo
import com.puretube.app.domain.model.VideoItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

interface YouTubeRepository {
    fun getHomeFeed(): Flow<List<VideoItem>>
    fun getSubscriptionsFeed(): Flow<List<VideoItem>>
    fun searchVideos(query: String): Flow<List<VideoItem>>
    fun getStreamInfo(videoId: String): Flow<StreamInfo>
    fun getComments(videoId: String): Flow<List<CommentItem>>

    // Watch History
    fun getWatchHistory(): Flow<List<WatchHistoryEntity>>
    suspend fun recordWatchHistory(video: VideoItem, positionMillis: Long = 0L, durationMillis: Long = 0L)
    suspend fun updateWatchHistoryPosition(videoId: String, positionMillis: Long, durationMillis: Long)
    suspend fun deleteWatchHistoryItem(videoId: String)
    suspend fun clearWatchHistory()

    // Saved & Liked Videos
    fun getSavedVideos(): Flow<List<SavedVideoEntity>>
    suspend fun toggleSaveVideo(video: VideoItem, isLiked: Boolean = true)
    fun isVideoSaved(videoId: String): Flow<Boolean>

    // Video Interactions (Like / Dislike)
    fun getVideoInteraction(videoId: String): Flow<VideoInteractionEntity?>
    suspend fun setLiked(videoId: String, isLiked: Boolean)
    suspend fun setDisliked(videoId: String, isDisliked: Boolean)

    // Subscriptions
    fun getSubscribedChannels(): Flow<List<SubscriptionEntity>>
    fun isChannelSubscribed(channelId: String): Flow<Boolean>
    suspend fun toggleSubscription(channelId: String, channelTitle: String, avatarUrl: String? = null)

    // Search History
    fun getRecentSearches(): Flow<List<String>>
    suspend fun addSearchQuery(query: String)
    suspend fun deleteSearchQuery(query: String)
    suspend fun clearSearchHistory()

    // User Sync & Session Clearing
    suspend fun syncUserData(): Result<Unit>
    suspend fun clearUserData()
}

class YouTubeRepositoryImpl(
    private val apiService: YouTubeApiService,
    private val database: PureTubeDatabase,
    private val secureStorage: SecureStorageManager,
    private val shortsFilterEngine: ShortsFilterEngine
) : YouTubeRepository {

    override fun getHomeFeed(): Flow<List<VideoItem>> = flow {
        val feed = apiService.fetchHomeFeed()
        emit(shortsFilterEngine.sanitizeList(feed))
    }

    override fun getSubscriptionsFeed(): Flow<List<VideoItem>> = flow {
        val feed = apiService.fetchSubscriptionsFeed()
        emit(shortsFilterEngine.sanitizeList(feed))
    }

    override fun searchVideos(query: String): Flow<List<VideoItem>> = flow {
        if (query.isBlank()) {
            emit(emptyList())
        } else {
            val results = apiService.searchVideos(query)
            emit(shortsFilterEngine.sanitizeList(results))
        }
    }

    override fun getStreamInfo(videoId: String): Flow<StreamInfo> = flow {
        emit(apiService.resolveStreamInfo(videoId))
    }

    override fun getComments(videoId: String): Flow<List<CommentItem>> = flow {
        emit(apiService.fetchComments(videoId))
    }

    // Watch History
    override fun getWatchHistory(): Flow<List<WatchHistoryEntity>> {
        return database.watchHistoryDao().getAllHistory()
    }

    override suspend fun recordWatchHistory(video: VideoItem, positionMillis: Long, durationMillis: Long) {
        val entity = WatchHistoryEntity(
            videoId = video.id,
            title = video.title,
            channelTitle = video.channelTitle,
            thumbnailUrl = video.thumbnailUrl,
            durationFormatted = video.durationFormatted,
            playbackPositionMillis = positionMillis,
            durationMillis = if (durationMillis > 0) durationMillis else video.durationSeconds * 1000L,
            lastWatchedTimestamp = System.currentTimeMillis()
        )
        database.watchHistoryDao().insertOrUpdate(entity)
    }

    override suspend fun updateWatchHistoryPosition(videoId: String, positionMillis: Long, durationMillis: Long) {
        database.watchHistoryDao().updatePlaybackPosition(videoId, positionMillis, durationMillis, System.currentTimeMillis())
    }

    override suspend fun deleteWatchHistoryItem(videoId: String) {
        database.watchHistoryDao().delete(videoId)
    }

    override suspend fun clearWatchHistory() {
        database.watchHistoryDao().clearAll()
    }

    // Saved Videos
    override fun getSavedVideos(): Flow<List<SavedVideoEntity>> {
        return database.savedVideoDao().getAllSavedVideos()
    }

    override suspend fun toggleSaveVideo(video: VideoItem, isLiked: Boolean) {
        val isCurrentlySaved = database.savedVideoDao().isSaved(video.id).firstOrNull() ?: false
        if (isCurrentlySaved) {
            database.savedVideoDao().removeVideo(video.id)
            val currentInteraction = database.videoInteractionDao().getInteraction(video.id)
            if (currentInteraction != null) {
                database.videoInteractionDao().insertOrUpdate(currentInteraction.copy(isSaved = false, updatedAt = System.currentTimeMillis()))
            }
        } else {
            val entity = SavedVideoEntity(
                videoId = video.id,
                title = video.title,
                channelTitle = video.channelTitle,
                thumbnailUrl = video.thumbnailUrl,
                durationFormatted = video.durationFormatted,
                savedTimestamp = System.currentTimeMillis(),
                isLiked = isLiked
            )
            database.savedVideoDao().saveVideo(entity)
            val currentInteraction = database.videoInteractionDao().getInteraction(video.id)
            val newInteraction = currentInteraction?.copy(isSaved = true, updatedAt = System.currentTimeMillis())
                ?: VideoInteractionEntity(videoId = video.id, isSaved = true)
            database.videoInteractionDao().insertOrUpdate(newInteraction)
        }
    }

    override fun isVideoSaved(videoId: String): Flow<Boolean> {
        return database.savedVideoDao().isSaved(videoId)
    }

    // Video Interactions
    override fun getVideoInteraction(videoId: String): Flow<VideoInteractionEntity?> = flow {
        emit(database.videoInteractionDao().getInteraction(videoId))
    }

    override suspend fun setLiked(videoId: String, isLiked: Boolean) {
        val current = database.videoInteractionDao().getInteraction(videoId)
        val updated = current?.copy(
            isLiked = isLiked,
            isDisliked = if (isLiked) false else current.isDisliked,
            updatedAt = System.currentTimeMillis()
        ) ?: VideoInteractionEntity(
            videoId = videoId,
            isLiked = isLiked,
            isDisliked = false
        )
        database.videoInteractionDao().insertOrUpdate(updated)
    }

    override suspend fun setDisliked(videoId: String, isDisliked: Boolean) {
        val current = database.videoInteractionDao().getInteraction(videoId)
        val updated = current?.copy(
            isDisliked = isDisliked,
            isLiked = if (isDisliked) false else current.isLiked,
            updatedAt = System.currentTimeMillis()
        ) ?: VideoInteractionEntity(
            videoId = videoId,
            isLiked = false,
            isDisliked = isDisliked
        )
        database.videoInteractionDao().insertOrUpdate(updated)
    }

    // Subscriptions
    override fun getSubscribedChannels(): Flow<List<SubscriptionEntity>> {
        return database.subscriptionDao().getAllSubscriptions()
    }

    override fun isChannelSubscribed(channelId: String): Flow<Boolean> {
        return database.subscriptionDao().isSubscribed(channelId)
    }

    override suspend fun toggleSubscription(channelId: String, channelTitle: String, avatarUrl: String?) {
        val isSubbed = database.subscriptionDao().isSubscribed(channelId).firstOrNull() ?: false
        if (isSubbed) {
            database.subscriptionDao().delete(channelId)
        } else {
            val entity = SubscriptionEntity(
                channelId = channelId,
                channelTitle = channelTitle,
                avatarUrl = avatarUrl,
                isSubscribed = true,
                subscribedTimestamp = System.currentTimeMillis()
            )
            database.subscriptionDao().insertOrUpdate(entity)
        }
    }

    // Search History
    override fun getRecentSearches(): Flow<List<String>> {
        return database.searchHistoryDao().getRecentSearches(10).map { list -> list.map { it.query } }
    }

    override suspend fun addSearchQuery(query: String) {
        if (query.isNotBlank()) {
            database.searchHistoryDao().insert(SearchHistoryEntity(query.trim()))
        }
    }

    override suspend fun deleteSearchQuery(query: String) {
        database.searchHistoryDao().delete(query)
    }

    override suspend fun clearSearchHistory() {
        database.searchHistoryDao().clearAll()
    }

    override suspend fun syncUserData(): Result<Unit> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            // 1. Sync Subscribed Channels from YouTube
            val channels = apiService.fetchSubscribedChannels()
            for (channel in channels) {
                database.subscriptionDao().insertOrUpdate(
                    SubscriptionEntity(
                        channelId = channel.id,
                        channelTitle = channel.title,
                        avatarUrl = channel.avatarUrl.takeIf { it.isNotBlank() },
                        isSubscribed = true,
                        subscribedTimestamp = System.currentTimeMillis()
                    )
                )
            }

            // 2. Sync Watch History from YouTube
            val remoteHistory = apiService.fetchRemoteWatchHistory()
            for (video in remoteHistory) {
                database.watchHistoryDao().insertOrUpdate(
                    WatchHistoryEntity(
                        videoId = video.id,
                        title = video.title,
                        channelTitle = video.channelTitle,
                        thumbnailUrl = video.thumbnailUrl,
                        durationFormatted = video.durationFormatted,
                        playbackPositionMillis = 0L,
                        durationMillis = video.durationSeconds * 1000L,
                        lastWatchedTimestamp = System.currentTimeMillis()
                    )
                )
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun clearUserData(): Unit = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        database.watchHistoryDao().clearAll()
        database.subscriptionDao().clearAll()
        database.savedVideoDao().clearAll()
        database.videoInteractionDao().clearAll()
    }
}
