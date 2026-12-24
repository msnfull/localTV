package com.example.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

data class QuarkQrCode(
    val qrDataBase64: String,
    val queryToken: String,
    val deviceId: String,
)

sealed interface QuarkPollResult {
    data object Pending : QuarkPollResult
    data object Expired : QuarkPollResult
    data class Success(
        val accessToken: String,
        val refreshToken: String,
        val expiresIn: Int,
        val deviceId: String,
    ) : QuarkPollResult
    data class Error(val message: String) : QuarkPollResult
}

data class QuarkEntry(
    val uriString: String,
    val fid: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val category: Int,
    val thumbnailUrl: String? = null,
)

data class QuarkReqSign(
    val timestamp: String,
    val xPanToken: String,
    val reqId: String,
    val deviceId: String,
)

/**
 * 参考 OpenList `drivers/quark_uc_tv` 实现的夸克TV 客户端（自用侧载分支）：
 * - 扫码登录：GET /oauth/authorize -> 轮询 GET /oauth/code -> POST /token 换取 refresh_token + access_token
 * - 自动续期：检测到 Access Token 无效（errno 10001/11001 或提示信息）自动使用 refresh_token 刷新并回调持久化
 * - 直链播放：默认 method=download（原画），可选/回退 method=streaming（转码流畅），播放器直带 User-Agent
 */
object QuarkTvClient {

    const val API_BASE = "https://open-api-drive.quark.cn"
    const val CODE_API_HTTP = "http://api.extscreen.com/quarkdrive"
    const val CODE_API_HTTPS = "https://api.extscreen.com/quarkdrive"
    const val CLIENT_ID = "d3194e61504e493eb6222857bccfed94"
    const val SIGN_KEY = "kw2dvtd7p4t3pjl2d9ed9yc8yej8kw2d"
    const val APP_VER = "1.8.2.2"
    const val CHANNEL = "GENERAL"
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; U; Android 13; zh-cn; M2004J7AC Build/UKQ1.231108.001) AppleWebKit/533.1 (KHTML, like Gecko) Mobile Safari/533.1"

    private const val DEVICE_BRAND = "Xiaomi"
    private const val PLATFORM = "tv"
    private const val DEVICE_NAME = "M2004J7AC"
    private const val DEVICE_MODEL = "M2004J7AC"
    private const val BUILD_DEVICE = "M2004J7AC"
    private const val BUILD_PRODUCT = "M2004J7AC"
    private const val DEVICE_GPU = "Adreno (TM) 550"
    private const val ACTIVITY_RECT = "{}"

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val accessTokenCache = ConcurrentHashMap<String, String>()

    /** 回调持久化刷新的 refreshToken / deviceId */
    @Volatile
    var onTokenRefreshed: ((accountId: String, refreshToken: String, deviceId: String) -> Unit)? = null

    fun clearToken(accountId: String) {
        accessTokenCache.remove(accountId)
    }

    fun cacheAccessToken(accountId: String, token: String) {
        if (token.isNotBlank()) accessTokenCache[accountId] = token
    }

    fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun generateReqSign(
        method: String,
        pathname: String,
        deviceId: String,
        timestampMs: Long = System.currentTimeMillis(),
        signKey: String = SIGN_KEY,
    ): QuarkReqSign {
        val tm = timestampMs.toString()
        val finalDeviceId = deviceId.ifBlank { md5Hex(tm) }
        val reqId = md5Hex(finalDeviceId + tm)
        val xPanToken = sha256Hex("$method&$pathname&$tm&$signKey")
        return QuarkReqSign(
            timestamp = tm,
            xPanToken = xPanToken,
            reqId = reqId,
            deviceId = finalDeviceId,
        )
    }

    fun buildQuarkUri(accountId: String, fid: String, name: String? = null): String {
        val cleanFid = fid.ifBlank { "0" }
        val cleanName = name?.trim()?.takeIf { it.isNotEmpty() }
        return if (cleanName == null || cleanFid == "0") {
            "quark://$accountId/$cleanFid"
        } else {
            val encoded = URLEncoder.encode(cleanName, "UTF-8").replace("+", "%20")
            "quark://$accountId/$cleanFid/$encoded"
        }
    }

    /** 返回 (accountId, fid) */
    fun parseQuarkUri(uriString: String): Pair<String, String>? {
        if (!uriString.startsWith("quark://", ignoreCase = true)) return null
        val rest = uriString.substring("quark://".length).substringBefore('?')
        val parts = rest.split('/').filter { it.isNotBlank() }
        if (parts.isEmpty()) return null
        val accountId = parts[0]
        val fid = parts.getOrNull(1) ?: "0"
        return accountId to fid
    }

    fun displayNameFromQuarkUri(uriString: String): String? {
        if (!uriString.startsWith("quark://", ignoreCase = true)) return null
        val rest = uriString.substring("quark://".length).substringBefore('?')
        val parts = rest.split('/').filter { it.isNotBlank() }
        if (parts.size < 3) return null
        val rawName = parts[2]
        return runCatching {
            URLDecoder.decode(rawName.replace("+", "%2B"), "UTF-8")
        }.getOrDefault(rawName).takeIf { it.isNotBlank() }
    }

    /** 步骤 1：获取夸克TV 登录二维码（Base64 JPEG + queryToken + deviceId） */
    suspend fun requestQrCode(existingDeviceId: String = ""): Result<QuarkQrCode> = withContext(Dispatchers.IO) {
        val sign = generateReqSign("GET", "/oauth/authorize", existingDeviceId)
        val url = buildApiUrl(
            pathname = "/oauth/authorize",
            sign = sign,
            accessToken = "",
            extraParams = mapOf(
                "auth_type" to "code",
                "client_id" to CLIENT_ID,
                "scope" to "netdisk",
                "qrcode" to "1",
                "qr_width" to "460",
                "qr_height" to "460",
            ),
        )
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", USER_AGENT)
            .header("x-pan-tm", sign.timestamp)
            .header("x-pan-token", sign.xPanToken)
            .header("x-pan-client-id", CLIENT_ID)
            .build()
        try {
            WebDavClient.httpClient.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull()
                    ?: return@withContext Result.failure(IllegalStateException("夸克返回数据异常（HTTP ${resp.code}）"))
                val errno = json.optInt("errno", 0)
                val status = json.optInt("status", resp.code)
                if (status >= 400 || errno != 0) {
                    val info = json.optString("error_info").ifBlank { "错误码 $errno (HTTP $status)" }
                    return@withContext Result.failure(IllegalStateException("获取二维码失败：$info"))
                }
                val qrData = json.optString("qr_data")
                val queryToken = json.optString("query_token")
                if (qrData.isBlank() || queryToken.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("夸克未返回二维码数据，请稍后重试"))
                }
                Result.success(
                    QuarkQrCode(
                        qrDataBase64 = qrData,
                        queryToken = queryToken,
                        deviceId = sign.deviceId,
                    )
                )
            }
        } catch (t: Throwable) {
            Result.failure(IllegalStateException("连接夸克登录服务器失败：${t.message ?: t.javaClass.simpleName}", t))
        }
    }

    /** 步骤 2：轮询扫码状态，授权成功后直接通过 /token 换取 refresh_token 与 access_token */
    suspend fun pollQrLogin(deviceId: String, queryToken: String): QuarkPollResult = withContext(Dispatchers.IO) {
        val sign = generateReqSign("GET", "/oauth/code", deviceId)
        val url = buildApiUrl(
            pathname = "/oauth/code",
            sign = sign,
            accessToken = "",
            extraParams = mapOf(
                "client_id" to CLIENT_ID,
                "scope" to "netdisk",
                "query_token" to queryToken,
            ),
        )
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", USER_AGENT)
            .header("x-pan-tm", sign.timestamp)
            .header("x-pan-token", sign.xPanToken)
            .header("x-pan-client-id", CLIENT_ID)
            .build()
        try {
            WebDavClient.httpClient.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull()
                    ?: return@withContext QuarkPollResult.Error("返回数据异常（HTTP ${resp.code}）")
                val code = json.optString("code")
                if (code.isNotBlank()) {
                    val tokenRes = exchangeTokenBlocking(deviceId, code, isRefresh = false)
                    return@withContext tokenRes.fold(
                        onSuccess = { QuarkPollResult.Success(it.accessToken, it.refreshToken, it.expiresIn, deviceId) },
                        onFailure = { QuarkPollResult.Error(it.message ?: "换取 Token 失败") },
                    )
                }
                val info = json.optString("error_info").lowercase()
                val errno = json.optInt("errno", 0)
                when {
                    info.contains("expire") || info.contains("过期") || info.contains("失效") ->
                        QuarkPollResult.Expired
                    info.contains("wait") || info.contains("scan") || info.contains("confirm") ||
                        info.contains("未") || info.contains("待") || errno == 0 ||
                        json.optInt("status", 0) == 200 ->
                        QuarkPollResult.Pending
                    else ->
                        QuarkPollResult.Pending
                }
            }
        } catch (t: Throwable) {
            QuarkPollResult.Error("轮询失败：${t.message ?: t.javaClass.simpleName}")
        }
    }

    data class TokenPair(
        val accessToken: String,
        val refreshToken: String,
        val expiresIn: Int,
    )

    private fun exchangeTokenBlocking(
        deviceId: String,
        tokenOrCode: String,
        isRefresh: Boolean,
    ): Result<TokenPair> {
        val sign = generateReqSign("POST", "/token", deviceId)
        val bodyJson = JSONObject()
            .put("req_id", sign.reqId)
            .put("app_ver", APP_VER)
            .put("device_id", sign.deviceId)
            .put("device_brand", DEVICE_BRAND)
            .put("platform", PLATFORM)
            .put("device_name", DEVICE_NAME)
            .put("device_model", DEVICE_MODEL)
            .put("build_device", BUILD_DEVICE)
            .put("build_product", BUILD_PRODUCT)
            .put("device_gpu", DEVICE_GPU)
            .put("activity_rect", ACTIVITY_RECT)
            .put("channel", CHANNEL)
            .apply {
                if (isRefresh) put("refresh_token", tokenOrCode)
                else put("code", tokenOrCode)
            }
        val body = bodyJson.toString().toRequestBody(JSON_MEDIA)

        // 先尝试 HTTPS，失败再回退 OpenList 默认 HTTP 端点
        var lastError: Throwable? = null
        for (base in listOf(CODE_API_HTTPS, CODE_API_HTTP)) {
            try {
                val req = Request.Builder()
                    .url("$base/token")
                    .post(body)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("User-Agent", USER_AGENT)
                    .build()
                WebDavClient.httpClient.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    val root = runCatching { JSONObject(text) }.getOrNull()
                        ?: throw IllegalStateException("Token 服务返回异常（HTTP ${resp.code}）")
                    if (root.optInt("code", -1) != 200) {
                        val msg = root.optString("message").ifBlank { "code=${root.optInt("code", -1)}" }
                        throw IllegalStateException("授权换取 Token 失败：$msg")
                    }
                    val data = root.optJSONObject("data")
                        ?: throw IllegalStateException("Token 响应缺少 data 字段")
                    val refresh = data.optString("refresh_token")
                    val access = data.optString("access_token")
                    if (refresh.isBlank() || access.isBlank()) {
                        val errInfo = data.optString("error_info").ifBlank { "refresh_token 为空" }
                        throw IllegalStateException("授权失败：$errInfo")
                    }
                    return Result.success(
                        TokenPair(
                            accessToken = access,
                            refreshToken = refresh,
                            expiresIn = data.optInt("expires_in", 0),
                        )
                    )
                }
            } catch (t: Throwable) {
                lastError = t
            }
        }
        return Result.failure(lastError ?: IllegalStateException("无法连接夸克 Token 服务"))
    }

    private fun ensureAccessTokenBlocking(account: StorageAccount, forceRefresh: Boolean = false): Result<String> {
        if (!forceRefresh) {
            accessTokenCache[account.id]?.takeIf { it.isNotBlank() }?.let { return Result.success(it) }
        }
        if (account.refreshToken.isBlank()) {
            return Result.failure(IllegalStateException("夸克TV 尚未扫码登录或授权已失效，请在「存储空间」重新扫码"))
        }
        val res = exchangeTokenBlocking(account.deviceId, account.refreshToken, isRefresh = true)
        return res.map { pair ->
            accessTokenCache[account.id] = pair.accessToken
            onTokenRefreshed?.invoke(account.id, pair.refreshToken, account.deviceId)
            pair.accessToken
        }
    }

    private fun executeApiGetBlocking(
        account: StorageAccount,
        pathname: String,
        extraParams: Map<String, String>,
        allowRetry: Boolean = true,
    ): Result<JSONObject> {
        val token = ensureAccessTokenBlocking(account, forceRefresh = false)
            .getOrElse { return Result.failure(it) }
        val sign = generateReqSign("GET", pathname, account.deviceId)
        val url = buildApiUrl(pathname, sign, token, extraParams)
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", USER_AGENT)
            .header("x-pan-tm", sign.timestamp)
            .header("x-pan-token", sign.xPanToken)
            .header("x-pan-client-id", CLIENT_ID)
            .build()
        return try {
            WebDavClient.httpClient.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull()
                    ?: return Result.failure(IllegalStateException("夸克接口返回异常（HTTP ${resp.code}）"))
                val status = json.optInt("status", resp.code)
                val errno = json.optInt("errno", 0)
                val errInfo = json.optString("error_info")
                val errLower = errInfo.lowercase()
                val maybeTokenInvalid =
                    (status == -1 && (errno == 10001 || errno == 11001)) ||
                        errLower.contains("access token") ||
                        errLower.contains("access_token") ||
                        errLower.contains("token无效") ||
                        errLower.contains("token 无效")
                if (maybeTokenInvalid && allowRetry) {
                    accessTokenCache.remove(account.id)
                    ensureAccessTokenBlocking(account, forceRefresh = true)
                        .getOrElse { return Result.failure(it) }
                    return executeApiGetBlocking(account, pathname, extraParams, allowRetry = false)
                }
                if (status >= 400 || errno != 0) {
                    return Result.failure(
                        IllegalStateException(errInfo.ifBlank { "夸克接口错误（errno=$errno, status=$status）" })
                    )
                }
                Result.success(json)
            }
        } catch (t: Throwable) {
            Result.failure(IllegalStateException("夸克网络请求失败：${t.message ?: t.javaClass.simpleName}", t))
        }
    }

    suspend fun testConnection(account: StorageAccount): Result<Int> = withContext(Dispatchers.IO) {
        val listRes = listDirectoryBlocking(account, "0")
        listRes.map { it.size }
    }

    suspend fun listDirectory(account: StorageAccount, parentFid: String): Result<List<QuarkEntry>> =
        withContext(Dispatchers.IO) {
            listDirectoryBlocking(account, parentFid)
        }

    private fun listDirectoryBlocking(account: StorageAccount, parentFid: String): Result<List<QuarkEntry>> {
        val out = mutableListOf<QuarkEntry>()
        var pageIndex = 0
        val pageSize = 100
        while (pageIndex < 20) {
            val res = executeApiGetBlocking(
                account = account,
                pathname = "/file",
                extraParams = mapOf(
                    "method" to "list",
                    "parent_fid" to parentFid.ifBlank { "0" },
                    "order_by" to "1",
                    "desc" to "0",
                    "category" to "",
                    "source" to "",
                    "ex_source" to "",
                    "list_all" to "0",
                    "page_size" to pageSize.toString(),
                    "page_index" to pageIndex.toString(),
                ),
            )
            val root = res.getOrElse { return Result.failure(it) }
            val data = root.optJSONObject("data") ?: break
            val totalCount = data.optLong("total_count", 0L)
            val arr = data.optJSONArray("files") ?: break
            if (arr.length() == 0) break
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val fid = item.optString("fid").takeIf { it.isNotBlank() } ?: continue
                val name = item.optString("filename").takeIf { it.isNotBlank() } ?: continue
                if (name.startsWith(".")) continue
                val isDir = item.optInt("isdir", 0) == 1
                val size = item.optLong("size", 0L)
                val updatedAt = item.optLong("updated_at", 0L)
                val category = item.optInt("category", 0)
                val thumbUrl = item.optString("thumbnail_url")
                    .ifBlank { item.optString("big_thumbnail") }
                    .ifBlank { item.optString("thumbnail") }
                    .trim()
                    .takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                out += QuarkEntry(
                    uriString = buildQuarkUri(account.id, fid, name),
                    fid = fid,
                    name = name,
                    isDirectory = isDir,
                    sizeBytes = size,
                    lastModified = updatedAt,
                    category = category,
                    thumbnailUrl = thumbUrl,
                )
            }
            if ((pageIndex + 1).toLong() * pageSize >= totalCount) break
            pageIndex++
        }
        return Result.success(out)
    }

    /** 解析夸克TV 播放/下载直链（供 ExoPlayer / ThumbnailEngine / 字幕直接拉取） */
    fun resolveStreamBlocking(
        account: StorageAccount,
        fid: String,
        methodOverride: String? = null,
    ): ResolvedStream? {
        val headers = mapOf("User-Agent" to USER_AGENT)
        val effectiveMethod = methodOverride ?: account.quarkLinkMethod
        val preferStreaming = effectiveMethod == "streaming"

        fun tryDownload(): ResolvedStream? {
            val res = executeApiGetBlocking(
                account = account,
                pathname = "/file",
                extraParams = mapOf(
                    "method" to "download",
                    "group_by" to "source",
                    "fid" to fid,
                    "resolution" to "low,normal,high,super,2k,4k",
                    "support" to "dolby_vision",
                ),
            )
            val url = res.getOrNull()
                ?.optJSONObject("data")
                ?.optString("download_url")
                ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                ?: return null
            return ResolvedStream(url = url, headers = headers, streamLabel = "夸克原画")
        }

        fun tryStreaming(): ResolvedStream? {
            val res = executeApiGetBlocking(
                account = account,
                pathname = "/file",
                extraParams = mapOf(
                    "method" to "streaming",
                    "group_by" to "source",
                    "fid" to fid,
                    "resolution" to "low,normal,high,super,2k,4k",
                    "support" to "dolby_vision",
                ),
            )
            val arr = res.getOrNull()
                ?.optJSONObject("data")
                ?.optJSONArray("video_info")
                ?: return null
            // 流畅模式优先选 super(1080p) / high(720p) / normal，避免被高码率 4k/2k 拖慢
            val smoothRank = mapOf("super" to 6, "high" to 5, "normal" to 4, "2k" to 3, "4k" to 2, "low" to 1)
            val labelMap = mapOf(
                "4k" to "4K",
                "2k" to "2K",
                "super" to "超清",
                "high" to "高清",
                "normal" to "标清",
                "low" to "省流",
            )
            var bestUrl: String? = null
            var bestRank = -1
            var bestResName = ""
            for (i in 0 until arr.length()) {
                val info = arr.optJSONObject(i) ?: continue
                val u = info.optString("url")
                if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) continue
                val resKey = info.optString("resolution").lowercase()
                val r = smoothRank[resKey] ?: 0
                if (r > bestRank) {
                    bestRank = r
                    bestUrl = u
                    bestResName = labelMap[resKey] ?: resKey.uppercase()
                }
            }
            val label = if (bestResName.isNotBlank()) "夸克转码 · $bestResName" else "夸克转码"
            return bestUrl?.let { ResolvedStream(url = it, headers = headers, streamLabel = label) }
        }

        return if (preferStreaming) {
            tryStreaming() ?: tryDownload()
        } else {
            tryDownload() ?: tryStreaming()
        }
    }

    private fun buildApiUrl(
        pathname: String,
        sign: QuarkReqSign,
        accessToken: String,
        extraParams: Map<String, String>,
    ): String {
        val params = LinkedHashMap<String, String>()
        params["req_id"] = sign.reqId
        params["access_token"] = accessToken
        params["app_ver"] = APP_VER
        params["device_id"] = sign.deviceId
        params["device_brand"] = DEVICE_BRAND
        params["platform"] = PLATFORM
        params["device_name"] = DEVICE_NAME
        params["device_model"] = DEVICE_MODEL
        params["build_device"] = BUILD_DEVICE
        params["build_product"] = BUILD_PRODUCT
        params["device_gpu"] = DEVICE_GPU
        params["activity_rect"] = ACTIVITY_RECT
        params["channel"] = CHANNEL
        params.putAll(extraParams)
        val query = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return "$API_BASE$pathname?$query"
    }
}
