package com.ollie.fridgegram.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.Closeable

/**
 * Coroutine facade over the Rust engine. One instance lives for the process
 * lifetime; the handle owns cookies, device identity and the image cache.
 */
class FridgeClient private constructor(private val handle: Long) : Closeable {

    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }

    suspend fun <T> call(
        method: String,
        args: JsonObject = JsonObject(emptyMap()),
        deserializer: DeserializationStrategy<T>,
    ): T = withContext(Dispatchers.IO) {
        dispatch(method, args, deserializer)
    }

    suspend fun callEmpty(method: String, args: JsonObject = JsonObject(emptyMap())) {
        withContext(Dispatchers.IO) {
            val envelope = NativeCore.nativeCall(handle, method, args.toString())
            parseEnvelope(envelope)
        }
    }

    private fun <T> dispatch(
        method: String,
        args: JsonObject,
        deserializer: DeserializationStrategy<T>,
    ): T {
        val envelope = NativeCore.nativeCall(handle, method, args.toString())
        val data = parseEnvelope(envelope)
        return json.decodeFromJsonElement(deserializer, data)
    }

    private fun parseEnvelope(raw: String): kotlinx.serialization.json.JsonElement {
        val root = json.parseToJsonElement(raw).jsonObject
        val ok = root["ok"]?.jsonPrimitive?.boolean ?: false
        if (ok) {
            return root["data"] ?: JsonObject(emptyMap())
        }
        val error = root["error"]?.jsonObject
        throw FridgeException(
            kind = error?.get("kind")?.jsonPrimitive?.content ?: "internal",
            message = error?.get("message")?.jsonPrimitive?.content ?: "unknown native error",
            status = error?.get("status")?.jsonPrimitive?.intOrNull,
        )
    }

    // -- meta ----------------------------------------------------------------

    suspend fun version(): CoreInfo = call(
        "version",
        JsonObject(emptyMap()),
        CoreInfo.serializer(),
    )

    // -- auth ----------------------------------------------------------------

    suspend fun login(username: String, password: String): LoginResponse = call(
        "login",
        buildJsonObject {
            put("username", username)
            put("password", password)
        },
        LoginResponse.serializer(),
    )

    suspend fun verifyTwoFactor(code: String): LoginResponse = call(
        "verifyTwoFactor",
        buildJsonObject { put("code", code) },
        LoginResponse.serializer(),
    )

    suspend fun loginWithSession(cookie: String): SessionInfo = call(
        "loginWithSession",
        buildJsonObject { put("sessionId", cookie) },
        SessionInfo.serializer(),
    )

    suspend fun refreshSession(): SessionInfo = call(
        "refreshSession",
        JsonObject(emptyMap()),
        SessionInfo.serializer(),
    )

    suspend fun session(): SessionInfo = call(
        "session",
        JsonObject(emptyMap()),
        SessionInfo.serializer(),
    )

    suspend fun logout() {
        callEmpty("logout")
    }

    // -- feed ----------------------------------------------------------------

    suspend fun timeline(cursor: String? = null, limit: Int = 12): FeedPage = call(
        "timeline",
        buildJsonObject {
            cursor?.let { put("cursor", it) }
            put("limit", limit)
        },
        FeedPage.serializer(),
    )

    suspend fun stories(): List<StoryReel> = call(
        "stories",
        JsonObject(emptyMap()),
        kotlinx.serialization.builtins.ListSerializer(StoryReel.serializer()),
    )

    suspend fun markStorySeen(reelId: String, itemIds: List<String>): StorySeenResult = call(
        "storySeen",
        buildJsonObject {
            put("reelId", reelId)
            put(
                "itemIds",
                kotlinx.serialization.json.JsonArray(
                    itemIds.map { kotlinx.serialization.json.JsonPrimitive(it) },
                ),
            )
        },
        StorySeenResult.serializer(),
    )

    // -- media ---------------------------------------------------------------

    suspend fun media(mediaId: String): Media = call(
        "media",
        buildJsonObject { put("mediaId", mediaId) },
        Media.serializer(),
    )

    suspend fun comments(mediaId: String, cursor: String? = null): CommentsPage = call(
        "comments",
        buildJsonObject {
            put("mediaId", mediaId)
            cursor?.let { put("cursor", it) }
        },
        CommentsPage.serializer(),
    )

    suspend fun postComment(mediaId: String, text: String): Comment = call(
        "postComment",
        buildJsonObject {
            put("mediaId", mediaId)
            put("text", text)
        },
        Comment.serializer(),
    )

    suspend fun like(mediaId: String, liked: Boolean): LikeResult = call(
        "like",
        buildJsonObject {
            put("mediaId", mediaId)
            put("liked", liked)
        },
        LikeResult.serializer(),
    )

    suspend fun save(mediaId: String, saved: Boolean): SaveResult = call(
        "save",
        buildJsonObject {
            put("mediaId", mediaId)
            put("saved", saved)
        },
        SaveResult.serializer(),
    )

    // -- users ---------------------------------------------------------------

    suspend fun profile(username: String): Profile = call(
        "profile",
        buildJsonObject { put("username", username) },
        Profile.serializer(),
    )

    suspend fun userFeed(userId: String, cursor: String? = null, limit: Int = 12): FeedPage = call(
        "userFeed",
        buildJsonObject {
            put("userId", userId)
            cursor?.let { put("cursor", it) }
            put("limit", limit)
        },
        FeedPage.serializer(),
    )

    suspend fun follow(userId: String, following: Boolean): FollowResult = call(
        "follow",
        buildJsonObject {
            put("userId", userId)
            put("following", following)
        },
        FollowResult.serializer(),
    )

    suspend fun search(query: String): List<UserSummary> = call(
        "search",
        buildJsonObject { put("query", query) },
        kotlinx.serialization.builtins.ListSerializer(UserSummary.serializer()),
    )

    // -- settings ------------------------------------------------------------

    suspend fun settings(): Settings = call(
        "settings",
        JsonObject(emptyMap()),
        Settings.serializer(),
    )

    suspend fun updateSettings(settings: Settings): Settings = call(
        "updateSettings",
        buildJsonObject {
            put("settings", json.encodeToJsonElement(Settings.serializer(), settings))
        },
        Settings.serializer(),
    )

    // -- images --------------------------------------------------------------

    /**
     * Returns `null` on any failure. The binary layout is produced by the Rust
     * core: little-endian `u32 width`, `u32 height`, then ARGB_8888 pixels.
     */
    suspend fun fetchImage(url: String, maxPx: Int = 1080): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching { NativeCore.nativeFetchImage(handle, url, maxPx) }.getOrNull()
        }

    override fun close() {
        NativeCore.nativeDestroyEngine(handle)
    }

    companion object {
        fun create(filesDir: String, cacheDir: String): FridgeClient? {
            return runCatching {
                val handle = NativeCore.nativeCreateEngine(filesDir, cacheDir)
                if (handle == 0L) null else FridgeClient(handle)
            }.getOrNull()
        }
    }
}
