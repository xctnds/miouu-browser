package com.miouu.browser.data

import com.miouu.browser.model.Bookmark
import com.miouu.browser.model.BookmarkSyncConfig
import com.miouu.browser.util.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID

data class RemoteBookmarkPayload(
    val updatedAt: Long,
    val bookmarks: List<Bookmark>,
)

sealed interface BookmarkSyncResult {
    data class Pushed(val count: Int, val syncedAt: Long) : BookmarkSyncResult
    data class Pulled(val payload: RemoteBookmarkPayload, val syncedAt: Long) : BookmarkSyncResult
    data class UpToDate(val syncedAt: Long) : BookmarkSyncResult
    data class Error(val message: String) : BookmarkSyncResult
}

object BookmarkSyncClient {

    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val MAX_RESPONSE_BYTES = 1024 * 1024

    fun normalizeEndpointUrl(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""
        val withScheme = if (
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return runCatching {
            val uri = URI(withScheme)
            val host = uri.host ?: return withScheme
            val normalizedPath = when {
                uri.path.isNullOrBlank() || uri.path == "/" -> "/bookmarks"
                else -> uri.path
            }
            URI(
                uri.scheme.lowercase(),
                uri.userInfo,
                host,
                uri.port,
                normalizedPath,
                uri.query,
                null,
            ).toString()
        }.getOrDefault(withScheme)
    }

    suspend fun pushBookmarks(
        config: BookmarkSyncConfig,
        bookmarks: List<Bookmark>,
        updatedAt: Long,
    ): BookmarkSyncResult = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext BookmarkSyncResult.Error("请先配置同步地址和密钥")
        }
        val endpoint = normalizeEndpointUrl(config.endpointUrl)
        val effectiveUpdatedAt = if (updatedAt > 0L) updatedAt else System.currentTimeMillis()
        val payload = buildPayloadJson(bookmarks, effectiveUpdatedAt)
        val response = executeRequest(
            method = "PUT",
            endpoint = endpoint,
            token = config.token.trim(),
            body = payload,
        )
        response.fold(
            onSuccess = {
                BookmarkSyncResult.Pushed(
                    count = bookmarks.size,
                    syncedAt = System.currentTimeMillis(),
                )
            },
            onFailure = { err ->
                BookmarkSyncResult.Error(err.message ?: "上传失败")
            },
        )
    }

    suspend fun pullBookmarks(
        config: BookmarkSyncConfig,
    ): BookmarkSyncResult = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext BookmarkSyncResult.Error("请先配置同步地址和密钥")
        }
        val endpoint = normalizeEndpointUrl(config.endpointUrl)
        val response = executeRequest(
            method = "GET",
            endpoint = endpoint,
            token = config.token.trim(),
            body = null,
        )
        response.fold(
            onSuccess = { rawBody ->
                val parsed = parsePayloadJson(rawBody)
                    ?: return@withContext BookmarkSyncResult.Error("云端数据格式异常")
                BookmarkSyncResult.Pulled(
                    payload = parsed,
                    syncedAt = System.currentTimeMillis(),
                )
            },
            onFailure = { err ->
                BookmarkSyncResult.Error(err.message ?: "拉取失败")
            },
        )
    }

    suspend fun smartSync(
        config: BookmarkSyncConfig,
        localBookmarks: List<Bookmark>,
        localUpdatedAt: Long,
    ): BookmarkSyncResult = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext BookmarkSyncResult.Error("请先配置同步地址和密钥")
        }
        val endpoint = normalizeEndpointUrl(config.endpointUrl)
        val getResponse = executeRequest(
            method = "GET",
            endpoint = endpoint,
            token = config.token.trim(),
            body = null,
        )
        val remote = getResponse.fold(
            onSuccess = { rawBody ->
                parsePayloadJson(rawBody)
                    ?: return@withContext BookmarkSyncResult.Error("云端数据格式异常")
            },
            onFailure = { err ->
                return@withContext BookmarkSyncResult.Error(err.message ?: "同步失败")
            },
        )

        when {
            remote.updatedAt > localUpdatedAt -> {
                BookmarkSyncResult.Pulled(
                    payload = remote,
                    syncedAt = System.currentTimeMillis(),
                )
            }

            localUpdatedAt > remote.updatedAt -> {
                val payload = buildPayloadJson(localBookmarks, localUpdatedAt)
                val putResponse = executeRequest(
                    method = "PUT",
                    endpoint = endpoint,
                    token = config.token.trim(),
                    body = payload,
                )
                putResponse.fold(
                    onSuccess = {
                        BookmarkSyncResult.Pushed(
                            count = localBookmarks.size,
                            syncedAt = System.currentTimeMillis(),
                        )
                    },
                    onFailure = { err ->
                        BookmarkSyncResult.Error(err.message ?: "上传失败")
                    },
                )
            }

            else -> BookmarkSyncResult.UpToDate(syncedAt = System.currentTimeMillis())
        }
    }

    private fun buildPayloadJson(bookmarks: List<Bookmark>, updatedAt: Long): String {
        val array = JSONArray()
        bookmarks.forEachIndexed { index, bookmark ->
            val obj = JSONObject().apply {
                put("id", bookmark.id)
                put("title", bookmark.title)
                put("url", bookmark.url)
                put("order", index)
            }
            array.put(obj)
        }
        return JSONObject().apply {
            put("updatedAt", updatedAt)
            put("bookmarks", array)
        }.toString()
    }

    private fun parsePayloadJson(rawJson: String): RemoteBookmarkPayload? {
        data class ParsedItem(
            val bookmark: Bookmark,
            val explicitOrder: Int?,
            val arrayIndex: Int,
        )

        return runCatching {
            val root = JSONObject(rawJson)
            val updatedAt = root.optLong("updatedAt", 0L).coerceAtLeast(0L)
            val array = root.optJSONArray("bookmarks") ?: JSONArray()
            val parsedItems = buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val rawUrl = obj.optString("url").trim()
                    val normalizedUrl = UrlUtils.normalizeBookmarkUrl(rawUrl)
                    if (normalizedUrl.isBlank()) continue
                    val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
                    val title = obj.optString("title").trim().ifBlank {
                        UrlUtils.extractDisplayHost(normalizedUrl).ifBlank { normalizedUrl }
                    }
                    val explicitOrder = if (obj.has("order") && !obj.isNull("order")) {
                        when (val rawOrder = obj.opt("order")) {
                            is Number -> rawOrder.toInt().takeIf { it >= 0 }
                            is String -> rawOrder.trim().toIntOrNull()?.takeIf { it >= 0 }
                            else -> null
                        }
                    } else {
                        null
                    }
                    add(
                        ParsedItem(
                            bookmark = Bookmark(
                                id = id,
                                title = title,
                                url = normalizedUrl,
                                iconPath = null,
                            ),
                            explicitOrder = explicitOrder,
                            arrayIndex = i,
                        )
                    )
                }
            }
            val orderedBookmarks = if (parsedItems.any { it.explicitOrder != null }) {
                parsedItems
                    .sortedWith(compareBy<ParsedItem>({ it.explicitOrder ?: Int.MAX_VALUE }, { it.arrayIndex }))
                    .map { it.bookmark }
            } else {
                parsedItems.map { it.bookmark }
            }
            RemoteBookmarkPayload(updatedAt = updatedAt, bookmarks = orderedBookmarks)
        }.getOrNull()
    }

    private fun executeRequest(
        method: String,
        endpoint: String,
        token: String,
        body: String?,
    ): Result<String> {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(endpoint)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }

            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { out ->
                    out.write(bytes)
                }
            }

            val code = connection.responseCode
            when (code) {
                in 200..299 -> {
                    val responseText = connection.inputStream?.use { readLimitedUtf8(it) }.orEmpty()
                    Result.success(responseText)
                }
                401 -> Result.failure(IllegalStateException("密钥验证失败（401），请检查 SYNC_TOKEN"))
                404 -> Result.failure(IllegalStateException("接口不存在（404），请确认地址路径为 /bookmarks"))
                413 -> Result.failure(IllegalStateException("书签数据超出限制（413）"))
                in 300..399 -> Result.failure(IllegalStateException("接口触发重定向（$code），请直接填写最终 HTTPS 地址"))
                else -> Result.failure(IllegalStateException("服务器返回错误（HTTP $code）"))
            }
        } catch (e: Exception) {
            val detail = e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            Result.failure(IllegalStateException("网络请求失败：$detail"))
        } finally {
            connection?.disconnect()
        }
    }

    private fun readLimitedUtf8(inputStream: java.io.InputStream): String {
        val buffered = BufferedInputStream(inputStream)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var total = 0
        while (true) {
            val read = buffered.read(buffer)
            if (read <= 0) break
            total += read
            if (total > MAX_RESPONSE_BYTES) {
                throw IllegalStateException("云端书签响应超过 1MB 上限")
            }
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }
}
