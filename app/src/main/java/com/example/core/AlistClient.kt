package com.example.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

data class AlistEntry(
    val uriString: String,
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val thumbUrl: String? = null,
)

/**
 * 借鉴 TVBox 修改版「存储空间」的 Alist / OpenList v3 REST API 客户端：
 * - POST /api/auth/login（填写用户名+密码时自动获取并缓存 Token）
 * - POST /api/fs/list（列出目录内容，支持仅填写目录密码的访客访问）
 * - POST /api/fs/get（直接获取 raw_url 真实播放直链，彻底绕过 WebDAV 302 鉴权冲突）
 */
object AlistClient {

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val tokenCache = ConcurrentHashMap<String, String>()

    fun clearToken(accountId: String) {
        tokenCache.remove(accountId)
    }

    fun buildAlistUri(accountId: String, rawPath: String): String {
        val clean = rawPath.replace('\\', '/').trim('/')
        if (clean.isEmpty()) return "alist://$accountId"
        val encoded = clean.split('/')
            .filter { it.isNotBlank() }
            .joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return "alist://$accountId/$encoded"
    }

    /** 返回 (accountId, decodedPath 如 "/" 或 "/电影/第一季") */
    fun parseAlistUri(uriString: String): Pair<String, String>? {
        if (!uriString.startsWith("alist://", ignoreCase = true)) return null
        val rest = uriString.substring("alist://".length)
        val slash = rest.indexOf('/')
        return if (slash < 0) {
            rest.takeIf { it.isNotBlank() }?.let { it to "/" }
        } else {
            val id = rest.substring(0, slash)
            val rawPath = rest.substring(slash)
            val decoded = runCatching {
                URLDecoder.decode(rawPath.replace("+", "%2B"), "UTF-8")
            }.getOrDefault(rawPath)
            if (id.isBlank()) null else id to decoded.ifEmpty { "/" }
        }
    }

    suspend fun testConnection(account: StorageAccount): Result<Int> {
        val path = account.normalizedInitialPath.ifEmpty { "/" }
        return listDirectory(account, path).map { it.size }
    }

    suspend fun listDirectory(
        account: StorageAccount,
        dirPath: String,
    ): Result<List<AlistEntry>> = withContext(Dispatchers.IO) {
        val base = account.normalizedServerUrl
        if (base.isEmpty()) return@withContext Result.failure(IllegalArgumentException("请输入服务地址"))
        val cleanPath = dirPath.ifBlank { "/" }
        try {
            val token = obtainTokenIfNeeded(account)
            val bodyJson = JSONObject()
                .put("path", cleanPath)
                .put("password", account.password)
                .put("page", 1)
                .put("per_page", 0)
                .put("refresh", false)
            val reqBuilder = Request.Builder()
                .url("$base/api/fs/list")
                .post(bodyJson.toString().toRequestBody(JSON_MEDIA))
                .header("Accept", "application/json")
                .header("User-Agent", "LocalTV-Android/4.0")
            if (!token.isNullOrBlank()) {
                reqBuilder.header("Authorization", token)
            }
            WebDavClient.httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    tokenCache.remove(account.id)
                    return@withContext Result.failure(IllegalStateException("Alist 认证失败（HTTP ${resp.code}），请检查账号或密码"))
                }
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Alist 接口返回 HTTP ${resp.code}"))
                }
                val text = resp.body?.string().orEmpty()
                val root = runCatching { JSONObject(text) }.getOrNull()
                    ?: return@withContext Result.failure(IllegalStateException("返回的不是 Alist JSON 响应"))
                val code = root.optInt("code", -1)
                if (code != 200) {
                    if (code == 401 || code == 403) tokenCache.remove(account.id)
                    val msg = root.optString("message", "错误码 $code")
                    return@withContext Result.failure(IllegalStateException("Alist 错误：$msg"))
                }
                val data = root.optJSONObject("data")
                val arr = data?.optJSONArray("content") ?: return@withContext Result.success(emptyList())
                val prefix = cleanPath.trimEnd('/')
                val out = buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val name = item.optString("name").takeIf { it.isNotBlank() } ?: continue
                        if (name.startsWith(".")) continue
                        val isDir = item.optBoolean("is_dir", false)
                        val size = item.optLong("size", 0L)
                        val mod = parseIsoDate(item.optString("modified"))
                        val rawThumb = item.optString("thumb").trim()
                        val thumbUrl = when {
                            rawThumb.startsWith("http://", true) || rawThumb.startsWith("https://", true) -> rawThumb
                            rawThumb.startsWith("/") -> "$base$rawThumb"
                            else -> null
                        }
                        val childPath = if (prefix.isEmpty() || prefix == "/") "/$name" else "$prefix/$name"
                        add(
                            AlistEntry(
                                uriString = buildAlistUri(account.id, childPath),
                                path = childPath,
                                name = name,
                                isDirectory = isDir,
                                sizeBytes = size,
                                lastModified = mod,
                                thumbUrl = thumbUrl,
                            )
                        )
                    }
                }
                Result.success(out)
            }
        } catch (t: Throwable) {
            val msg = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            Result.failure(IllegalStateException("Alist 连接失败：$msg", t))
        }
    }

    /** 获取 Alist 文件的直链 URL（供播放器 / 缩略图 / 字幕直接拉取） */
    fun resolveRawUrlBlocking(
        account: StorageAccount,
        filePath: String,
    ): ResolvedStream? {
        val base = account.normalizedServerUrl
        if (base.isEmpty()) return null
        return try {
            val token = obtainTokenIfNeededBlocking(account)
            val bodyJson = JSONObject()
                .put("path", filePath)
                .put("password", account.password)
            val reqBuilder = Request.Builder()
                .url("$base/api/fs/get")
                .post(bodyJson.toString().toRequestBody(JSON_MEDIA))
                .header("Accept", "application/json")
                .header("User-Agent", "LocalTV-Android/4.0")
            if (!token.isNullOrBlank()) {
                reqBuilder.header("Authorization", token)
            }
            WebDavClient.httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body?.string().orEmpty())
                if (root.optInt("code", -1) != 200) return null
                val rawUrl = root.optJSONObject("data")?.optString("raw_url")?.takeIf { it.isNotBlank() }
                    ?: return null
                val finalUrl = if (rawUrl.startsWith("/")) "$base$rawUrl" else rawUrl
                ResolvedStream(
                    url = finalUrl,
                    headers = mapOf("User-Agent" to "LocalTV-Android/4.0"),
                )
            }
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun obtainTokenIfNeeded(account: StorageAccount): String? =
        withContext(Dispatchers.IO) { obtainTokenIfNeededBlocking(account) }

    private fun obtainTokenIfNeededBlocking(account: StorageAccount): String? {
        if (account.username.isBlank() || account.password.isBlank()) return null
        tokenCache[account.id]?.let { return it }
        val base = account.normalizedServerUrl
        val body = JSONObject()
            .put("username", account.username.trim())
            .put("password", account.password)
            .toString()
            .toRequestBody(JSON_MEDIA)
        val req = Request.Builder()
            .url("$base/api/auth/login")
            .post(body)
            .header("Accept", "application/json")
            .header("User-Agent", "LocalTV-Android/4.0")
            .build()
        return runCatching {
            WebDavClient.httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = JSONObject(resp.body?.string().orEmpty())
                if (root.optInt("code", -1) != 200) return@use null
                root.optJSONObject("data")?.optString("token")?.takeIf { it.isNotBlank() }?.also {
                    tokenCache[account.id] = it
                }
            }
        }.getOrNull()
    }

    private fun parseIsoDate(raw: String): Long {
        if (raw.isBlank()) return 0L
        val cleaned = raw.substringBefore('.').substringBefore('Z').substringBefore('+')
        val patterns = arrayOf("yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd HH:mm:ss")
        for (p in patterns) {
            val sdf = SimpleDateFormat(p, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val t = runCatching { sdf.parse(cleaned)?.time }.getOrNull()
            if (t != null) return t
        }
        return 0L
    }
}
