package com.example.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class Cloud189Session(
    val sessionKey: String,
    val sessionSecret: String,
    val familySessionKey: String = "",
    val familySessionSecret: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val loginName: String = "",
)

data class Cloud189QrSession(
    val uuid: String,
    val encryUuid: String,
    val qrContent: String,
    val paramId: String,
    val returnUrl: String,
    val lt: String,
    val reqId: String,
    val clientType: String,
    val appId: String,
    val createdAtMs: Long,
    internal val cookieJar: CookieJar,
    val encodeUuid: String = "",
    val qrImageBytes: ByteArray? = null,
    val loginUrl: String = "",
)

sealed class Cloud189PollResult {
    data object Pending : Cloud189PollResult()
    data object Scanned : Cloud189PollResult()
    data object Expired : Cloud189PollResult()
    data object Cancelled : Cloud189PollResult()
    data class Error(val message: String, val isTerminal: Boolean = false) : Cloud189PollResult()
    data class Success(val session: Cloud189Session) : Cloud189PollResult()
}

data class Cloud189ChildItem(
    val nodeId: String,
    val name: String,
    val uriString: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val lastModified: Long = 0L,
    val thumbnailUrl: String? = null,
)

internal class InMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val host = url.host.lowercase(Locale.ROOT)
        val bucket = store.getOrPut(host) { mutableListOf() }
        synchronized(bucket) {
            cookies.forEach { incoming ->
                bucket.removeAll { it.name == incoming.name && it.domain == incoming.domain && it.path == incoming.path }
                if (incoming.expiresAt > System.currentTimeMillis()) {
                    bucket.add(incoming)
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val results = mutableListOf<Cookie>()
        store.values.forEach { bucket ->
            synchronized(bucket) {
                bucket.removeAll { it.expiresAt <= now }
                bucket.forEach { cookie ->
                    if (cookie.matches(url)) {
                        results.add(cookie)
                    }
                }
            }
        }
        return results
    }
}

sealed class Cloud189Node {
    data object VirtualRoot : Cloud189Node()
    data class Personal(val id: String) : Cloud189Node()
    data class Family(val familyId: String, val id: String) : Cloud189Node()
}

/**
 * 天翼云盘客户端（参考 OpenList `drivers/189_tv` / `drivers/189pc` 扫码授权与开放 API 流程）：
 * - 登录：基于 `open.e.189.cn` OAuth2 Logbox 二维码登录（getUUID.do -> qrcodeLoginState.do -> getSessionForPC.action）
 * - 鉴权：使用 HMAC-SHA1 (`SessionKey=...&Operate=...&RequestURI=...&Date=...`) 对 `api.cloud.189.cn` 请求签名
 * - 空间：支持个人云 (`p:<id>`) 与家庭云 (`f:<familyId>:<id>`)，根目录自动探测家庭云
 * - 自动续期：遇到 Session 失效时自动用 `accessToken` 刷新会话并回调持久化
 */
object Cloud189TvClient {

    const val API_BASE = "https://api.cloud.189.cn"
    const val WEB_BASE = "https://cloud.189.cn"
    const val AUTH_BASE = "https://open.e.189.cn"
    const val APP_ID_PC = "8025431004"
    const val APP_KEY_OPEN = "600100422"
    const val APP_KEY_TV = "600100885"
    const val CLIENT_TYPE_LOGIN = "10020"
    const val CLIENT_TYPE_PC = "TELEPC"
    const val CLIENT_VERSION = "6.2"
    const val CHANNEL_ID = "web_cloud.189.cn"
    const val RETURN_URL = "https://m.cloud.189.cn/zhuanti/2020/loginErrorPc/index.html"
    const val PERSONAL_ROOT_ID = "-11"
    const val NODE_ROOT = "root"
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private const val PAGE_SIZE = 200
    private const val MAX_PAGES = 10
    internal const val ICON_OPTION_THUMB = "15"

    internal enum class ApiAuthMode {
        PC_LEGACY_HMAC,
        OPEN_HMAC,
        OPEN_MD5_WEB,
        OPEN_MD5_PC,
        OPEN_HMAC_ACCESS_TOKEN,
        OPEN_MD5_ACCESS_TOKEN,
        PC_ROOT_LEGACY_HMAC,
    }

    private val apiClient: OkHttpClient by lazy {
        WebDavClient.httpClient.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private data class CachedStream(
        val stream: ResolvedStream,
        val expiresAtMs: Long,
    )

    private const val STREAM_CACHE_TTL_MS = 4 * 60 * 1000L

    private val sessionCache = ConcurrentHashMap<String, Cloud189Session>()
    private val preferredAuthMode = ConcurrentHashMap<String, ApiAuthMode>()
    private val streamUrlCache = ConcurrentHashMap<String, CachedStream>()

    @Volatile
    var onTokenRefreshed: ((accountId: String, session: Cloud189Session) -> Unit)? = null

    fun cacheSession(accountId: String, session: Cloud189Session) {
        if (accountId.isNotBlank() && session.sessionKey.isNotBlank()) {
            sessionCache[accountId] = session
        }
    }

    private fun authModeCacheKey(accountId: String, useFamilyKey: Boolean): String =
        "$accountId:${if (useFamilyKey) "f" else "p"}"

    private fun streamCacheKey(accountId: String, nodeId: String): String =
        "$accountId|${nodeId.trim()}"

    fun invalidateStreamCache(accountId: String, nodeId: String) {
        streamUrlCache.remove(streamCacheKey(accountId, nodeId))
    }

    fun clearSession(accountId: String) {
        sessionCache.remove(accountId)
        preferredAuthMode.remove(accountId)
        preferredAuthMode.remove(authModeCacheKey(accountId, useFamilyKey = false))
        preferredAuthMode.remove(authModeCacheKey(accountId, useFamilyKey = true))
        val prefix = "$accountId|"
        streamUrlCache.keys.removeAll { it.startsWith(prefix) }
    }

    // ---------------- URI 编解码 ----------------

    fun buildRootUri(accountId: String): String = "cloud189://$accountId/$NODE_ROOT"

    fun buildUri(accountId: String, nodeId: String, displayName: String? = null): String {
        val cleanNode = nodeId.trim().ifEmpty { NODE_ROOT }
        return if (displayName.isNullOrBlank()) {
            "cloud189://$accountId/$cleanNode"
        } else {
            val encoded = URLEncoder.encode(displayName, "UTF-8").replace("+", "%20")
            "cloud189://$accountId/$cleanNode/$encoded"
        }
    }

    fun parseUri(uriString: String): Pair<String, String>? {
        if (!uriString.startsWith("cloud189://", ignoreCase = true)) return null
        val rest = uriString.substring("cloud189://".length).substringBefore('?')
        val parts = rest.split('/').filter { it.isNotBlank() }
        val accountId = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return null
        val nodeId = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: NODE_ROOT
        return accountId to nodeId
    }

    fun displayNameFromUri(uriString: String): String? {
        if (!uriString.startsWith("cloud189://", ignoreCase = true)) return null
        val rest = uriString.substring("cloud189://".length).substringBefore('?')
        val parts = rest.split('/').filter { it.isNotBlank() }
        val rawName = parts.getOrNull(2) ?: return null
        return runCatching { URLDecoder.decode(rawName.replace("+", "%2B"), "UTF-8") }.getOrNull()
    }

    fun parseNode(nodeId: String): Cloud189Node {
        val trimmed = nodeId.trim()
        return when {
            trimmed.isEmpty() || trimmed.equals(NODE_ROOT, ignoreCase = true) -> Cloud189Node.VirtualRoot
            trimmed.startsWith("p:", ignoreCase = true) -> {
                Cloud189Node.Personal(trimmed.substring(2).ifBlank { PERSONAL_ROOT_ID })
            }
            trimmed.startsWith("f:", ignoreCase = true) -> {
                val segs = trimmed.substring(2).split(':', limit = 2)
                val familyId = segs.getOrNull(0).orEmpty()
                val id = segs.getOrNull(1).orEmpty().ifBlank { PERSONAL_ROOT_ID }
                if (familyId.isBlank()) Cloud189Node.Personal(PERSONAL_ROOT_ID)
                else Cloud189Node.Family(familyId, id)
            }
            else -> Cloud189Node.Personal(trimmed)
        }
    }

    fun personalNodeId(id: String): String = "p:${id.ifBlank { PERSONAL_ROOT_ID }}"

    fun familyNodeId(familyId: String, id: String): String =
        "f:$familyId:${id.ifBlank { PERSONAL_ROOT_ID }}"

    // ---------------- 签名工具 ----------------

    fun rfc1123Date(timeMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("GMT")
        return sdf.format(Date(timeMs))
    }

    fun hmacSha1Hex(data: String, key: String): String {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA1"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it) }
    }

    fun md5Hex(input: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun signSessionRequest(
        sessionKey: String,
        sessionSecret: String,
        method: String,
        requestUri: String,
        dateHeader: String,
    ): String {
        val canonical = "SessionKey=$sessionKey&Operate=${method.uppercase(Locale.US)}&RequestURI=$requestUri&Date=$dateHeader"
        return hmacSha1Hex(canonical, sessionSecret)
    }

    fun signAccessTokenRequest(
        accessToken: String,
        sessionSecret: String,
        method: String,
        requestUri: String,
        dateHeader: String,
    ): String {
        val canonical = "AccessToken=$accessToken&Operate=${method.uppercase(Locale.US)}&RequestURI=$requestUri&Date=$dateHeader"
        return hmacSha1Hex(canonical, sessionSecret)
    }

    fun signOpenApiParams(
        queryParams: List<Pair<String, String>>,
        timestampMs: Long,
        appKey: String,
        accessToken: String = "",
    ): String {
        val sorted = sortedMapOf<String, String>()
        queryParams.forEach { (k, v) -> sorted[k] = v }
        sorted["Timestamp"] = timestampMs.toString()
        sorted["AppKey"] = appKey
        if (accessToken.isNotBlank()) {
            sorted["AccessToken"] = accessToken
        }
        val canonical = sorted.entries.joinToString("&") { "${it.key}=${it.value}" }
        return md5Hex(canonical)
    }

    fun normalizeDownloadUrl(raw: String): String =
        raw.trim().replace("&amp;", "&")

    internal fun extractBestThumbnailUrl(vararg candidates: String?): String? =
        candidates
            .asSequence()
            .mapNotNull { it?.let(::normalizeDownloadUrl) }
            .firstOrNull { it.startsWith("http://", true) || it.startsWith("https://", true) }

    private fun buildQrContent(uuid: String): String {
        val trimmed = uuid.trim()
        return if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "$AUTH_BASE/api/logbox/oauth2/image.do?confine=0&uuid=${URLEncoder.encode(trimmed, "UTF-8")}"
        }
    }

    fun buildLoginWebUrl(timeMs: Long = System.currentTimeMillis()): String =
        "$WEB_BASE/api/portal/unifyLoginForPC.action" +
            "?appId=$APP_ID_PC" +
            "&clientType=$CLIENT_TYPE_LOGIN" +
            "&returnURL=${URLEncoder.encode(RETURN_URL, "UTF-8")}" +
            "&timeStamp=$timeMs"

    private fun extractHtmlParam(html: String, key: String): String {
        val patterns = listOf(
            Regex("""(?:var\s+|["'])$key["']?\s*[:=]\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""name=["']$key["'][^>]*value=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        )
        for (p in patterns) {
            val found = p.find(html)?.groupValues?.getOrNull(1)?.trim()
            if (!found.isNullOrBlank()) return found
        }
        return ""
    }

    private fun resolveRedirectAbsolute(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "$AUTH_BASE$trimmed"
            else -> trimmed
        }
    }

    private fun extractSessionError(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        if (text.startsWith("{")) {
            val msg = runCatching {
                val obj = JSONObject(text)
                val code = obj.optString("res_code").ifBlank { obj.optString("errorCode") }
                val message = obj.optString("res_message")
                    .ifBlank { obj.optString("errorMsg") }
                    .ifBlank { obj.optString("msg") }
                    .ifBlank { obj.optString("message") }
                when {
                    message.isNotBlank() && code.isNotBlank() -> "$message（$code）"
                    message.isNotBlank() -> message
                    code.isNotBlank() && code != "0" -> "错误码 $code"
                    else -> ""
                }
            }.getOrDefault("")
            if (msg.isNotBlank()) return msg
        }
        fun xmlTag(tag: String): String =
            Regex("<$tag>\\s*([^<]*?)\\s*</$tag>", RegexOption.IGNORE_CASE)
                .find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val xmlCode = xmlTag("code").ifBlank { xmlTag("errorCode") }
        val xmlMsg = xmlTag("message").ifBlank { xmlTag("msg") }
        return when {
            xmlMsg.isNotBlank() && xmlCode.isNotBlank() -> "$xmlMsg（$xmlCode）"
            xmlMsg.isNotBlank() -> xmlMsg
            xmlCode.isNotBlank() -> "错误码 $xmlCode"
            else -> ""
        }
    }

    /**
     * 解析二维码轮询状态码（优先匹配中文 msg，兼容天翼不同版本状态码）：
     * - 0: 已确认登录成功（调用方继续读取 redirectUrl）
     * - -11002: 已扫码，等待手机端确认
     * - -11001: 二维码已过期
     * - -106 / -100 / -11000 / 1 / 1000: 等待扫码
     */
    fun classifyQrPollStatus(status: Int, msg: String): Cloud189PollResult? {
        val m = msg.trim()
        if (m.contains("设备锁") || m.contains("50002") || m.contains("二次验证")) {
            return Cloud189PollResult.Error(formatLoginError(m), isTerminal = true)
        }
        if (m.contains("取消")) return Cloud189PollResult.Cancelled
        if (m.contains("过期") || m.contains("失效")) return Cloud189PollResult.Expired
        if ((m.contains("已扫") || m.contains("扫描成功")) && !m.contains("未扫")) {
            return Cloud189PollResult.Scanned
        }
        if (m.contains("未扫") || m.contains("等待")) return Cloud189PollResult.Pending

        return when (status) {
            0 -> null // 由调用方处理 redirectUrl
            -11002 -> Cloud189PollResult.Scanned
            -11001 -> Cloud189PollResult.Expired
            -106, -100, -11000, 1, 1000, Int.MIN_VALUE -> Cloud189PollResult.Pending
            else -> Cloud189PollResult.Pending
        }
    }

    private fun formatLoginError(raw: String?): String {
        val msg = raw?.trim().orEmpty()
        if (msg.isEmpty()) return "天翼云盘接口返回异常，请稍后重试"
        return if (
            msg.contains("设备锁") ||
            msg.contains("deviceId", ignoreCase = true) ||
            msg.contains("device", ignoreCase = true) ||
            msg.contains("二次验证") ||
            msg.contains("50002")
        ) {
            "触发天翼账号设备锁验证，请先登录 e.dlife.cn 关闭设备锁后重新扫码（$msg）"
        } else {
            msg
        }
    }

    private fun clientWithCookies(jar: CookieJar): OkHttpClient =
        WebDavClient.httpClient.newBuilder()
            .cookieJar(jar)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

    // ---------------- 二维码登录流程 ----------------

    suspend fun requestQrCode(): Result<Cloud189QrSession> = withContext(Dispatchers.IO) {
        runCatching {
            val jar = InMemoryCookieJar()
            val client = clientWithCookies(jar)
            val nowMs = System.currentTimeMillis()

            // Step 1: 访问统一登录入口获取重定向后的 lt / reqId / paramId / returnUrl
            val entryUrl = buildLoginWebUrl(nowMs)

            val entryReq = Request.Builder()
                .url(entryUrl)
                .get()
                .header("User-Agent", USER_AGENT)
                .header("Referer", "$WEB_BASE/")
                .build()

            var lt = ""
            var reqId = ""
            var paramId = ""
            var returnUrl = RETURN_URL
            var resolvedAppId = APP_ID_PC
            var resolvedClientType = CLIENT_TYPE_LOGIN
            var loginPageUrl = entryUrl

            client.newCall(entryReq).execute().use { resp ->
                val finalUrl = resp.request.url
                loginPageUrl = finalUrl.toString()
                lt = finalUrl.queryParameter("lt").orEmpty()
                reqId = finalUrl.queryParameter("reqId").orEmpty()
                paramId = finalUrl.queryParameter("paramId").orEmpty()
                (finalUrl.queryParameter("returnUrl") ?: finalUrl.queryParameter("returnURL"))
                    ?.takeIf { it.isNotBlank() }?.let { returnUrl = it }
                finalUrl.queryParameter("appId")?.takeIf { it.isNotBlank() }?.let { resolvedAppId = it }
                finalUrl.queryParameter("clientType")?.takeIf { it.isNotBlank() }?.let { resolvedClientType = it }

                val html = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                if (html.isNotBlank()) {
                    if (lt.isBlank()) lt = extractHtmlParam(html, "lt")
                    if (reqId.isBlank()) reqId = extractHtmlParam(html, "reqId")
                    if (paramId.isBlank()) paramId = extractHtmlParam(html, "paramId")
                    if (returnUrl == RETURN_URL) {
                        extractHtmlParam(html, "returnUrl").takeIf { it.isNotBlank() }?.let { returnUrl = it }
                    }
                }
            }

            // Step 2: 若缺 paramId / lt / returnUrl，补充拉取 appConf.do
            if (paramId.isBlank() || returnUrl.isBlank()) {
                val confBody = FormBody.Builder()
                    .add("version", "2.0")
                    .add("appKey", resolvedAppId)
                    .build()
                val confReq = Request.Builder()
                    .url("$AUTH_BASE/api/logbox/oauth2/appConf.do")
                    .post(confBody)
                    .header("User-Agent", USER_AGENT)
                    .header("Origin", AUTH_BASE)
                    .header("Referer", loginPageUrl.ifBlank { "$AUTH_BASE/" })
                    .apply {
                        if (lt.isNotBlank()) header("lt", lt)
                        if (reqId.isNotBlank()) header("REQID", reqId)
                    }
                    .build()
                runCatching {
                    client.newCall(confReq).execute().use { resp ->
                        val text = resp.body?.string().orEmpty()
                        val data = JSONObject(text).optJSONObject("data")
                        if (data != null) {
                            if (paramId.isBlank()) paramId = data.optString("paramId", "")
                            if (returnUrl.isBlank()) returnUrl = data.optString("returnUrl", RETURN_URL)
                        }
                    }
                }
            }

            // Step 3: 申请登录二维码 UUID
            val uuidBody = FormBody.Builder()
                .add("appId", resolvedAppId)
                .build()
            val uuidReq = Request.Builder()
                .url("$AUTH_BASE/api/logbox/oauth2/getUUID.do")
                .post(uuidBody)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json;charset=UTF-8")
                .header("Origin", AUTH_BASE)
                .header("Referer", loginPageUrl.ifBlank { "$AUTH_BASE/" })
                .apply {
                    if (lt.isNotBlank()) header("lt", lt)
                    if (reqId.isNotBlank()) header("REQID", reqId)
                }
                .build()

            val uuidJson = client.newCall(uuidReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("天翼云盘二维码获取失败（HTTP ${resp.code}）")
                }
                JSONObject(resp.body?.string().orEmpty())
            }

            val uuid = uuidJson.optString("uuid").trim()
            val encryUuid = uuidJson.optString("encryuuid").trim()
            val encodeUuid = uuidJson.optString("encodeuuid").trim()
            if (uuid.isEmpty() && encodeUuid.isEmpty()) {
                val msg = uuidJson.optString("msg").ifBlank { uuidJson.optString("message") }
                error(formatLoginError(msg.ifBlank { "未返回登录二维码参数" }))
            }

            // Step 4: 尝试拉取官方二维码图片（若服务端直接返回有效二维码图片则优先展示，避免自拼 URL 导致 App 无法识别）
            val imageCandidates = listOfNotNull(
                encodeUuid.takeIf { it.isNotBlank() }?.let {
                    "$AUTH_BASE/api/logbox/oauth2/image.do?confine=0&uuid=${URLEncoder.encode(it, "UTF-8")}"
                },
                uuid.takeIf { it.isNotBlank() && !it.startsWith("http", true) }?.let {
                    "$AUTH_BASE/api/logbox/oauth2/image.do?confine=0&uuid=${URLEncoder.encode(it, "UTF-8")}"
                },
            ).distinct()

            var qrImageBytes: ByteArray? = null
            for (imgUrl in imageCandidates) {
                val fetched = runCatching {
                    val imgReq = Request.Builder()
                        .url(imgUrl)
                        .get()
                        .header("User-Agent", USER_AGENT)
                        .header("Referer", loginPageUrl.ifBlank { "$AUTH_BASE/" })
                        .apply {
                            if (lt.isNotBlank()) header("lt", lt)
                            if (reqId.isNotBlank()) header("REQID", reqId)
                        }
                        .build()
                    client.newCall(imgReq).execute().use { resp ->
                        val ctype = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                        if (resp.isSuccessful && ctype.startsWith("image/")) {
                            resp.body?.bytes()?.takeIf { it.size > 200 }
                        } else null
                    }
                }.getOrNull()
                if (fetched != null) {
                    qrImageBytes = fetched
                    break
                }
            }

            val rawTokenForQr = uuid.ifBlank { encodeUuid }
            Cloud189QrSession(
                uuid = uuid.ifBlank { encodeUuid },
                encryUuid = encryUuid,
                encodeUuid = encodeUuid,
                qrContent = buildQrContent(rawTokenForQr),
                qrImageBytes = qrImageBytes,
                loginUrl = entryUrl,
                paramId = paramId,
                returnUrl = returnUrl.ifBlank { RETURN_URL },
                lt = lt,
                reqId = reqId,
                clientType = resolvedClientType,
                appId = resolvedAppId,
                createdAtMs = nowMs,
                cookieJar = jar,
            )
        }
    }

    suspend fun pollQrLogin(qr: Cloud189QrSession): Cloud189PollResult = withContext(Dispatchers.IO) {
        runCatching {
            val client = clientWithCookies(qr.cookieJar)
            val nowMs = System.currentTimeMillis()
            val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(nowMs))

            val body = FormBody.Builder()
                .add("appId", qr.appId)
                .add("encryuuid", qr.encryUuid)
                .add("date", dateStr)
                .add("uuid", qr.uuid)
                .add("returnUrl", qr.returnUrl)
                .add("clientType", qr.clientType)
                .add("timeStamp", nowMs.toString())
                .add("cb_SaveName", "3")
                .add("isOauth2", "false")
                .add("state", "")
                .add("paramId", qr.paramId)
                .apply {
                    if (qr.encodeUuid.isNotBlank()) add("encodeuuid", qr.encodeUuid)
                }
                .build()

            val req = Request.Builder()
                .url("$AUTH_BASE/api/logbox/oauth2/qrcodeLoginState.do")
                .post(body)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json;charset=UTF-8")
                .header("Origin", AUTH_BASE)
                .header("Referer", qr.loginUrl.ifBlank { "$AUTH_BASE/" })
                .apply {
                    if (qr.lt.isNotBlank()) header("lt", qr.lt)
                    if (qr.reqId.isNotBlank()) header("REQID", qr.reqId)
                }
                .build()

            val json = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@runCatching Cloud189PollResult.Error("状态轮询失败（HTTP ${resp.code}）")
                }
                val text = resp.body?.string().orEmpty()
                runCatching { JSONObject(text) }.getOrNull()
                    ?: return@runCatching Cloud189PollResult.Error("扫码状态返回格式异常，可尝试使用「网页/短信登录」")
            }

            val status = json.optInt("status", Int.MIN_VALUE)
            val msg = json.optString("msg").ifBlank { json.optString("message") }

            val classified = classifyQrPollStatus(status, msg)
            if (classified != null) return@runCatching classified

            if (status == 0) {
                val dataObj = json.optJSONObject("data")
                val rawRedirect = json.optString("redirectUrl")
                    .ifBlank { json.optString("redirectURL") }
                    .ifBlank { json.optString("toUrl") }
                    .ifBlank { json.optString("url") }
                    .ifBlank { dataObj?.optString("redirectUrl").orEmpty() }
                    .ifBlank { dataObj?.optString("toUrl").orEmpty() }
                    .trim()
                if (rawRedirect.isEmpty()) {
                    return@runCatching Cloud189PollResult.Error(
                        "授权成功但未返回 redirectUrl，请刷新二维码或使用「网页/短信登录」",
                        isTerminal = true,
                    )
                }
                val (session, errDetail) = exchangeSessionByRedirect(client, resolveRedirectAbsolute(rawRedirect))
                if (session == null) {
                    return@runCatching Cloud189PollResult.Error(
                        formatLoginError(errDetail ?: "换取天翼云盘会话失败，请检查是否开启设备锁，或改用「网页/短信登录」"),
                        isTerminal = true,
                    )
                }
                Cloud189PollResult.Success(session)
            } else {
                Cloud189PollResult.Pending
            }
        }.getOrElse { err ->
            Cloud189PollResult.Error(formatLoginError(err.message))
        }
    }

    /**
     * 供内嵌 WebView 网页/短信登录成功后换取天翼云盘 API Session：
     * 将 WebView CookieManager 的 Cookie 注入临时 CookieJar 后执行 redirectUrl 交换。
     */
    suspend fun exchangeSessionFromWebLogin(
        redirectUrl: String,
        cookieHeaders: Map<String, String>,
    ): Result<Cloud189Session> = withContext(Dispatchers.IO) {
        runCatching {
            val jar = InMemoryCookieJar()
            cookieHeaders.forEach { (urlStr, cookieLine) ->
                val httpUrl = urlStr.toHttpUrlOrNull() ?: return@forEach
                val parsed = cookieLine.split(';')
                    .mapNotNull { part -> Cookie.parse(httpUrl, part.trim()) }
                if (parsed.isNotEmpty()) {
                    jar.saveFromResponse(httpUrl, parsed)
                }
            }
            val client = clientWithCookies(jar)
            val absolute = resolveRedirectAbsolute(redirectUrl)
            val (session, errDetail) = exchangeSessionByRedirect(client, absolute)
            session ?: error(formatLoginError(errDetail ?: "未能从网页登录结果换取天翼云盘会话"))
        }
    }

    private fun exchangeSessionByRedirect(
        client: OkHttpClient,
        redirectUrl: String,
    ): Pair<Cloud189Session?, String?> {
        var accessTokenHint = redirectUrl.toHttpUrlOrNull()?.queryParameter("accessToken").orEmpty()
        var finalRedirectUrl = redirectUrl
        runCatching {
            val followReq = Request.Builder()
                .url(redirectUrl)
                .get()
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(followReq).execute().use { resp ->
                finalRedirectUrl = resp.request.url.toString()
                if (accessTokenHint.isBlank()) {
                    accessTokenHint = resp.request.url.queryParameter("accessToken").orEmpty()
                }
            }
        }

        val candidates = listOf(finalRedirectUrl, redirectUrl)
            .filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .distinct()

        var lastError: String? = null
        for (candidate in candidates) {
            val sessionUrl = "$API_BASE/getSessionForPC.action" +
                "?redirectURL=${URLEncoder.encode(candidate, "UTF-8")}" +
                "&appId=$APP_ID_PC" +
                "&clientType=$CLIENT_TYPE_PC" +
                "&version=$CLIENT_VERSION" +
                "&channelId=$CHANNEL_ID" +
                "&noCache=${System.currentTimeMillis()}"

            val sessionReq = Request.Builder()
                .url(sessionUrl)
                .get()
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json;charset=UTF-8")
                .header("Referer", "$WEB_BASE/")
                .build()

            val result = runCatching {
                client.newCall(sessionReq).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val parsed = parseSessionPayload(raw)
                    if (parsed != null) {
                        val enriched = if (parsed.accessToken.isBlank() && accessTokenHint.isNotBlank()) {
                            parsed.copy(accessToken = accessTokenHint)
                        } else {
                            parsed
                        }
                        return@use enriched to null
                    }
                    val detail = extractSessionError(raw)
                    null to (detail.ifBlank { "会话交换失败（HTTP ${resp.code}）" })
                }
            }.getOrElse { err -> null to (err.message ?: "会话交换网络异常") }

            if (result.first != null) return result
            if (!result.second.isNullOrBlank()) lastError = result.second
        }

        if (accessTokenHint.isNotBlank()) {
            val refreshed = refreshSessionByAccessToken(accessTokenHint)
            if (refreshed != null) return refreshed to null
        }
        return null to lastError
    }

    private fun refreshSessionByAccessToken(accessToken: String): Cloud189Session? {
        if (accessToken.isBlank()) return null
        val url = "$API_BASE/getSessionForPC.action" +
            "?appId=$APP_ID_PC" +
            "&accessToken=${URLEncoder.encode(accessToken, "UTF-8")}" +
            "&clientType=$CLIENT_TYPE_PC" +
            "&version=$CLIENT_VERSION" +
            "&channelId=$CHANNEL_ID"
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json;charset=UTF-8")
            .build()
        return runCatching {
            WebDavClient.httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                parseSessionPayload(raw)?.let { parsed ->
                    if (parsed.accessToken.isBlank()) parsed.copy(accessToken = accessToken) else parsed
                }
            }
        }.getOrNull()
    }

    /** 同时兼容 JSON 和 XML 响应格式的 getSessionForPC 返回体 */
    fun parseSessionPayload(raw: String): Cloud189Session? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (text.startsWith("{")) {
            return runCatching {
                val obj = JSONObject(text)
                val sk = obj.optString("sessionKey").trim()
                val ss = obj.optString("sessionSecret").trim()
                if (sk.isEmpty() || ss.isEmpty()) return null
                Cloud189Session(
                    sessionKey = sk,
                    sessionSecret = ss,
                    familySessionKey = obj.optString("familySessionKey").trim(),
                    familySessionSecret = obj.optString("familySessionSecret").trim(),
                    accessToken = obj.optString("accessToken").trim(),
                    refreshToken = obj.optString("refreshToken").trim(),
                    loginName = obj.optString("loginName").trim(),
                )
            }.getOrNull()
        }
        // 兼容 XML: <sessionKey>...</sessionKey>
        fun xmlTag(tag: String): String {
            val regex = Regex("<$tag>\\s*([^<]*?)\\s*</$tag>", RegexOption.IGNORE_CASE)
            return regex.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        }
        val sk = xmlTag("sessionKey")
        val ss = xmlTag("sessionSecret")
        if (sk.isEmpty() || ss.isEmpty()) return null
        return Cloud189Session(
            sessionKey = sk,
            sessionSecret = ss,
            familySessionKey = xmlTag("familySessionKey"),
            familySessionSecret = xmlTag("familySessionSecret"),
            accessToken = xmlTag("accessToken"),
            refreshToken = xmlTag("refreshToken"),
            loginName = xmlTag("loginName"),
        )
    }

    // ---------------- 会话获取与自动续期 ----------------

    private fun resolveActiveSession(account: StorageAccount): Cloud189Session? {
        sessionCache[account.id]?.let { cached ->
            if (cached.sessionKey.isNotBlank() && cached.sessionSecret.isNotBlank()) return cached
        }
        if (account.cloud189SessionKey.isNotBlank() && account.cloud189SessionSecret.isNotBlank()) {
            val restored = Cloud189Session(
                sessionKey = account.cloud189SessionKey,
                sessionSecret = account.cloud189SessionSecret,
                familySessionKey = account.cloud189FamilySessionKey,
                familySessionSecret = account.cloud189FamilySessionSecret,
                accessToken = account.queryToken,
                refreshToken = account.refreshToken,
                loginName = account.deviceId,
            )
            sessionCache[account.id] = restored
            return restored
        }
        if (account.queryToken.isNotBlank()) {
            val refreshed = refreshSessionByAccessToken(account.queryToken)
            if (refreshed != null) {
                sessionCache[account.id] = refreshed
                onTokenRefreshed?.invoke(account.id, refreshed)
                return refreshed
            }
        }
        return null
    }

    private fun tryRefreshSession(account: StorageAccount, old: Cloud189Session): Cloud189Session? {
        val token = old.accessToken.ifBlank { account.queryToken }
        if (token.isBlank()) return null
        val refreshed = refreshSessionByAccessToken(token) ?: return null
        sessionCache[account.id] = refreshed
        onTokenRefreshed?.invoke(account.id, refreshed)
        return refreshed
    }

    private data class SignedResponse(
        val code: Int,
        val body: String,
    )

    private fun isSessionInvalid(resp: SignedResponse): Boolean {
        if (resp.code == 401 || resp.code == 403) return true
        val lower = resp.body.lowercase(Locale.ROOT)
        return lower.contains("invalidsessionkey") ||
            lower.contains("sessionexpired") ||
            lower.contains("invalid_session")
    }

    internal fun isSignatureOrDateError(httpCode: Int, body: String): Boolean {
        if (httpCode == 404) return true
        val lower = body.lowercase(Locale.ROOT)
        return lower.contains("date/signature") ||
            lower.contains("invalidsignature") ||
            lower.contains("invalid_signature") ||
            lower.contains("accesstokensignature") ||
            (lower.contains("signature") && (
                lower.contains("null") ||
                    lower.contains("invalid") ||
                    lower.contains("error") ||
                    lower.contains("not match") ||
                    lower.contains("mismatch") ||
                    lower.contains("fail")
                )) ||
            (lower.contains("not match") && lower.contains("sign")) ||
            (lower.contains("timestamp") && (
                lower.contains("null") ||
                    lower.contains("invalid") ||
                    lower.contains("expire")
                ))
    }

    private fun isSignatureOrDateError(resp: SignedResponse): Boolean =
        isSignatureOrDateError(resp.code, resp.body)

    private fun executeSignedGet(
        sessionKey: String,
        sessionSecret: String,
        accessToken: String,
        openRequestPath: String,
        queryParams: List<Pair<String, String>>,
        mode: ApiAuthMode,
    ): SignedResponse {
        val requestPath = when (mode) {
            ApiAuthMode.PC_LEGACY_HMAC -> openRequestPath.removePrefix("/open")
            ApiAuthMode.PC_ROOT_LEGACY_HMAC -> openRequestPath.removePrefix("/open/file").removePrefix("/open")
            else -> openRequestPath
        }
        val usesMd5 = mode == ApiAuthMode.OPEN_MD5_WEB ||
            mode == ApiAuthMode.OPEN_MD5_PC ||
            mode == ApiAuthMode.OPEN_MD5_ACCESS_TOKEN
        val effectiveParams = buildList {
            addAll(queryParams)
            if (usesMd5 && none { it.first.equals("noCache", true) }) {
                add("noCache" to Math.random().toString())
            }
        }
        val queryString = effectiveParams.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val url = if (queryString.isEmpty()) "$API_BASE$requestPath" else "$API_BASE$requestPath?$queryString"

        val reqBuilder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json;charset=UTF-8")
            .header("X-Request-ID", UUID.randomUUID().toString())
            .header("User-Agent", USER_AGENT)

        when (mode) {
            ApiAuthMode.PC_LEGACY_HMAC, ApiAuthMode.PC_ROOT_LEGACY_HMAC -> {
                val dateHeader = rfc1123Date()
                val sig = signSessionRequest(
                    sessionKey = sessionKey,
                    sessionSecret = sessionSecret,
                    method = "GET",
                    requestUri = requestPath,
                    dateHeader = dateHeader,
                )
                reqBuilder
                    .header("Date", dateHeader)
                    .header("X-Request-Date", dateHeader)
                    .header("Signature", sig)
                    .header("SessionKey", sessionKey)
            }
            ApiAuthMode.OPEN_HMAC -> {
                val dateHeader = rfc1123Date()
                val sig = signSessionRequest(
                    sessionKey = sessionKey,
                    sessionSecret = sessionSecret,
                    method = "GET",
                    requestUri = requestPath,
                    dateHeader = dateHeader,
                )
                reqBuilder
                    .header("Sign-Type", "1")
                    .header("Date", dateHeader)
                    .header("X-Request-Date", dateHeader)
                    .header("Signature", sig)
                    .header("SessionKey", sessionKey)
            }
            ApiAuthMode.OPEN_MD5_WEB, ApiAuthMode.OPEN_MD5_PC -> {
                val ts = System.currentTimeMillis()
                val appKey = if (mode == ApiAuthMode.OPEN_MD5_WEB) APP_KEY_OPEN else APP_ID_PC
                val sig = signOpenApiParams(effectiveParams, ts, appKey)
                val dateHeader = rfc1123Date(ts)
                reqBuilder
                    .header("Sign-Type", "1")
                    .header("Timestamp", ts.toString())
                    .header("AppKey", appKey)
                    .header("Date", dateHeader)
                    .header("X-Request-Date", dateHeader)
                    .header("Signature", sig)
                    .header("SessionKey", sessionKey)
            }
            ApiAuthMode.OPEN_HMAC_ACCESS_TOKEN -> {
                val dateHeader = rfc1123Date()
                val sig = signAccessTokenRequest(
                    accessToken = accessToken,
                    sessionSecret = sessionSecret,
                    method = "GET",
                    requestUri = requestPath,
                    dateHeader = dateHeader,
                )
                reqBuilder
                    .header("Sign-Type", "1")
                    .header("Date", dateHeader)
                    .header("X-Request-Date", dateHeader)
                    .header("Signature", sig)
                    .header("AccessToken", accessToken)
            }
            ApiAuthMode.OPEN_MD5_ACCESS_TOKEN -> {
                val ts = System.currentTimeMillis()
                val sig = signOpenApiParams(effectiveParams, ts, APP_KEY_OPEN, accessToken = accessToken)
                val dateHeader = rfc1123Date(ts)
                reqBuilder
                    .header("Sign-Type", "1")
                    .header("Timestamp", ts.toString())
                    .header("AppKey", APP_KEY_OPEN)
                    .header("Date", dateHeader)
                    .header("X-Request-Date", dateHeader)
                    .header("Signature", sig)
                    .header("AccessToken", accessToken)
            }
        }

        return apiClient.newCall(reqBuilder.build()).execute().use { resp ->
            SignedResponse(resp.code, resp.body?.string().orEmpty())
        }
    }

    private fun parseApiErrorMessage(raw: String): String {
        val errJson = runCatching { JSONObject(raw) }.getOrNull()
        if (errJson != null) {
            val resCode = errJson.optString("res_code").ifBlank { errJson.optString("errorCode") }
            val msg = errJson.optString("res_message")
                .ifBlank { errJson.optString("errorMsg") }
                .ifBlank { errJson.optString("msg") }
                .ifBlank { errJson.optString("message") }
            if (msg.isNotBlank()) return msg
            if (resCode.isNotBlank() && resCode != "0") return "错误码 $resCode"
        }
        return extractSessionError(raw)
    }

    private fun isSuccessJson(json: JSONObject): Boolean {
        val resCode = json.optString("res_code", "0")
        val errorCode = json.optString("errorCode", "")
        val okRes = resCode.isEmpty() || resCode == "0"
        val okErr = errorCode.isEmpty() || errorCode == "0"
        return okRes && okErr
    }

    private fun callWithAutoRefresh(
        account: StorageAccount,
        useFamilyKey: Boolean,
        requestPath: String,
        queryParams: List<Pair<String, String>>,
    ): Result<JSONObject> {
        var session = resolveActiveSession(account)
            ?: return Result.failure(IllegalStateException("天翼云盘会话已失效，请重新登录"))

        fun pickKey(s: Cloud189Session): Pair<String, String> =
            if (useFamilyKey && s.familySessionKey.isNotBlank() && s.familySessionSecret.isNotBlank()) {
                s.familySessionKey to s.familySessionSecret
            } else {
                s.sessionKey to s.sessionSecret
            }

        val cacheKey = authModeCacheKey(account.id, useFamilyKey)
        val preferred = preferredAuthMode[cacheKey]
        val orderedModes = buildList {
            if (preferred != null) add(preferred)
            ApiAuthMode.entries.forEach { if (it != preferred) add(it) }
        }

        var lastResp: SignedResponse? = null
        var lastError: String? = null

        for (mode in orderedModes) {
            if (mode == ApiAuthMode.PC_ROOT_LEGACY_HMAC && useFamilyKey) continue
            val requiresAccessToken = mode == ApiAuthMode.OPEN_HMAC_ACCESS_TOKEN || mode == ApiAuthMode.OPEN_MD5_ACCESS_TOKEN
            if (requiresAccessToken && session.accessToken.isBlank()) continue

            val (k1, s1) = pickKey(session)
            var resp = executeSignedGet(k1, s1, session.accessToken, requestPath, queryParams, mode)
            if (isSessionInvalid(resp)) {
                val refreshed = tryRefreshSession(account, session)
                if (refreshed != null) {
                    session = refreshed
                    val (k2, s2) = pickKey(session)
                    if (!requiresAccessToken || session.accessToken.isNotBlank()) {
                        resp = executeSignedGet(k2, s2, session.accessToken, requestPath, queryParams, mode)
                    }
                }
            }
            lastResp = resp

            if (resp.code in 200..299) {
                val json = runCatching { JSONObject(resp.body) }.getOrNull()
                if (json != null && isSuccessJson(json)) {
                    preferredAuthMode[cacheKey] = mode
                    return Result.success(json)
                }
                val errMsg = parseApiErrorMessage(resp.body)
                lastError = errMsg.ifBlank { "天翼云盘返回格式异常" }
                if (!isSignatureOrDateError(resp)) {
                    return Result.failure(IllegalStateException(formatLoginError(lastError)))
                }
            } else {
                val errMsg = parseApiErrorMessage(resp.body)
                lastError = errMsg.ifBlank { "天翼云盘请求失败（HTTP ${resp.code}）" }
                if (!isSignatureOrDateError(resp)) {
                    return Result.failure(IllegalStateException(formatLoginError(lastError)))
                }
            }
        }

        val fallback = lastError ?: lastResp?.let { "天翼云盘请求失败（HTTP ${it.code}）" } ?: "天翼云盘请求失败"
        return Result.failure(IllegalStateException(formatLoginError(fallback)))
    }

    // ---------------- 连接测试 & 目录列表 ----------------

    suspend fun testConnection(account: StorageAccount): Result<Int> = withContext(Dispatchers.IO) {
        listDirectory(account, NODE_ROOT).map { it.size }
    }

    private fun fetchFamilyList(account: StorageAccount): List<Pair<String, String>> {
        val json = callWithAutoRefresh(
            account = account,
            useFamilyKey = true,
            requestPath = "/open/family/manage/getFamilyList.action",
            queryParams = emptyList(),
        ).getOrNull() ?: return emptyList()
        val arr = json.optJSONArray("familyInfoResp") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("familyId").ifBlank { obj.optLong("familyId", 0L).takeIf { it > 0 }?.toString().orEmpty() }
                if (id.isBlank()) continue
                val remark = obj.optString("remarkName").trim()
                val title = if (remark.isNotBlank()) "家庭云 · $remark" else "家庭云 ($id)"
                add(id to title)
            }
        }
    }

    suspend fun listDirectory(account: StorageAccount, nodeId: String): Result<List<Cloud189ChildItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                when (val node = parseNode(nodeId)) {
                    Cloud189Node.VirtualRoot -> {
                        val families = fetchFamilyList(account)
                        if (families.isEmpty()) {
                            listFolderPaged(account, familyId = null, folderId = PERSONAL_ROOT_ID)
                        } else {
                            buildList {
                                add(
                                    Cloud189ChildItem(
                                        nodeId = personalNodeId(PERSONAL_ROOT_ID),
                                        name = "个人云",
                                        uriString = buildUri(account.id, personalNodeId(PERSONAL_ROOT_ID), "个人云"),
                                        isDirectory = true,
                                    )
                                )
                                families.forEach { (famId, title) ->
                                    val fid = familyNodeId(famId, PERSONAL_ROOT_ID)
                                    add(
                                        Cloud189ChildItem(
                                            nodeId = fid,
                                            name = title,
                                            uriString = buildUri(account.id, fid, title),
                                            isDirectory = true,
                                        )
                                    )
                                }
                            }
                        }
                    }
                    is Cloud189Node.Personal -> listFolderPaged(account, familyId = null, folderId = node.id)
                    is Cloud189Node.Family -> listFolderPaged(account, familyId = node.familyId, folderId = node.id)
                }
            }
        }

    private fun listFolderPaged(
        account: StorageAccount,
        familyId: String?,
        folderId: String,
    ): List<Cloud189ChildItem> {
        val isFamily = !familyId.isNullOrBlank()
        val path = if (isFamily) "/open/family/file/listFiles.action" else "/open/file/listFiles.action"
        val items = mutableListOf<Cloud189ChildItem>()
        var pageNum = 1
        while (pageNum <= MAX_PAGES) {
            val params = buildList {
                if (isFamily) add("familyId" to familyId!!)
                add("folderId" to folderId)
                add("iconOption" to ICON_OPTION_THUMB)
                add("mediaType" to "0")
                add("orderBy" to "filename")
                add("descending" to "false")
                add("pageNum" to pageNum.toString())
                add("pageSize" to PAGE_SIZE.toString())
            }
            val json = callWithAutoRefresh(account, useFamilyKey = isFamily, requestPath = path, queryParams = params)
                .getOrThrow()

            val container = json.optJSONObject("fileListAO") ?: json
            val folders = container.optJSONArray("folderList")
            val files = container.optJSONArray("fileList")

            var pageAdded = 0
            if (folders != null) {
                for (i in 0 until folders.length()) {
                    val f = folders.optJSONObject(i) ?: continue
                    val id = f.optString("id").ifBlank { f.optLong("id", 0L).takeIf { it != 0L }?.toString().orEmpty() }
                    val name = f.optString("name").trim()
                    if (id.isEmpty() || name.isEmpty()) continue
                    val node = if (isFamily) familyNodeId(familyId!!, id) else personalNodeId(id)
                    items.add(
                        Cloud189ChildItem(
                            nodeId = node,
                            name = name,
                            uriString = buildUri(account.id, node, name),
                            isDirectory = true,
                            lastModified = parseTimeMs(f.optString("lastOpTime").ifBlank { f.optString("createDate") }),
                        )
                    )
                    pageAdded++
                }
            }
            if (files != null) {
                for (i in 0 until files.length()) {
                    val f = files.optJSONObject(i) ?: continue
                    val id = f.optString("id").ifBlank { f.optString("fileId") }
                        .ifBlank { f.optLong("id", 0L).takeIf { it != 0L }?.toString().orEmpty() }
                    val name = f.optString("name").ifBlank { f.optString("fileName") }.trim()
                    if (id.isEmpty() || name.isEmpty()) continue
                    val size = f.optLong("size", f.optLong("fileSize", 0L))
                    val iconObj = f.optJSONObject("icon")
                    val thumb = extractBestThumbnailUrl(
                        iconObj?.optString("max600"),
                        iconObj?.optString("largeUrl"),
                        iconObj?.optString("mediumUrl"),
                        iconObj?.optString("smallUrl"),
                    )
                    val node = if (isFamily) familyNodeId(familyId!!, id) else personalNodeId(id)
                    items.add(
                        Cloud189ChildItem(
                            nodeId = node,
                            name = name,
                            uriString = buildUri(account.id, node, name),
                            isDirectory = false,
                            sizeBytes = size,
                            lastModified = parseTimeMs(f.optString("lastOpTime").ifBlank { f.optString("createDate") }),
                            thumbnailUrl = thumb,
                        )
                    )
                    pageAdded++
                }
            }

            val totalCount = container.optInt("count", 0)
            if (pageAdded == 0 || pageAdded < PAGE_SIZE || (totalCount > 0 && items.size >= totalCount)) {
                break
            }
            pageNum++
        }
        return items
    }

    // ---------------- 直链解析 ----------------

    fun resolveStreamBlocking(
        account: StorageAccount,
        nodeId: String,
        forceRefresh: Boolean = false,
    ): ResolvedStream? {
        val cacheKey = streamCacheKey(account.id, nodeId)
        if (!forceRefresh) {
            val now = System.currentTimeMillis()
            streamUrlCache[cacheKey]?.let { cached ->
                if (cached.expiresAtMs > now) return cached.stream
                streamUrlCache.remove(cacheKey, cached)
            }
        }
        val (path, params, isFamily) = when (val node = parseNode(nodeId)) {
            is Cloud189Node.Personal -> Triple(
                "/open/file/getFileDownloadUrl.action",
                listOf("fileId" to node.id),
                false,
            )
            is Cloud189Node.Family -> Triple(
                "/open/family/file/getFileDownloadUrl.action",
                listOf("fileId" to node.id, "familyId" to node.familyId),
                true,
            )
            Cloud189Node.VirtualRoot -> return null
        }

        val json = callWithAutoRefresh(
            account = account,
            useFamilyKey = isFamily,
            requestPath = path,
            queryParams = params,
        ).getOrNull() ?: return null

        val rawUrl = json.optString("fileDownloadUrl").ifBlank { json.optString("downloadUrl") }
        val cleanUrl = normalizeDownloadUrl(rawUrl)
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
            return null
        }
        return ResolvedStream(
            url = cleanUrl,
            headers = mapOf(
                "User-Agent" to USER_AGENT,
            ),
            streamLabel = "天翼原画直链",
        ).also { resolved ->
            streamUrlCache[cacheKey] = CachedStream(
                stream = resolved,
                expiresAtMs = System.currentTimeMillis() + STREAM_CACHE_TTL_MS,
            )
        }
    }

    private fun parseTimeMs(raw: String?): Long {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return 0L
        val patterns = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        )
        for (p in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(p, Locale.US).parse(s)?.time
            }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return 0L
    }
}
