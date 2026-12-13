package com.ollie.fridgegram.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class UserSummary(
    val id: String = "",
    val username: String = "",
    val fullName: String = "",
    val profilePicUrl: String = "",
    val isVerified: Boolean = false,
)

@Serializable
data class Media(
    val id: String = "",
    val code: String = "",
    @SerialName("mediaType") val mediaType: Int = 1,
    val imageUrl: String? = null,
    val videoUrl: String? = null,
    val videoDurationMs: Long? = null,
    val width: Int = 0,
    val height: Int = 0,
    val caption: String? = null,
    val likeCount: Long = 0,
    val commentCount: Long = 0,
    val takenAt: Long = 0,
    val user: UserSummary = UserSummary(),
    val carousel: List<Media> = emptyList(),
    val location: String? = null,
    val liked: Boolean = false,
    val saved: Boolean = false,
) {
    val isVideo: Boolean get() = mediaType == 2 || (videoUrl != null && imageUrl == null)
    val aspectRatio: Float
        get() = if (width > 0 && height > 0) width.toFloat() / height.toFloat() else 1f
}

@Serializable
data class FeedPage(
    val items: List<Media> = emptyList(),
    val nextCursor: String? = null,
    val more: Boolean = false,
)

@Serializable
data class Comment(
    val id: String = "",
    val text: String = "",
    val createdAt: Long = 0,
    val user: UserSummary = UserSummary(),
)

@Serializable
data class CommentsPage(
    val comments: List<Comment> = emptyList(),
    val nextCursor: String? = null,
    val more: Boolean = false,
)

@Serializable
data class StoryItem(
    val id: String = "",
    val imageUrl: String? = null,
    val videoUrl: String? = null,
    val durationMs: Long = 0,
    val takenAt: Long = 0,
    val expiringAt: Long = 0,
)

@Serializable
data class StoryReel(
    val id: String = "",
    val user: UserSummary = UserSummary(),
    val seen: Boolean = false,
    val items: List<StoryItem> = emptyList(),
)

@Serializable
data class Profile(
    val user: UserSummary = UserSummary(),
    val biography: String = "",
    val mediaCount: Long = 0,
    val followerCount: Long = 0,
    val followingCount: Long = 0,
    val isPrivate: Boolean = false,
    val isFollowing: Boolean = false,
    val externalUrl: String? = null,
)

@Serializable
data class LoginResponse(
    val twoFactorRequired: Boolean = false,
    val user: UserSummary? = null,
    val identifier: String? = null,
    val username: String? = null,
    val message: String? = null,
)

@Serializable
data class SessionInfo(
    val user: UserSummary? = null,
)

@Serializable
data class LikeResult(val liked: Boolean = false)

@Serializable
data class SaveResult(val saved: Boolean = false)

@Serializable
data class FollowResult(val following: Boolean = false)

@Serializable
data class StorySeenResult(val suppressed: Boolean = false)

@Serializable
data class Settings(
    val followingOnly: Boolean = true,
    val hideAds: Boolean = true,
    val hideSuggestions: Boolean = true,
    val ghostStoryViews: Boolean = false,
    val hideLikeCounts: Boolean = false,
    val grayscale: Boolean = false,
)

@Serializable
data class CoreInfo(
    val core: String = "",
    val api: String = "",
)

class FridgeException(
    val kind: String,
    override val message: String,
    val status: Int? = null,
) : Exception(message)
