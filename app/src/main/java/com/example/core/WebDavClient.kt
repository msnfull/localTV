package com.example.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URI
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

data class WebDavItem(
    val url: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
)

data class ResolvedStream(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val streamLabel: String? = null,
)

/**
 * 基于 OkHttp 的高兼容 WebDAV 客户端（借鉴 TVBox / FongMi / Alist 最佳实践）：
 * 1. 修复 Android 原生 HttpURLConnection 不支持 PROPFIND（抛 ProtocolException）的致命问题
 * 2. 手动安全跟随 301/302/303/307/308 重定向：跨域跳转（如 Alist → 阿里/夸克/115 CDN）时自动剥离 Authorization，避免 400/403
 * 3. 完整支持中文 URL 解码、命名空间无关 XML 解析、XXE 防护与友好中文错误提示
 */
object WebDavClient {

    private const val MAX_REDIRECTS = 6
    private val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
    private val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8" ?>
<D:propfind xmlns:D="DAV:">
  <D:prop>
    <D:displayname/>
    <D:resourcetype/>
    <D:getcontentlength/>
    <D:getlastmodified/>
  </D:prop>
</D:propfind>"""

    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "http://$trimmed"
        }
        return withScheme.trimEnd('/')
    }

    fun buildBasicAuthHeader(username: String, password: String): String? {
        if (username.isEmpty() && password.isEmpty()) return null
        val encoded = Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8))
        return "Basic $encoded"
    }

    fun defaultDisplayName(url: String): String {
        val parsed = runCatching { URI(normalizeUrl(url)) }.getOrNull() ?: return "WebDAV"
        val seg = parsed.rawPath?.trimEnd('/')?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
        val host = parsed.host ?: "WebDAV"
        return if (seg != null) "$seg ($host)" else host
    }

    fun isSameOrigin(urlA: String, urlB: String): Boolean {
        val a = urlA.toHttpUrlOrNull() ?: return false
        val b = urlB.toHttpUrlOrNull() ?: return false
        return a.host.equals(b.host, ignoreCase = true) && a.port == b.port
    }

    /** 仅在同源（host+port 一致）时附加 Authorization 头，防止重定向到云盘 CDN 时触发 403 */
    private fun applyAuthIfSameOrigin(
        builder: Request.Builder,
        targetUrl: String,
        originUrl: String,
        authHeader: String?,
    ) {
        if (!authHeader.isNullOrBlank() && isSameOrigin(originUrl, targetUrl)) {
            builder.header("Authorization", authHeader)
        }
    }

    suspend fun testConnection(
        url: String,
        username: String,
        password: String,
    ): Result<Int> {
        val normalized = normalizeUrl(url)
        if (normalized.isEmpty()) return Result.failure(IllegalArgumentException("请输入 WebDAV 地址"))
        val auth = buildBasicAuthHeader(username.trim(), password)
        return listDirectory(normalized, auth).map { it.size }
    }

    suspend fun listDirectory(
        dirUrl: String,
        authHeader: String?,
    ): Result<List<WebDavItem>> = withContext(Dispatchers.IO) {
        val originUrl = normalizeUrl(dirUrl)
        if (originUrl.isEmpty()) return@withContext Result.failure(IllegalArgumentException("WebDAV 地址为空"))
        var currentUrl = if (originUrl.endsWith("/")) originUrl else "$originUrl/"
        val reqBody = PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE)

        try {
            var redirects = 0
            while (redirects <= MAX_REDIRECTS) {
                val reqBuilder = Request.Builder()
                    .url(currentUrl)
                    .method("PROPFIND", reqBody)
                    .header("Depth", "1")
                    .header("Accept", "application/xml, text/xml, */*")
                    .header("User-Agent", "LocalTV-Android/4.0")
                applyAuthIfSameOrigin(reqBuilder, currentUrl, originUrl, authHeader)

                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val code = resp.code
                    if (code in listOf(301, 302, 303, 307, 308) && redirects < MAX_REDIRECTS) {
                        val loc = resp.header("Location")
                            ?: return@withContext Result.failure(IllegalStateException("服务器返回重定向但缺少 Location"))
                        val nextUrl = resp.request.url.resolve(loc)?.toString()
                            ?: return@withContext Result.failure(IllegalStateException("无法解析重定向地址：$loc"))
                        currentUrl = nextUrl
                        redirects++
                        return@use
                    }

                    when {
                        code == 401 -> return@withContext Result.failure(
                            IllegalStateException("认证失败（HTTP 401），请检查用户名和密码")
                        )
                        code == 403 -> return@withContext Result.failure(
                            IllegalStateException("无权访问（HTTP 403），请检查账号权限")
                        )
                        code == 404 -> return@withContext Result.failure(
                            IllegalStateException("路径不存在（HTTP 404），请检查初始路径（如 /dav）")
                        )
                        code == 405 -> return@withContext Result.failure(
                            IllegalStateException("该地址不支持 WebDAV（HTTP 405），若是 Alist 可切换为 Alist API 模式")
                        )
                        code !in 200..299 -> return@withContext Result.failure(
                            IllegalStateException("服务器返回 HTTP $code")
                        )
                    }

                    val xml = resp.body?.string().orEmpty()
                    if (!xml.contains("multistatus", ignoreCase = true) && !xml.contains("response", ignoreCase = true)) {
                        return@withContext Result.failure(
                            IllegalStateException("返回的不是 WebDAV 目录数据，请确认路径是否包含 /dav 或切换为 Alist API 模式")
                        )
                    }
                    return@withContext Result.success(parsePropfindXml(xml, currentUrl))
                }
            }
            Result.failure(IllegalStateException("重定向次数过多"))
        } catch (t: Throwable) {
            val msg = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            Result.failure(IllegalStateException("WebDAV 连接失败：$msg", t))
        }
    }

    /**
     * 安全解析可播放直链：跟随 Alist/OpenList/WebDAV 的 302 跳转，
     * 跨域跳转到云盘 CDN 时剥离 Authorization 头，避免 ExoPlayer / MediaMetadataRetriever 报 403。
     */
    fun resolvePlaybackStreamBlocking(
        url: String,
        authHeader: String?,
    ): ResolvedStream {
        val originUrl = url.trim()
        if (!originUrl.startsWith("http://", true) && !originUrl.startsWith("https://", true)) {
            return ResolvedStream(originUrl)
        }
        var currentUrl = originUrl
        var redirects = 0
        try {
            while (redirects < MAX_REDIRECTS) {
                val reqBuilder = Request.Builder()
                    .url(currentUrl)
                    .get()
                    .header("Range", "bytes=0-0")
                    .header("User-Agent", "LocalTV-Android/4.0")
                applyAuthIfSameOrigin(reqBuilder, currentUrl, originUrl, authHeader)
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code in listOf(301, 302, 303, 307, 308)) {
                        val loc = resp.header("Location") ?: return@use
                        val nextUrl = resp.request.url.resolve(loc)?.toString() ?: return@use
                        currentUrl = nextUrl
                        redirects++
                    } else {
                        val headers = buildMap {
                            if (!authHeader.isNullOrBlank() && isSameOrigin(originUrl, currentUrl)) {
                                put("Authorization", authHeader)
                            }
                            put("User-Agent", "LocalTV-Android/4.0")
                        }
                        return ResolvedStream(url = currentUrl, headers = headers)
                    }
                }
            }
        } catch (_: Throwable) {
            // 探测失败时回退原始地址
        }
        val headers = buildMap {
            if (!authHeader.isNullOrBlank() && isSameOrigin(originUrl, currentUrl)) {
                put("Authorization", authHeader)
            }
            put("User-Agent", "LocalTV-Android/4.0")
        }
        return ResolvedStream(url = currentUrl, headers = headers)
    }

    suspend fun resolvePlaybackStream(
        url: String,
        authHeader: String?,
    ): ResolvedStream = withContext(Dispatchers.IO) {
        resolvePlaybackStreamBlocking(url, authHeader)
    }

    suspend fun readBytes(
        url: String,
        authHeader: String?,
        maxBytes: Long = 10_000_000L,
    ): ByteArray? = withContext(Dispatchers.IO) {
        val originUrl = url.trim()
        var currentUrl = originUrl
        var redirects = 0
        try {
            while (redirects < MAX_REDIRECTS) {
                val reqBuilder = Request.Builder()
                    .url(currentUrl)
                    .get()
                    .header("User-Agent", "LocalTV-Android/4.0")
                applyAuthIfSameOrigin(reqBuilder, currentUrl, originUrl, authHeader)

                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code in listOf(301, 302, 303, 307, 308)) {
                        val loc = resp.header("Location") ?: return@withContext null
                        currentUrl = resp.request.url.resolve(loc)?.toString() ?: return@withContext null
                        redirects++
                        return@use
                    }
                    if (!resp.isSuccessful) return@withContext null
                    val body = resp.body ?: return@withContext null
                    val contentLen = body.contentLength()
                    if (contentLen > maxBytes) return@withContext null
                    val bytes = body.bytes()
                    return@withContext if (bytes.size <= maxBytes) bytes else null
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    /** 解析 WebDAV PROPFIND XML（纯 JVM，安全禁用外部实体 XXE） */
    fun parsePropfindXml(xml: String, requestUrl: String): List<WebDavItem> {
        if (xml.isBlank()) return emptyList()
        val baseUri = runCatching {
            URI(if (requestUrl.endsWith("/")) requestUrl else "$requestUrl/")
        }.getOrNull() ?: return emptyList()
        val normalizedRequestPath = normalizePath(baseUri.path)

        val dbf = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            isExpandEntityReferences = false
        }
        val doc = dbf.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val responses = doc.getElementsByTagNameNS("*", "response")
        val items = mutableListOf<WebDavItem>()

        for (i in 0 until responses.length) {
            val resp = responses.item(i) as? Element ?: continue
            val hrefRaw = firstChildTextByLocalName(resp, "href")?.trim().orEmpty()
            if (hrefRaw.isEmpty()) continue

            val resolvedUri = runCatching { baseUri.resolve(hrefRaw) }.getOrNull() ?: continue
            val resolvedPath = normalizePath(resolvedUri.path)
            if (resolvedPath == normalizedRequestPath) continue

            val prop = findFirstDescendantByLocalName(resp, "prop")
            val isDir = prop?.let { findFirstDescendantByLocalName(it, "collection") != null } == true ||
                hrefRaw.endsWith("/")
            val displayName = prop?.let { firstDescendantTextByLocalName(it, "displayname") }
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: resolvedUri.rawPath
                    ?.trimEnd('/')
                    ?.substringAfterLast('/')
                    ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
                    ?.takeIf { it.isNotBlank() }
                ?: continue

            if (displayName.startsWith(".")) continue

            val sizeBytes = prop?.let { firstDescendantTextByLocalName(it, "getcontentlength") }
                ?.trim()
                ?.toLongOrNull()
                ?: 0L
            val lastMod = prop?.let { firstDescendantTextByLocalName(it, "getlastmodified") }
                ?.trim()
                ?.let(::parseHttpDate)
                ?: 0L

            val finalUrl = resolvedUri.toString().let { if (isDir) it.trimEnd('/') else it }
            items += WebDavItem(
                url = finalUrl,
                name = displayName,
                isDirectory = isDir,
                sizeBytes = sizeBytes,
                lastModified = lastMod,
            )
        }
        return items
    }

    private fun normalizePath(path: String?): String {
        val raw = path.orEmpty()
        val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        return decoded.trimEnd('/').ifEmpty { "/" }
    }

    private fun firstChildTextByLocalName(parent: Element, localName: String): String? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val n = children.item(i)
            if (n.nodeType == Node.ELEMENT_NODE && matchesLocalName(n, localName)) {
                return n.textContent
            }
        }
        return null
    }

    private fun findFirstDescendantByLocalName(parent: Element, localName: String): Element? {
        val list = parent.getElementsByTagNameNS("*", localName)
        return if (list.length > 0) list.item(0) as? Element else null
    }

    private fun firstDescendantTextByLocalName(parent: Element, localName: String): String? =
        findFirstDescendantByLocalName(parent, localName)?.textContent

    private fun matchesLocalName(node: Node, name: String): Boolean {
        val local = node.localName ?: node.nodeName.substringAfter(':')
        return local.equals(name, ignoreCase = true)
    }

    private fun parseHttpDate(value: String): Long {
        if (value.isBlank()) return 0L
        val formats = arrayOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEEE, dd-MMM-yy HH:mm:ss zzz",
            "EEE MMM d HH:mm:ss yyyy",
        )
        for (pattern in formats) {
            val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }
            val parsed = runCatching { sdf.parse(value)?.time }.getOrNull()
            if (parsed != null) return parsed
        }
        return 0L
    }
}
