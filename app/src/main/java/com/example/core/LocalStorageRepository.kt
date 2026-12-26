package com.example.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 零权限本地媒体仓库 + TVBox 风格存储空间（WebDAV / Alist）管理：
 * - 通过 SAF (OpenDocumentTree) 持久化授权浏览本地文件夹 / U 盘
 * - 自动扫描应用私有内置及外接存储视频目录（getExternalFilesDirs）
 * - 支持多账号 WebDAV 与 Alist / OpenList 存储空间增删改查、连通测试与直链解析
 * - 本地保存播放进度、继续观看列表与播放器偏好设置
 */
class LocalStorageRepository(private val context: Context) {

    private val sourcesPrefs = context.getSharedPreferences("localtv_sources", Context.MODE_PRIVATE)
    private val webDavCredsPrefs = context.getSharedPreferences("localtv_webdav_creds", Context.MODE_PRIVATE)
    private val storageAccountsPrefs = context.getSharedPreferences("localtv_storage_accounts", Context.MODE_PRIVATE)
    private val progressPrefs = context.getSharedPreferences("localtv_progress", Context.MODE_PRIVATE)
    private val settingsPrefs = context.getSharedPreferences("localtv_settings", Context.MODE_PRIVATE)

    private val lastDirErrors = ConcurrentHashMap<String, String>()

    init {
        QuarkTvClient.onTokenRefreshed = ::updateQuarkTokens
        Cloud189TvClient.onTokenRefreshed = ::updateCloud189Session
    }

    fun getLastDirectoryError(uriString: String?): String? =
        uriString?.let { lastDirErrors[it] }

    // ---------------- 来源管理（SAF 文件夹 + 应用私有目录） ----------------

    fun loadSavedSources(): List<SavedSource> {
        val raw = sourcesPrefs.getString("sources_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val uriStr = obj.optString("uri")
                    if (uriStr.isBlank()) continue
                    add(
                        SavedSource(
                            uriString = uriStr,
                            displayName = obj.optString("name", "视频文件夹"),
                            isSafTree = obj.optBoolean("isSafTree", true),
                            addedAt = obj.optLong("addedAt", 0L),
                            accountId = obj.optString("accountId").takeIf { it.isNotBlank() },
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    // ---------------- TVBox 风格存储空间账号管理（增 / 删 / 改 / 测） ----------------

    fun loadStorageAccounts(): List<StorageAccount> {
        migrateLegacyWebDavIfNeeded()
        val raw = storageAccountsPrefs.getString("accounts_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val serverUrl = obj.optString("serverUrl").takeIf { it.isNotBlank() } ?: continue
                    val protoName = obj.optString("protocol", StorageProtocol.AUTO.name)
                    val proto = StorageProtocol.entries.firstOrNull { it.name == protoName }
                        ?: StorageProtocol.AUTO
                    add(
                        StorageAccount(
                            id = id,
                            name = obj.optString("name", "存储空间"),
                            serverUrl = serverUrl,
                            initialPath = obj.optString("initialPath", ""),
                            username = obj.optString("username", ""),
                            password = obj.optString("password", ""),
                            protocol = proto,
                            addedAt = obj.optLong("addedAt", 0L),
                            deviceId = obj.optString("deviceId", ""),
                            refreshToken = obj.optString("refreshToken", ""),
                            queryToken = obj.optString("queryToken", ""),
                            quarkLinkMethod = obj.optString("quarkLinkMethod", "download").ifBlank { "download" },
                            cloud189SessionKey = obj.optString("cloud189SessionKey", ""),
                            cloud189SessionSecret = obj.optString("cloud189SessionSecret", ""),
                            cloud189FamilySessionKey = obj.optString("cloud189FamilySessionKey", ""),
                            cloud189FamilySessionSecret = obj.optString("cloud189FamilySessionSecret", ""),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun getStorageAccount(accountId: String): StorageAccount? =
        loadStorageAccounts().firstOrNull { it.id == accountId }

    fun updateQuarkTokens(accountId: String, refreshToken: String, deviceId: String) {
        if (accountId.isBlank() || refreshToken.isBlank()) return
        val current = loadStorageAccounts().toMutableList()
        val idx = current.indexOfFirst { it.id == accountId }
        if (idx < 0) return
        val existing = current[idx]
        if (existing.refreshToken == refreshToken && existing.deviceId == deviceId) return
        current[idx] = existing.copy(
            refreshToken = refreshToken,
            deviceId = deviceId.ifBlank { existing.deviceId },
        )
        persistStorageAccounts(current)
    }

    fun updateCloud189Session(accountId: String, session: Cloud189Session) {
        if (accountId.isBlank() || session.sessionKey.isBlank() || session.sessionSecret.isBlank()) return
        val current = loadStorageAccounts().toMutableList()
        val idx = current.indexOfFirst { it.id == accountId }
        if (idx < 0) return
        val existing = current[idx]
        val updated = existing.copy(
            cloud189SessionKey = session.sessionKey,
            cloud189SessionSecret = session.sessionSecret,
            cloud189FamilySessionKey = session.familySessionKey.ifBlank { existing.cloud189FamilySessionKey },
            cloud189FamilySessionSecret = session.familySessionSecret.ifBlank { existing.cloud189FamilySessionSecret },
            queryToken = session.accessToken.ifBlank { existing.queryToken },
            refreshToken = session.refreshToken.ifBlank { existing.refreshToken },
            deviceId = session.loginName.ifBlank { existing.deviceId },
        )
        if (updated == existing) return
        current[idx] = updated
        persistStorageAccounts(current)
    }

    fun saveStorageAccount(account: StorageAccount, addToHome: Boolean = true): SavedSource {
        val cleanId = account.id.ifBlank { UUID.randomUUID().toString() }
        val existing = loadStorageAccounts().firstOrNull { it.id == cleanId }
        val finalAccount = when (account.protocol) {
            StorageProtocol.CLOUD_189_TV -> {
                val cleanName = account.name.trim().ifEmpty { "天翼云盘" }
                if (existing?.cloud189SessionKey != account.cloud189SessionKey) {
                    Cloud189TvClient.clearSession(cleanId)
                }
                account.copy(
                    id = cleanId,
                    name = cleanName,
                    serverUrl = Cloud189TvClient.API_BASE,
                    initialPath = "",
                    deviceId = account.deviceId.ifBlank { existing?.deviceId.orEmpty() },
                    refreshToken = account.refreshToken.ifBlank { existing?.refreshToken.orEmpty() },
                    queryToken = account.queryToken.ifBlank { existing?.queryToken.orEmpty() },
                    cloud189SessionKey = account.cloud189SessionKey.ifBlank { existing?.cloud189SessionKey.orEmpty() },
                    cloud189SessionSecret = account.cloud189SessionSecret.ifBlank { existing?.cloud189SessionSecret.orEmpty() },
                    cloud189FamilySessionKey = account.cloud189FamilySessionKey.ifBlank { existing?.cloud189FamilySessionKey.orEmpty() },
                    cloud189FamilySessionSecret = account.cloud189FamilySessionSecret.ifBlank { existing?.cloud189FamilySessionSecret.orEmpty() },
                )
            }
            StorageProtocol.QUARK_TV -> {
                val cleanName = account.name.trim().ifEmpty { "夸克网盘" }
                if (existing?.refreshToken != account.refreshToken) {
                    QuarkTvClient.clearToken(cleanId)
                }
                account.copy(
                    id = cleanId,
                    name = cleanName,
                    serverUrl = QuarkTvClient.API_BASE,
                    initialPath = "",
                    deviceId = account.deviceId.ifBlank { existing?.deviceId.orEmpty() },
                    refreshToken = account.refreshToken.ifBlank { existing?.refreshToken.orEmpty() },
                    queryToken = account.queryToken.ifBlank { existing?.queryToken.orEmpty() },
                    quarkLinkMethod = account.quarkLinkMethod.ifBlank { "download" },
                )
            }
            else -> {
                val cleanServer = WebDavClient.normalizeUrl(account.serverUrl)
                val cleanPath = account.normalizedInitialPath
                val cleanName = account.name.trim().ifEmpty {
                    WebDavClient.defaultDisplayName("$cleanServer$cleanPath")
                }
                AlistClient.clearToken(cleanId)
                account.copy(
                    id = cleanId,
                    name = cleanName,
                    serverUrl = cleanServer,
                    initialPath = cleanPath,
                    username = account.username.trim(),
                )
            }
        }

        val current = loadStorageAccounts().toMutableList()
        val existingIdx = current.indexOfFirst { it.id == cleanId }
        if (existingIdx >= 0) current[existingIdx] = finalAccount
        else current.add(0, finalAccount)
        persistStorageAccounts(current)

        val rootUri = finalAccount.rootUriString
        if (finalAccount.protocol != StorageProtocol.ALIST &&
            finalAccount.protocol != StorageProtocol.QUARK_TV &&
            finalAccount.protocol != StorageProtocol.CLOUD_189_TV
        ) {
            val creds = JSONObject()
                .put("user", finalAccount.username)
                .put("pass", finalAccount.password)
            webDavCredsPrefs.edit().putString(rootUri, creds.toString()).apply()
        }

        val source = SavedSource(
            uriString = rootUri,
            displayName = finalAccount.name,
            isSafTree = false,
            addedAt = finalAccount.addedAt,
            accountId = cleanId,
        )
        if (addToHome) {
            val savedSources = loadSavedSources().filterNot {
                it.accountId == cleanId || it.uriString == rootUri
            }.toMutableList()
            savedSources.add(0, source)
            persistSources(savedSources)
        }
        return source
    }

    fun deleteStorageAccount(accountId: String) {
        val target = getStorageAccount(accountId)
        val remaining = loadStorageAccounts().filterNot { it.id == accountId }
        persistStorageAccounts(remaining)
        AlistClient.clearToken(accountId)
        QuarkTvClient.clearToken(accountId)
        Cloud189TvClient.clearSession(accountId)

        val targetRoot = target?.rootUriString
        val sources = loadSavedSources().filterNot { src ->
            src.accountId == accountId ||
                (targetRoot != null && (src.uriString == targetRoot || src.uriString.startsWith("$targetRoot/"))) ||
                src.uriString.startsWith("alist://$accountId") ||
                src.uriString.startsWith("quark://$accountId") ||
                src.uriString.startsWith("cloud189://$accountId")
        }
        persistSources(sources)
        if (targetRoot != null) {
            webDavCredsPrefs.edit().remove(targetRoot).apply()
            lastDirErrors.remove(targetRoot)
        }
    }

    /**
     * 测试存储空间连通性：
     * - AUTO 模式先按路径智能尝试（含 /dav 优先 WebDAV，否则优先 Alist），失败自动切换另一种协议
     * - 返回 (实际识别协议, 根目录条目数)
     */
    suspend fun testStorageAccount(account: StorageAccount): Result<Pair<StorageProtocol, Int>> {
        if (account.protocol == StorageProtocol.CLOUD_189_TV) {
            return Cloud189TvClient.testConnection(account)
                .map { StorageProtocol.CLOUD_189_TV to it }
        }
        if (account.protocol == StorageProtocol.QUARK_TV) {
            return QuarkTvClient.testConnection(account)
                .map { StorageProtocol.QUARK_TV to it }
        }
        val clean = account.copy(
            serverUrl = WebDavClient.normalizeUrl(account.serverUrl),
            initialPath = account.normalizedInitialPath,
        )
        if (clean.serverUrl.isEmpty()) {
            return Result.failure(IllegalArgumentException("请输入服务地址（例如 http://192.168.1.10:5244/）"))
        }
        return when (clean.protocol) {
            StorageProtocol.CLOUD_189_TV -> {
                Cloud189TvClient.testConnection(account)
                    .map { StorageProtocol.CLOUD_189_TV to it }
            }
            StorageProtocol.QUARK_TV -> {
                QuarkTvClient.testConnection(account)
                    .map { StorageProtocol.QUARK_TV to it }
            }
            StorageProtocol.WEBDAV -> {
                val url = "${clean.serverUrl}${clean.initialPath}"
                WebDavClient.testConnection(url, clean.username, clean.password)
                    .map { StorageProtocol.WEBDAV to it }
            }
            StorageProtocol.ALIST -> {
                AlistClient.testConnection(clean)
                    .map { StorageProtocol.ALIST to it }
            }
            StorageProtocol.AUTO -> {
                val preferWebDav = clean.initialPath.equals("/dav", ignoreCase = true) ||
                    clean.initialPath.startsWith("/dav/", ignoreCase = true)
                val davUrl = "${clean.serverUrl}${clean.initialPath}"
                if (preferWebDav) {
                    val davRes = WebDavClient.testConnection(davUrl, clean.username, clean.password)
                    if (davRes.isSuccess) return Result.success(StorageProtocol.WEBDAV to davRes.getOrThrow())
                    val alistRes = AlistClient.testConnection(clean)
                    if (alistRes.isSuccess) return Result.success(StorageProtocol.ALIST to alistRes.getOrThrow())
                    Result.failure(davRes.exceptionOrNull() ?: IllegalStateException("连接失败"))
                } else {
                    val alistRes = AlistClient.testConnection(clean)
                    if (alistRes.isSuccess) return Result.success(StorageProtocol.ALIST to alistRes.getOrThrow())
                    val davRes = WebDavClient.testConnection(davUrl, clean.username, clean.password)
                    if (davRes.isSuccess) return Result.success(StorageProtocol.WEBDAV to davRes.getOrThrow())
                    Result.failure(davRes.exceptionOrNull() ?: alistRes.exceptionOrNull() ?: IllegalStateException("连接失败"))
                }
            }
        }
    }

    private fun migrateLegacyWebDavIfNeeded() {
        if (storageAccountsPrefs.getBoolean("legacy_migrated", false)) return
        val existingRaw = storageAccountsPrefs.getString("accounts_json", null)
        if (!existingRaw.isNullOrBlank()) {
            storageAccountsPrefs.edit().putBoolean("legacy_migrated", true).apply()
            return
        }
        val legacySources = loadSavedSources().filter {
            it.uriString.startsWith("http://", true) || it.uriString.startsWith("https://", true)
        }
        if (legacySources.isNotEmpty()) {
            val migrated = mutableListOf<StorageAccount>()
            val updatedSources = loadSavedSources().toMutableList()
            for (src in legacySources) {
                val id = UUID.randomUUID().toString()
                val credsRaw = webDavCredsPrefs.getString(src.uriString, null)
                val (user, pass) = if (!credsRaw.isNullOrBlank()) {
                    runCatching {
                        val obj = JSONObject(credsRaw)
                        obj.optString("user", "") to obj.optString("pass", "")
                    }.getOrDefault("" to "")
                } else "" to ""
                val schemeEnd = src.uriString.indexOf("://") + 3
                val pathIdx = src.uriString.indexOf('/', startIndex = schemeEnd)
                val server = if (pathIdx >= 0) src.uriString.substring(0, pathIdx) else src.uriString
                val initPath = if (pathIdx >= 0) src.uriString.substring(pathIdx) else ""
                migrated += StorageAccount(
                    id = id,
                    name = src.displayName,
                    serverUrl = server,
                    initialPath = initPath,
                    username = user,
                    password = pass,
                    protocol = StorageProtocol.WEBDAV,
                    addedAt = src.addedAt,
                )
                val idx = updatedSources.indexOfFirst { it.uriString == src.uriString }
                if (idx >= 0) updatedSources[idx] = updatedSources[idx].copy(accountId = id)
            }
            persistStorageAccounts(migrated)
            persistSources(updatedSources)
        }
        storageAccountsPrefs.edit().putBoolean("legacy_migrated", true).apply()
    }

    private fun persistStorageAccounts(list: List<StorageAccount>) {
        val arr = JSONArray()
        list.forEach { acc ->
            arr.put(
                JSONObject()
                    .put("id", acc.id)
                    .put("name", acc.name)
                    .put("serverUrl", acc.serverUrl)
                    .put("initialPath", acc.initialPath)
                    .put("username", acc.username)
                    .put("password", acc.password)
                    .put("protocol", acc.protocol.name)
                    .put("addedAt", acc.addedAt)
                    .put("deviceId", acc.deviceId)
                    .put("refreshToken", acc.refreshToken)
                    .put("queryToken", acc.queryToken)
                    .put("quarkLinkMethod", acc.quarkLinkMethod)
                    .put("cloud189SessionKey", acc.cloud189SessionKey)
                    .put("cloud189SessionSecret", acc.cloud189SessionSecret)
                    .put("cloud189FamilySessionKey", acc.cloud189FamilySessionKey)
                    .put("cloud189FamilySessionSecret", acc.cloud189FamilySessionSecret)
            )
        }
        storageAccountsPrefs.edit().putString("accounts_json", arr.toString()).apply()
    }

    fun addSafSource(uri: Uri, addToHome: Boolean = true): SavedSource {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val doc = DocumentFile.fromTreeUri(context, uri)
        val name = doc?.name?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
            ?: "本地视频"
        val added = SavedSource(uri.toString(), name, isSafTree = true)
        if (addToHome) {
            val current = loadSavedSources().filterNot { it.uriString == uri.toString() }.toMutableList()
            current.add(0, added)
            persistSources(current)
        }
        return added
    }

    fun addWebDavSource(config: WebDavConfig, addToHome: Boolean = true): SavedSource {
        val normalizedUrl = WebDavClient.normalizeUrl(config.url)
        val schemeEnd = normalizedUrl.indexOf("://") + 3
        val pathIdx = normalizedUrl.indexOf('/', startIndex = schemeEnd)
        val server = if (pathIdx >= 0) normalizedUrl.substring(0, pathIdx) else normalizedUrl
        val initPath = if (pathIdx >= 0) normalizedUrl.substring(pathIdx) else ""
        val display = config.displayName.trim().ifEmpty { WebDavClient.defaultDisplayName(normalizedUrl) }
        return saveStorageAccount(
            StorageAccount(
                id = UUID.randomUUID().toString(),
                name = display,
                serverUrl = server,
                initialPath = initPath,
                username = config.username.trim(),
                password = config.password,
                protocol = StorageProtocol.WEBDAV,
            ),
            addToHome = addToHome,
        )
    }

    /** 将已授权目录或 WebDAV/Alist 内的任意子文件夹固定到首页（纯遥控器操作） */
    fun addPinnedFolderSource(
        uriString: String,
        displayName: String,
        isSafTree: Boolean,
        accountId: String? = null,
    ): SavedSource {
        val cleanUri = if (uriString.startsWith("http://", true) || uriString.startsWith("https://", true)) {
            WebDavClient.normalizeUrl(uriString)
        } else {
            uriString
        }
        val resolvedAccountId = accountId
            ?: Cloud189TvClient.parseUri(cleanUri)?.first
            ?: QuarkTvClient.parseQuarkUri(cleanUri)?.first
            ?: AlistClient.parseAlistUri(cleanUri)?.first
        val current = loadSavedSources().filterNot { it.uriString == cleanUri }.toMutableList()
        val added = SavedSource(
            uriString = cleanUri,
            displayName = displayName,
            isSafTree = isSafTree,
            accountId = resolvedAccountId,
        )
        current.add(0, added)
        persistSources(current)
        return added
    }

    data class SubfolderPinResult(
        val addedCount: Int,
        val totalSubfolders: Int,
    )

    /**
     * 扫描指定目录的直接子文件夹并批量固定到首页（自然排序、自动去重、单次持久化）。
     * 返回实际新增的子文件夹数与发现的子文件夹总数。
     */
    suspend fun pinDirectSubfolders(
        parentUriString: String,
        isSafTree: Boolean,
        accountId: String? = null,
        maxCount: Int = 50,
    ): SubfolderPinResult = withContext(Dispatchers.IO) {
        val cleanParent = if (parentUriString.startsWith("http://", true) || parentUriString.startsWith("https://", true)) {
            WebDavClient.normalizeUrl(parentUriString)
        } else {
            parentUriString
        }
        val childDirs = runCatching { listDirectory(cleanParent, SortMode.NATURAL) }
            .getOrDefault(emptyList())
            .filter { it.isDirectory }
            .take(maxCount)
        if (childDirs.isEmpty()) return@withContext SubfolderPinResult(addedCount = 0, totalSubfolders = 0)

        val current = loadSavedSources().toMutableList()
        val existingUris = current.mapTo(mutableSetOf()) { it.uriString }
        val resolvedAccountId = accountId
            ?: current.firstOrNull { it.uriString == cleanParent }?.accountId
            ?: Cloud189TvClient.parseUri(cleanParent)?.first
            ?: QuarkTvClient.parseQuarkUri(cleanParent)?.first
            ?: AlistClient.parseAlistUri(cleanParent)?.first

        val toAdd = mutableListOf<SavedSource>()
        for (dir in childDirs) {
            val cleanUri = if (dir.uriString.startsWith("http://", true) || dir.uriString.startsWith("https://", true)) {
                WebDavClient.normalizeUrl(dir.uriString)
            } else {
                dir.uriString
            }
            if (!existingUris.add(cleanUri)) continue
            val childAccountId = resolvedAccountId
                ?: Cloud189TvClient.parseUri(cleanUri)?.first
                ?: QuarkTvClient.parseQuarkUri(cleanUri)?.first
                ?: AlistClient.parseAlistUri(cleanUri)?.first
            toAdd += SavedSource(
                uriString = cleanUri,
                displayName = dir.name,
                isSafTree = isSafTree,
                accountId = childAccountId,
            )
        }
        if (toAdd.isEmpty()) {
            return@withContext SubfolderPinResult(addedCount = 0, totalSubfolders = childDirs.size)
        }

        val parentIdx = current.indexOfFirst { it.uriString == cleanParent }
        if (parentIdx >= 0) {
            current.addAll(parentIdx + 1, toAdd)
        } else {
            current.addAll(0, toAdd)
        }
        persistSources(current)
        SubfolderPinResult(addedCount = toAdd.size, totalSubfolders = childDirs.size)
    }

    fun authHeaderForUrl(url: String): String? {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
        val target = WebDavClient.normalizeUrl(url)
        // 优先匹配新版 StorageAccount
        val matchedAccount = loadStorageAccounts()
            .filter {
                it.protocol != StorageProtocol.ALIST &&
                    it.protocol != StorageProtocol.QUARK_TV &&
                    it.protocol != StorageProtocol.CLOUD_189_TV
            }
            .mapNotNull { acc ->
                val root = acc.rootUriString
                if (target == root || target.startsWith("$root/") || target == acc.normalizedServerUrl) {
                    acc to root.length
                } else {
                    null
                }
            }
            .maxByOrNull { it.second }
            ?.first
        if (matchedAccount != null) {
            return WebDavClient.buildBasicAuthHeader(matchedAccount.username, matchedAccount.password)
        }
        // 回退旧版 SharedPreferences 凭据
        var bestKey: String? = null
        for (key in webDavCredsPrefs.all.keys) {
            if (target == key || target.startsWith("$key/")) {
                if (bestKey == null || key.length > bestKey.length) {
                    bestKey = key
                }
            }
        }
        val raw = bestKey?.let { webDavCredsPrefs.getString(it, null) } ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            WebDavClient.buildBasicAuthHeader(
                obj.optString("user", ""),
                obj.optString("pass", ""),
            )
        }.getOrNull()
    }

    fun alistServerUrlForUri(uriString: String): String? {
        val (accountId, _) = AlistClient.parseAlistUri(uriString) ?: return null
        return getStorageAccount(accountId)?.normalizedServerUrl?.takeIf { it.isNotBlank() }
    }

    /** 同步解析可播放直链（供 ThumbnailEngine 后台线程调用，自动处理 Alist raw_url 与 302 跨域鉴权剥离） */
    fun resolvePlayableStreamBlocking(
        uriString: String,
        quarkMethodOverride: String? = null,
    ): ResolvedStream {
        return when {
            uriString.startsWith("cloud189://", ignoreCase = true) -> {
                val (accountId, nodeId) = Cloud189TvClient.parseUri(uriString)
                    ?: return ResolvedStream(uriString)
                val account = getStorageAccount(accountId) ?: return ResolvedStream(uriString)
                Cloud189TvClient.resolveStreamBlocking(account, nodeId)
                    ?: ResolvedStream(uriString)
            }
            uriString.startsWith("quark://", ignoreCase = true) -> {
                val (accountId, fid) = QuarkTvClient.parseQuarkUri(uriString)
                    ?: return ResolvedStream(uriString)
                val account = getStorageAccount(accountId) ?: return ResolvedStream(uriString)
                QuarkTvClient.resolveStreamBlocking(account, fid, methodOverride = quarkMethodOverride)
                    ?: ResolvedStream(uriString)
            }
            uriString.startsWith("alist://", ignoreCase = true) -> {
                val (accountId, filePath) = AlistClient.parseAlistUri(uriString)
                    ?: return ResolvedStream(uriString)
                val account = getStorageAccount(accountId) ?: return ResolvedStream(uriString)
                AlistClient.resolveRawUrlBlocking(account, filePath) ?: ResolvedStream(uriString)
            }
            uriString.startsWith("http://", ignoreCase = true) ||
                uriString.startsWith("https://", ignoreCase = true) -> {
                WebDavClient.resolvePlaybackStreamBlocking(uriString, authHeaderForUrl(uriString))
            }
            else -> ResolvedStream(uriString)
        }
    }

    suspend fun resolvePlayableStream(
        uriString: String,
        quarkMethodOverride: String? = null,
    ): ResolvedStream = withContext(Dispatchers.IO) {
        resolvePlayableStreamBlocking(uriString, quarkMethodOverride)
    }

    suspend fun prefetchCloud189Stream(uriString: String) = withContext(Dispatchers.IO) {
        if (!uriString.startsWith("cloud189://", ignoreCase = true)) return@withContext
        val (accountId, nodeId) = Cloud189TvClient.parseUri(uriString) ?: return@withContext
        val account = getStorageAccount(accountId) ?: return@withContext
        Cloud189TvClient.resolveStreamBlocking(account, nodeId)
    }

    fun invalidateCloud189StreamCache(uriString: String) {
        val (accountId, nodeId) = Cloud189TvClient.parseUri(uriString) ?: return
        Cloud189TvClient.invalidateStreamCache(accountId, nodeId)
    }

    fun removeSafSource(uriString: String) {
        val removed = loadSavedSources().firstOrNull { it.uriString == uriString }
        // 若是远程存储账号的根卡片，则联动清理存储空间账号
        if (removed?.accountId != null) {
            val acc = getStorageAccount(removed.accountId)
            if (acc != null && acc.rootUriString == uriString) {
                deleteStorageAccount(acc.id)
                return
            }
        }
        val current = loadSavedSources().filterNot { it.uriString == uriString }
        persistSources(current)
        if (removed?.isWebDav == true) {
            webDavCredsPrefs.edit().remove(uriString).apply()
            lastDirErrors.remove(uriString)
        } else if (removed?.isSafTree == true) {
            // 仅当没有其他已固定子目录共享同一 SAF tree 授权时才释放 persistable permission
            val otherSharesTree = current.any {
                it.isSafTree && extractUriPath(it.uriString)?.substringBefore('/') ==
                    extractUriPath(uriString)?.substringBefore('/')
            }
            if (!otherSharesTree) {
                runCatching {
                    context.contentResolver.releasePersistableUriPermission(
                        Uri.parse(uriString),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
        }
    }

    private fun persistSources(list: List<SavedSource>) {
        val arr = JSONArray()
        list.forEach { src ->
            arr.put(
                JSONObject()
                    .put("uri", src.uriString)
                    .put("name", src.displayName)
                    .put("isSafTree", src.isSafTree)
                    .put("addedAt", src.addedAt)
                    .put("accountId", src.accountId ?: "")
            )
        }
        sourcesPrefs.edit().putString("sources_json", arr.toString()).apply()
    }

    /** 应用专属视频目录（内置 + 外接 U 盘 / SD 卡），零权限即可读取 */
    fun appVideoDirectories(): List<SavedSource> {
        val dirs = context.getExternalFilesDirs(null).filterNotNull()
        return dirs.mapIndexed { index, dir ->
            val moviesDir = File(dir, "Videos").apply { if (!exists()) mkdirs() }
            SavedSource(
                uriString = Uri.fromFile(moviesDir).toString(),
                displayName = if (index == 0) "应用内置视频" else "外接存储 ${index + 1}",
                isSafTree = false,
                addedAt = 0L,
            )
        }
    }

    fun hasVideosInAppStorage(): Boolean {
        return appVideoDirectories().any { src ->
            val dir = src.uri.path?.let(::File) ?: return@any false
            dir.listFiles()?.any { !it.name.startsWith(".") && (it.isDirectory || isVideoName(it.name)) } == true
        }
    }

    // ---------------- 目录扫描 ----------------

    suspend fun listDirectory(uriString: String, sortMode: SortMode): List<MediaEntry> = withContext(Dispatchers.IO) {
        lastDirErrors.remove(uriString)
        val rawEntries = when {
            uriString.startsWith("cloud189://", true) -> {
                listCloud189Directory(uriString)
            }
            uriString.startsWith("quark://", true) -> {
                listQuarkDirectory(uriString)
            }
            uriString.startsWith("alist://", true) -> {
                listAlistDirectory(uriString)
            }
            uriString.startsWith("http://", true) || uriString.startsWith("https://", true) -> {
                listWebDavDirectory(uriString)
            }
            else -> {
                val uri = Uri.parse(uriString)
                when (uri.scheme) {
                    "content" -> listSafDirectory(uri)
                    "file" -> listFileDirectory(File(uri.path ?: return@withContext emptyList()))
                    else -> emptyList()
                }
            }
        }
        sortEntries(rawEntries, sortMode)
    }

    private suspend fun listQuarkDirectory(uriString: String): List<MediaEntry> {
        val (accountId, fid) = QuarkTvClient.parseQuarkUri(uriString) ?: run {
            lastDirErrors[uriString] = "无效的夸克TV 地址"
            return emptyList()
        }
        val account = getStorageAccount(accountId) ?: run {
            lastDirErrors[uriString] = "夸克TV 账号已删除，请在「存储空间」中重新扫码"
            return emptyList()
        }
        val res = QuarkTvClient.listDirectory(account, fid)
        val items = res.getOrElse { err ->
            lastDirErrors[uriString] = err.message ?: "夸克TV 目录读取失败"
            return emptyList()
        }
        val subs = items
            .filter { !it.isDirectory && isSubtitleName(it.name) }
            .map { child ->
                SubtitleEntry(
                    key = child.uriString,
                    name = child.name,
                    uriString = child.uriString,
                    extension = extensionOf(child.name),
                )
            }
        return items.mapNotNull { child ->
            when {
                child.isDirectory -> MediaEntry(
                    key = child.uriString,
                    name = child.name,
                    uriString = child.uriString,
                    isDirectory = true,
                    lastModified = child.lastModified,
                )
                isVideoName(child.name) -> {
                    val (matchedList, hasMatch) = matchSubtitles(child.name, subs) { it.name }
                    MediaEntry(
                        key = child.uriString,
                        name = child.name,
                        uriString = child.uriString,
                        isDirectory = false,
                        sizeBytes = child.sizeBytes,
                        lastModified = child.lastModified,
                        extension = extensionOf(child.name).uppercase(),
                        subtitleUris = matchedList,
                        matchedSubtitleKey = if (hasMatch) matchedList.firstOrNull()?.key else null,
                        remoteThumbUrl = child.thumbnailUrl,
                    )
                }
                else -> null
            }
        }
    }

    private suspend fun listCloud189Directory(uriString: String): List<MediaEntry> {
        val (accountId, nodeId) = Cloud189TvClient.parseUri(uriString) ?: run {
            lastDirErrors[uriString] = "无效的天翼云盘地址"
            return emptyList()
        }
        val account = getStorageAccount(accountId) ?: run {
            lastDirErrors[uriString] = "天翼云盘账号已删除，请在「存储空间」中重新扫码"
            return emptyList()
        }
        val res = Cloud189TvClient.listDirectory(account, nodeId)
        val items = res.getOrElse { err ->
            lastDirErrors[uriString] = err.message ?: "天翼云盘目录读取失败"
            return emptyList()
        }
        val subs = items
            .filter { !it.isDirectory && isSubtitleName(it.name) }
            .map { child ->
                SubtitleEntry(
                    key = child.uriString,
                    name = child.name,
                    uriString = child.uriString,
                    extension = extensionOf(child.name),
                )
            }
        return items.mapNotNull { child ->
            when {
                child.isDirectory -> MediaEntry(
                    key = child.uriString,
                    name = child.name,
                    uriString = child.uriString,
                    isDirectory = true,
                    lastModified = child.lastModified,
                )
                isVideoName(child.name) -> {
                    val (matchedList, hasMatch) = matchSubtitles(child.name, subs) { it.name }
                    MediaEntry(
                        key = child.uriString,
                        name = child.name,
                        uriString = child.uriString,
                        isDirectory = false,
                        sizeBytes = child.sizeBytes,
                        lastModified = child.lastModified,
                        extension = extensionOf(child.name).uppercase(),
                        subtitleUris = matchedList,
                        matchedSubtitleKey = if (hasMatch) matchedList.firstOrNull()?.key else null,
                        remoteThumbUrl = child.thumbnailUrl,
                    )
                }
                else -> null
            }
        }
    }

    private suspend fun listAlistDirectory(uriString: String): List<MediaEntry> {
        val (accountId, dirPath) = AlistClient.parseAlistUri(uriString) ?: run {
            lastDirErrors[uriString] = "无效的 Alist 地址"
            return emptyList()
        }
        val account = getStorageAccount(accountId) ?: run {
            lastDirErrors[uriString] = "存储空间账号已删除，请在「存储空间」中重新添加"
            return emptyList()
        }
        val res = AlistClient.listDirectory(account, dirPath)
        val items = res.getOrElse { err ->
            lastDirErrors[uriString] = err.message ?: "Alist 目录读取失败"
            return emptyList()
        }
        val subs = items
            .filter { !it.isDirectory && isSubtitleName(it.name) }
            .map { child ->
                SubtitleEntry(
                    key = child.uriString,
                    name = child.name,
                    uriString = child.uriString,
                    extension = extensionOf(child.name),
                )
            }

        return items.mapNotNull { child ->
            when {
                child.isDirectory -> MediaEntry(
                    key = child.uriString,
                    name = child.name,
                    uriString = child.uriString,
                    isDirectory = true,
                    lastModified = child.lastModified,
                )
                isVideoName(child.name) -> {
                    val (matchedList, hasMatch) = matchSubtitles(child.name, subs) { it.name }
                    MediaEntry(
                        key = child.uriString,
                        name = child.name,
                        uriString = child.uriString,
                        isDirectory = false,
                        sizeBytes = child.sizeBytes,
                        lastModified = child.lastModified,
                        extension = extensionOf(child.name).uppercase(),
                        subtitleUris = matchedList,
                        matchedSubtitleKey = if (hasMatch) matchedList.firstOrNull()?.key else null,
                        remoteThumbUrl = child.thumbUrl,
                    )
                }
                else -> null
            }
        }
    }

    private suspend fun listWebDavDirectory(dirUrl: String): List<MediaEntry> {
        val auth = authHeaderForUrl(dirUrl)
        val res = WebDavClient.listDirectory(dirUrl, auth)
        val items = res.getOrElse { err ->
            lastDirErrors[dirUrl] = err.message ?: "WebDAV 目录读取失败"
            return emptyList()
        }
        val subs = items
            .filter { !it.isDirectory && isSubtitleName(it.name) }
            .map { child ->
                SubtitleEntry(
                    key = child.url,
                    name = child.name,
                    uriString = child.url,
                    extension = extensionOf(child.name),
                )
            }

        return items.mapNotNull { child ->
            when {
                child.isDirectory -> MediaEntry(
                    key = child.url,
                    name = child.name,
                    uriString = child.url,
                    isDirectory = true,
                    lastModified = child.lastModified,
                )
                isVideoName(child.name) -> {
                    val (matchedList, hasMatch) = matchSubtitles(child.name, subs) { it.name }
                    MediaEntry(
                        key = child.url,
                        name = child.name,
                        uriString = child.url,
                        isDirectory = false,
                        sizeBytes = child.sizeBytes,
                        lastModified = child.lastModified,
                        extension = extensionOf(child.name).uppercase(),
                        subtitleUris = matchedList,
                        matchedSubtitleKey = if (hasMatch) matchedList.firstOrNull()?.key else null,
                    )
                }
                else -> null
            }
        }
    }

    data class FolderPreview(
        val coverVideo: MediaEntry? = null,
        val summary: String,
        val dirCount: Int = 0,
        val videoCount: Int = 0,
    )

    /** 轻量扫描来源目录首层统计，并在首层无视频时最多向下探测 2 层获取一张默认封面视频（不随最后观看自动变化） */
    suspend fun scanFolderPreview(
        source: SavedSource,
    ): FolderPreview = withContext(Dispatchers.IO) {
        val topEntries = runCatching { listDirectory(source.uriString, SortMode.NATURAL) }
            .getOrDefault(emptyList())
        val dirs = topEntries.filter { it.isDirectory }
        val videos = topEntries.filter { !it.isDirectory }

        val summary = when {
            dirs.isEmpty() && videos.isEmpty() -> when {
                source.isCloud189 -> "天翼TV"
                source.isQuark -> "夸克TV"
                source.isAlist -> "Alist"
                source.isWebDav -> "WebDAV"
                source.isSafTree -> "空目录"
                else -> "暂无视频"
            }
            dirs.isNotEmpty() && videos.isNotEmpty() -> "${dirs.size} 目录 · ${videos.size} 视频"
            dirs.isNotEmpty() -> "${dirs.size} 个子目录"
            else -> "${videos.size} 个视频"
        }

        // WebDAV 不做递归深扫，避免启动首页时向远端服务器发出大量 PROPFIND 请求
        val cover = videos.firstOrNull()
            ?: if (source.isWebDav) null else findFirstVideoNested(dirs, maxDepth = 2)

        FolderPreview(
            coverVideo = cover,
            summary = summary,
            dirCount = dirs.size,
            videoCount = videos.size,
        )
    }

    private suspend fun findFirstVideoNested(dirs: List<MediaEntry>, maxDepth: Int): MediaEntry? {
        if (maxDepth <= 0 || dirs.isEmpty()) return null
        val queue = ArrayDeque<Pair<String, Int>>()
        dirs.take(6).forEach { queue.addLast(it.uriString to 1) }
        var visited = 0
        while (queue.isNotEmpty() && visited < 12) {
            val (dirUri, depth) = queue.removeFirst()
            visited++
            val entries = runCatching { listDirectory(dirUri, SortMode.NATURAL) }
                .getOrDefault(emptyList())
            entries.firstOrNull { !it.isDirectory }?.let { return it }
            if (depth < maxDepth) {
                entries.filter { it.isDirectory }.take(4).forEach { sub ->
                    queue.addLast(sub.uriString to (depth + 1))
                }
            }
        }
        return null
    }

    private fun listFileDirectory(dir: File): List<MediaEntry> {
        val children = dir.listFiles()?.filter { !it.name.startsWith(".") } ?: return emptyList()
        val subtitleFiles = children.filter { it.isFile && isSubtitleName(it.name) }
            .map { sub ->
                val uriStr = Uri.fromFile(sub).toString()
                SubtitleEntry(
                    key = uriStr,
                    name = sub.name,
                    uriString = uriStr,
                    extension = extensionOf(sub.name),
                )
            }

        return children.mapNotNull { f ->
            when {
                f.isDirectory -> {
                    val uriStr = Uri.fromFile(f).toString()
                    MediaEntry(
                        key = uriStr,
                        name = f.name,
                        uriString = uriStr,
                        isDirectory = true,
                        lastModified = f.lastModified(),
                    )
                }
                f.isFile && isVideoName(f.name) -> {
                    val uriStr = Uri.fromFile(f).toString()
                    val (matchedList, hasMatch) = matchSubtitles(f.name, subtitleFiles) { it.name }
                    MediaEntry(
                        key = uriStr,
                        name = f.name,
                        uriString = uriStr,
                        isDirectory = false,
                        sizeBytes = f.length(),
                        lastModified = f.lastModified(),
                        extension = extensionOf(f.name).uppercase(),
                        subtitleUris = matchedList,
                        matchedSubtitleKey = if (hasMatch) matchedList.firstOrNull()?.key else null,
                    )
                }
                else -> null
            }
        }
    }

    private fun listSafDirectory(treeOrDirUri: Uri): List<MediaEntry> {
        val children = querySafChildren(treeOrDirUri)
        val subs = children
            .filter { !it.isDirectory && isSubtitleName(it.name) }
            .map { child ->
                SubtitleEntry(
                    key = child.uriString,
                    name = child.name,
                    uriString = child.uriString,
                    extension = extensionOf(child.name),
                )
            }

        return children.mapNotNull { child ->
            if (child.name.startsWith(".")) return@mapNotNull null
            when {
                child.isDirectory -> MediaEntry(
                    key = child.uriString,
                    name = child.name,
                    uriString = child.uriString,
                    isDirectory = true,
                    lastModified = child.lastModified,
                )
                isVideoName(child.name) -> {
                    val (matchedList, hasMatch) = matchSubtitles(child.name, subs) { it.name }
                    MediaEntry(
                        key = child.uriString,
                        name = child.name,
                        uriString = child.uriString,
                        isDirectory = false,
                        sizeBytes = child.sizeBytes,
                        lastModified = child.lastModified,
                        extension = extensionOf(child.name).uppercase(),
                        subtitleUris = matchedList,
                        matchedSubtitleKey = if (hasMatch) matchedList.firstOrNull()?.key else null,
                    )
                }
                else -> null
            }
        }
    }

    private data class SafChild(
        val uriString: String,
        val name: String,
        val isDirectory: Boolean,
        val sizeBytes: Long,
        val lastModified: Long,
    )

    /**
     * 使用 DocumentsContract.buildChildDocumentsUriUsingTree 批量查询，
     * 速度比 DocumentFile.listFiles() 快 5~10 倍（避免逐文件 IPC）。
     */
    private fun querySafChildren(dirUri: Uri): List<SafChild> {
        val results = mutableListOf<SafChild>()
        val parentDocId = runCatching {
            if (DocumentsContract.isDocumentUri(context, dirUri)) {
                DocumentsContract.getDocumentId(dirUri)
            } else {
                DocumentsContract.getTreeDocumentId(dirUri)
            }
        }.getOrNull() ?: return fallbackDocumentFileList(dirUri)

        val childrenUri = runCatching {
            DocumentsContract.buildChildDocumentsUriUsingTree(dirUri, parentDocId)
        }.getOrNull() ?: return fallbackDocumentFileList(dirUri)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )

        val queried = runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                while (cursor.moveToNext()) {
                    val docId = if (idCol >= 0) cursor.getString(idCol) else continue
                    val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                    if (name.isEmpty()) continue
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                    val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                    val mod = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) else 0L
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(dirUri, docId)
                    results += SafChild(
                        uriString = childUri.toString(),
                        name = name,
                        isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                        sizeBytes = size,
                        lastModified = mod,
                    )
                }
            }
            true
        }.getOrDefault(false)

        return if (queried) results else fallbackDocumentFileList(dirUri)
    }

    private fun fallbackDocumentFileList(uri: Uri): List<SafChild> {
        val doc = DocumentFile.fromTreeUri(context, uri)
            ?: DocumentFile.fromSingleUri(context, uri)
            ?: return emptyList()
        return doc.listFiles().mapNotNull { f ->
            val name = f.name ?: return@mapNotNull null
            SafChild(
                uriString = f.uri.toString(),
                name = name,
                isDirectory = f.isDirectory,
                sizeBytes = f.length(),
                lastModified = f.lastModified(),
            )
        }
    }

    fun sortEntries(entries: List<MediaEntry>, sortMode: SortMode): List<MediaEntry> {
        val progressMap = if (sortMode == SortMode.PROGRESS) loadAllProgressMap() else emptyMap()
        return entries.sortedWith { a, b ->
            if (a.isDirectory != b.isDirectory) {
                if (a.isDirectory) -1 else 1
            } else {
                when (sortMode) {
                    SortMode.NATURAL -> naturalOrder.compare(a.name, b.name)
                    SortMode.NAME -> a.name.lowercase().compareTo(b.name.lowercase())
                    SortMode.RECENT -> b.lastModified.compareTo(a.lastModified)
                    SortMode.PROGRESS -> {
                        val pa = progressMap[a.key]?.lastPlayedAt ?: 0L
                        val pb = progressMap[b.key]?.lastPlayedAt ?: 0L
                        if (pa != pb) pb.compareTo(pa) else naturalOrder.compare(a.name, b.name)
                    }
                }
            }
        }
    }

    suspend fun readSubtitleBytes(sub: SubtitleEntry): ByteArray? = withContext(Dispatchers.IO) {
        if (sub.uriString.startsWith("cloud189://", true) ||
            sub.uriString.startsWith("quark://", true) ||
            sub.uriString.startsWith("alist://", true)
        ) {
            val stream = resolvePlayableStreamBlocking(sub.uriString)
            if (!stream.url.startsWith("http://", true) && !stream.url.startsWith("https://", true)) {
                return@withContext null
            }
            return@withContext WebDavClient.readBytes(
                url = stream.url,
                authHeader = stream.headers["Authorization"],
            )
        }
        if (sub.uriString.startsWith("http://", true) || sub.uriString.startsWith("https://", true)) {
            return@withContext WebDavClient.readBytes(
                url = sub.uriString,
                authHeader = authHeaderForUrl(sub.uriString),
            )
        }
        runCatching {
            val uri = sub.uri
            if (uri.scheme == "file") {
                val f = File(uri.path ?: return@runCatching null)
                if (f.length() > 10_000_000L) return@runCatching null
                f.readBytes()
            } else {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val data = input.readBytes()
                    if (data.size > 10_000_000) null else data
                }
            }
        }.getOrNull()
    }

    /** 解析单个外部/PhotoPicker视频 URI 的展示名与大小 */
    fun resolveSingleVideo(uri: Uri): MediaEntry {
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "本地视频"
        var sizeBytes = 0L
        var lastModified = 0L
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(
                        android.provider.OpenableColumns.DISPLAY_NAME,
                        android.provider.OpenableColumns.SIZE,
                    ),
                    null, null, null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (nameIdx >= 0) cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }
        } else if (uri.scheme == "file") {
            val f = uri.path?.let(::File)
            if (f != null && f.exists()) {
                displayName = f.name
                sizeBytes = f.length()
                lastModified = f.lastModified()
            }
        }
        return MediaEntry(
            key = uri.toString(),
            name = displayName,
            uriString = uri.toString(),
            isDirectory = false,
            sizeBytes = sizeBytes,
            lastModified = lastModified,
            extension = extensionOf(displayName).uppercase().ifEmpty { "VIDEO" },
        )
    }

    // ---------------- 播放进度 ----------------

    fun saveProgress(item: PlaybackProgress) {
        val obj = JSONObject()
            .put("key", item.key)
            .put("uri", item.uriString)
            .put("title", item.title)
            .put("pos", item.positionMs)
            .put("dur", item.durationMs)
            .put("pct", item.percent)
            .put("at", item.lastPlayedAt)
            .put("parent", item.parentUriString ?: "")
            .put("size", item.sizeBytes)
            .put("mod", item.lastModified)
            .put("thumbUrl", item.remoteThumbUrl ?: "")
        progressPrefs.edit().putString("p:${item.key}", obj.toString()).apply()
    }

    fun getProgress(key: String): PlaybackProgress? {
        val raw = progressPrefs.getString("p:$key", null) ?: return null
        return parseProgressJson(raw)
    }

    fun getSubtitleOffset(key: String): Long =
        progressPrefs.getLong("offset:$key", 0L)

    fun saveSubtitleOffset(key: String, offsetMs: Long) {
        progressPrefs.edit().putLong("offset:$key", offsetMs).apply()
    }

    fun loadAllProgressMap(): Map<String, PlaybackProgress> {
        val result = mutableMapOf<String, PlaybackProgress>()
        for ((k, v) in progressPrefs.all) {
            if (!k.startsWith("p:") || v !is String) continue
            parseProgressJson(v)?.let { result[it.key] = it }
        }
        return result
    }

    fun loadContinueWatching(
        perFolderOnly: Boolean = loadSettings().continueWatchingPerFolderOnly,
        limit: Int = Int.MAX_VALUE,
    ): List<PlaybackProgress> = filterContinueWatching(
        items = loadAllProgressMap().values,
        perFolderOnly = perFolderOnly,
        limit = limit,
    )

    fun removeProgress(key: String) {
        progressPrefs.edit().remove("p:$key").apply()
    }

    private fun parseProgressJson(raw: String): PlaybackProgress? = runCatching {
        val obj = JSONObject(raw)
        PlaybackProgress(
            key = obj.getString("key"),
            uriString = obj.getString("uri"),
            title = obj.getString("title"),
            positionMs = obj.optLong("pos", 0L),
            durationMs = obj.optLong("dur", 0L),
            percent = obj.optInt("pct", 0),
            lastPlayedAt = obj.optLong("at", 0L),
            parentUriString = obj.optString("parent").takeIf { it.isNotBlank() },
            sizeBytes = obj.optLong("size", 0L),
            lastModified = obj.optLong("mod", 0L),
            remoteThumbUrl = obj.optString("thumbUrl").takeIf { it.isNotBlank() },
        )
    }.getOrNull()

    // ---------------- 设置 ----------------

    fun loadSettings(): PlayerSettings = PlayerSettings(
        speed = settingsPrefs.getFloat("speed", 1f).coerceIn(0.5f, 3f),
        aspectMode = AspectMode.entries.getOrElse(settingsPrefs.getInt("aspect", 0)) { AspectMode.FIT },
        autoPlayNext = settingsPrefs.getBoolean("auto_next", true),
        subSizeSp = settingsPrefs.getInt("sub_size", 22).coerceIn(14, 48),
        subBottomPercent = settingsPrefs.getInt("sub_bottom", 8).coerceIn(2, 50),
        subBackdrop = settingsPrefs.getBoolean("sub_backdrop", true),
        thumbMode = ThumbMode.entries.getOrElse(settingsPrefs.getInt("thumb_mode", 0)) { ThumbMode.SMART },
        remoteThumbPolicy = RemoteThumbPolicy.entries.getOrElse(
            settingsPrefs.getInt("remote_thumb_policy", RemoteThumbPolicy.OFF.ordinal)
        ) { RemoteThumbPolicy.OFF },
        viewMode = ViewMode.entries.getOrElse(settingsPrefs.getInt("view_mode", 0)) { ViewMode.GRID },
        sortMode = SortMode.entries.getOrElse(settingsPrefs.getInt("sort_mode", 0)) { SortMode.NATURAL },
        continueWatchingPerFolderOnly = settingsPrefs.getBoolean("cw_per_folder", true),
    )

    fun saveSettings(s: PlayerSettings) {
        settingsPrefs.edit()
            .putFloat("speed", s.speed)
            .putInt("aspect", s.aspectMode.ordinal)
            .putBoolean("auto_next", s.autoPlayNext)
            .putInt("sub_size", s.subSizeSp)
            .putInt("sub_bottom", s.subBottomPercent)
            .putBoolean("sub_backdrop", s.subBackdrop)
            .putInt("thumb_mode", s.thumbMode.ordinal)
            .putInt("remote_thumb_policy", s.remoteThumbPolicy.ordinal)
            .putInt("view_mode", s.viewMode.ordinal)
            .putInt("sort_mode", s.sortMode.ordinal)
            .putBoolean("cw_per_folder", s.continueWatchingPerFolderOnly)
            .apply()
    }

    // ---------------- 设置备份导出 / 导入 ----------------

    data class BackupImportResult(
        val accountsImported: Int,
        val sourcesImported: Int,
        val progressImported: Int,
        val includesCredentials: Boolean,
    )

    data class CloudLoginsImportResult(
        val accountsAdded: Int,
        val accountsOverwritten: Int,
        val accountsSkipped: Int,
        val sourcesAdded: Int,
    )

    data class CloudLoginConflict(
        val existing: StorageAccount,
        val incoming: StorageAccount,
    )

    data class CloudLoginsPreview(
        val rawJson: String,
        val newAccounts: List<StorageAccount>,
        val conflicts: List<CloudLoginConflict>,
    )

    private fun serializeCloudAccount(acc: StorageAccount, includeCredentials: Boolean): JSONObject {
        val isQuark = acc.protocol == StorageProtocol.QUARK_TV
        val isCloud189 = acc.protocol == StorageProtocol.CLOUD_189_TV
        val exportAccountCreds = includeCredentials || isQuark || isCloud189
        val obj = JSONObject()
            .put("id", acc.id)
            .put("name", acc.name)
            .put("serverUrl", acc.serverUrl)
            .put("initialPath", acc.initialPath)
            .put("username", if (exportAccountCreds) acc.username else "")
            .put("protocol", acc.protocol.name)
            .put("addedAt", acc.addedAt)
            .put("deviceId", if (exportAccountCreds) acc.deviceId else "")
            .put("quarkLinkMethod", acc.quarkLinkMethod)
        if (isCloud189) {
            obj.put("refreshToken", acc.refreshToken)
            obj.put("queryToken", acc.queryToken)
            obj.put("cloud189SessionKey", acc.cloud189SessionKey)
            obj.put("cloud189SessionSecret", acc.cloud189SessionSecret)
            obj.put("cloud189FamilySessionKey", acc.cloud189FamilySessionKey)
            obj.put("cloud189FamilySessionSecret", acc.cloud189FamilySessionSecret)
        } else if (isQuark) {
            obj.put("refreshToken", acc.refreshToken)
            obj.put("queryToken", acc.queryToken)
        } else if (includeCredentials) {
            obj.put("password", acc.password)
            obj.put("refreshToken", acc.refreshToken)
            obj.put("queryToken", acc.queryToken)
        }
        return obj
    }

    fun countQrLoggedInCloudAccounts(): Int =
        loadStorageAccounts().count(::isQrLoggedInCloudAccount)

    fun exportCloudLoginsJson(): String {
        val cloudAccounts = loadStorageAccounts().filter(::isQrLoggedInCloudAccount)
        if (cloudAccounts.isEmpty()) {
            error("暂无可导出的已扫码登录网盘账号")
        }
        val exportedIds = cloudAccounts.mapTo(mutableSetOf()) { it.id }
        val accountsArr = JSONArray()
        cloudAccounts.forEach { acc ->
            accountsArr.put(serializeCloudAccount(acc, includeCredentials = true))
        }
        val sourcesArr = JSONArray()
        loadSavedSources().forEach { src ->
            if (src.accountId in exportedIds) {
                sourcesArr.put(
                    JSONObject()
                        .put("uri", src.uriString)
                        .put("name", src.displayName)
                        .put("isSafTree", src.isSafTree)
                        .put("addedAt", src.addedAt)
                        .put("accountId", src.accountId ?: "")
                )
            }
        }
        return JSONObject()
            .put("app", "localtv")
            .put("type", "cloud_logins")
            .put("schemaVersion", 1)
            .put("exportedAt", System.currentTimeMillis())
            .put("includeCredentials", true)
            .put("storageAccounts", accountsArr)
            .put("savedSources", sourcesArr)
            .toString(2)
    }

    private fun parseIncomingCloudAccounts(root: JSONObject): List<StorageAccount> {
        val appTag = root.optString("app")
        if (appTag.isNotEmpty() && appTag != "localtv") {
            error("文件不是本地影院导出的网盘登录备份")
        }
        val accountsArr = root.optJSONArray("storageAccounts")
            ?: error("文件中不包含网盘账号信息")

        return buildList {
            for (i in 0 until accountsArr.length()) {
                val obj = accountsArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                val serverUrl = obj.optString("serverUrl").takeIf { it.isNotBlank() } ?: continue
                val proto = StorageProtocol.entries.firstOrNull { it.name == obj.optString("protocol") }
                    ?: continue
                if (proto != StorageProtocol.QUARK_TV && proto != StorageProtocol.CLOUD_189_TV) continue

                val candidate = StorageAccount(
                    id = id,
                    name = obj.optString("name").ifBlank {
                        if (proto == StorageProtocol.CLOUD_189_TV) "天翼云盘" else "夸克网盘"
                    },
                    serverUrl = serverUrl,
                    initialPath = obj.optString("initialPath", ""),
                    username = obj.optString("username", ""),
                    password = "",
                    protocol = proto,
                    addedAt = obj.optLong("addedAt", System.currentTimeMillis()),
                    deviceId = obj.optString("deviceId", ""),
                    refreshToken = obj.optString("refreshToken", ""),
                    queryToken = obj.optString("queryToken", ""),
                    quarkLinkMethod = obj.optString("quarkLinkMethod", "download").ifBlank { "download" },
                    cloud189SessionKey = obj.optString("cloud189SessionKey", ""),
                    cloud189SessionSecret = obj.optString("cloud189SessionSecret", ""),
                    cloud189FamilySessionKey = obj.optString("cloud189FamilySessionKey", ""),
                    cloud189FamilySessionSecret = obj.optString("cloud189FamilySessionSecret", ""),
                )
                if (isQrLoggedInCloudAccount(candidate)) {
                    add(candidate)
                }
            }
        }
    }

    /** 预检网盘登录导入文件，区分新增账号与同 ID/同账号冲突 */
    fun previewCloudLoginsImport(rawJson: String): Result<CloudLoginsPreview> = runCatching {
        val root = JSONObject(rawJson)
        val candidates = parseIncomingCloudAccounts(root)
        val existingAccounts = loadStorageAccounts()
        val newAccounts = mutableListOf<StorageAccount>()
        val conflicts = mutableListOf<CloudLoginConflict>()
        candidates.forEach { candidate ->
            val match = existingAccounts.firstOrNull { hasMatchingCloudIdentity(it, candidate) }
            if (match != null) {
                conflicts.add(CloudLoginConflict(existing = match, incoming = candidate))
            } else {
                newAccounts.add(candidate)
            }
        }
        CloudLoginsPreview(
            rawJson = rawJson,
            newAccounts = newAccounts,
            conflicts = conflicts,
        )
    }

    /**
     * 导入已扫码登录的夸克/天翼网盘账号（及其对应片源）：
     * - 默认追加模式（overwriteExisting = false）：跳过同 ID/同账号，绝不删除或覆盖现有网盘
     * - 确认覆盖模式（overwriteExisting = true）：追加新网盘，并仅更新冲突账号的登录凭据（保留原有 ID 与其余账号）
     */
    fun importCloudLoginsJson(
        rawJson: String,
        overwriteExisting: Boolean = false,
    ): Result<CloudLoginsImportResult> = runCatching {
        val root = JSONObject(rawJson)
        val candidates = parseIncomingCloudAccounts(root)

        val existingAccounts = loadStorageAccounts().toMutableList()
        val addedAccounts = mutableListOf<StorageAccount>()
        val eligibleSourceAccountIds = mutableSetOf<String>()
        var accountsOverwritten = 0
        var accountsSkipped = 0
        var accountsChanged = false

        candidates.forEach { candidate ->
            val matchIndex = existingAccounts.indexOfFirst { hasMatchingCloudIdentity(it, candidate) }
            if (matchIndex >= 0) {
                if (!overwriteExisting) {
                    accountsSkipped++
                    return@forEach
                }
                val existing = existingAccounts[matchIndex]
                val overwritten = existing.copy(
                    name = candidate.name.ifBlank { existing.name },
                    serverUrl = candidate.serverUrl,
                    initialPath = candidate.initialPath.ifBlank { existing.initialPath },
                    username = candidate.username.ifBlank { existing.username },
                    deviceId = candidate.deviceId.ifBlank { existing.deviceId },
                    refreshToken = candidate.refreshToken.ifBlank { existing.refreshToken },
                    queryToken = candidate.queryToken.ifBlank { existing.queryToken },
                    quarkLinkMethod = candidate.quarkLinkMethod.ifBlank { existing.quarkLinkMethod },
                    cloud189SessionKey = candidate.cloud189SessionKey.ifBlank { existing.cloud189SessionKey },
                    cloud189SessionSecret = candidate.cloud189SessionSecret.ifBlank { existing.cloud189SessionSecret },
                    cloud189FamilySessionKey = candidate.cloud189FamilySessionKey.ifBlank { existing.cloud189FamilySessionKey },
                    cloud189FamilySessionSecret = candidate.cloud189FamilySessionSecret.ifBlank { existing.cloud189FamilySessionSecret },
                )
                existingAccounts[matchIndex] = overwritten
                if (overwritten.id == candidate.id) {
                    eligibleSourceAccountIds.add(candidate.id)
                }
                if (overwritten.protocol == StorageProtocol.CLOUD_189_TV) {
                    Cloud189TvClient.clearSession(overwritten.id)
                } else {
                    QuarkTvClient.clearToken(overwritten.id)
                }
                accountsOverwritten++
                accountsChanged = true
                return@forEach
            }

            existingAccounts.add(candidate)
            addedAccounts.add(candidate)
            eligibleSourceAccountIds.add(candidate.id)
            if (candidate.protocol == StorageProtocol.CLOUD_189_TV) {
                Cloud189TvClient.clearSession(candidate.id)
            } else {
                QuarkTvClient.clearToken(candidate.id)
            }
            accountsChanged = true
        }

        if (accountsChanged) {
            persistStorageAccounts(existingAccounts)
        }

        val existingSources = loadSavedSources().toMutableList()
        val seenUris = existingSources.mapTo(mutableSetOf()) { it.uriString }
        var sourcesAdded = 0

        root.optJSONArray("savedSources")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val accountId = obj.optString("accountId").takeIf { it.isNotBlank() } ?: continue
                if (accountId !in eligibleSourceAccountIds) continue
                val uriStr = obj.optString("uri").takeIf { it.isNotBlank() } ?: continue
                if (!seenUris.add(uriStr)) continue
                existingSources.add(
                    SavedSource(
                        uriString = uriStr,
                        displayName = obj.optString("name", "网盘目录"),
                        isSafTree = obj.optBoolean("isSafTree", false),
                        addedAt = obj.optLong("addedAt", System.currentTimeMillis()),
                        accountId = accountId,
                    )
                )
                sourcesAdded++
            }
        }

        addedAccounts.forEach { acc ->
            if (seenUris.add(acc.rootUriString)) {
                existingSources.add(
                    SavedSource(
                        uriString = acc.rootUriString,
                        displayName = acc.name,
                        isSafTree = false,
                        addedAt = acc.addedAt,
                        accountId = acc.id,
                    )
                )
                sourcesAdded++
            }
        }

        if (sourcesAdded > 0) {
            persistSources(existingSources)
        }

        CloudLoginsImportResult(
            accountsAdded = addedAccounts.size,
            accountsOverwritten = accountsOverwritten,
            accountsSkipped = accountsSkipped,
            sourcesAdded = sourcesAdded,
        )
    }

    companion object {
        internal fun isQrLoggedInCloudAccount(account: StorageAccount): Boolean = when (account.protocol) {
            StorageProtocol.QUARK_TV ->
                account.refreshToken.isNotBlank() || account.queryToken.isNotBlank()
            StorageProtocol.CLOUD_189_TV ->
                (account.cloud189SessionKey.isNotBlank() && account.cloud189SessionSecret.isNotBlank()) ||
                    account.queryToken.isNotBlank() ||
                    account.refreshToken.isNotBlank()
            else -> false
        }

        internal fun hasMatchingCloudIdentity(existing: StorageAccount, incoming: StorageAccount): Boolean {
            if (existing.id == incoming.id) return true
            if (existing.protocol != incoming.protocol) return false
            return when (incoming.protocol) {
                StorageProtocol.QUARK_TV ->
                    (incoming.refreshToken.isNotBlank() && existing.refreshToken == incoming.refreshToken) ||
                        (incoming.queryToken.isNotBlank() && existing.queryToken == incoming.queryToken)
                StorageProtocol.CLOUD_189_TV ->
                    (incoming.deviceId.isNotBlank() && existing.deviceId.equals(incoming.deviceId, ignoreCase = true)) ||
                        (incoming.cloud189SessionKey.isNotBlank() && existing.cloud189SessionKey == incoming.cloud189SessionKey)
                else -> false
            }
        }
    }

    fun exportBackupJson(includeCredentials: Boolean): String {
        val settings = loadSettings()
        val settingsObj = JSONObject()
            .put("speed", settings.speed.toDouble())
            .put("aspectMode", settings.aspectMode.name)
            .put("autoPlayNext", settings.autoPlayNext)
            .put("subSizeSp", settings.subSizeSp)
            .put("subBottomPercent", settings.subBottomPercent)
            .put("subBackdrop", settings.subBackdrop)
            .put("thumbMode", settings.thumbMode.name)
            .put("remoteThumbPolicy", settings.remoteThumbPolicy.name)
            .put("viewMode", settings.viewMode.name)
            .put("sortMode", settings.sortMode.name)
            .put("continueWatchingPerFolderOnly", settings.continueWatchingPerFolderOnly)

        val accountsArr = JSONArray()
        loadStorageAccounts().forEach { acc ->
            accountsArr.put(serializeCloudAccount(acc, includeCredentials))
        }

        val sourcesArr = JSONArray()
        loadSavedSources().forEach { src ->
            sourcesArr.put(
                JSONObject()
                    .put("uri", src.uriString)
                    .put("name", src.displayName)
                    .put("isSafTree", src.isSafTree)
                    .put("addedAt", src.addedAt)
                    .put("accountId", src.accountId ?: "")
            )
        }

        val progressArr = JSONArray()
        loadAllProgressMap().values.forEach { item ->
            progressArr.put(
                JSONObject()
                    .put("key", item.key)
                    .put("uri", item.uriString)
                    .put("title", item.title)
                    .put("pos", item.positionMs)
                    .put("dur", item.durationMs)
                    .put("pct", item.percent)
                    .put("at", item.lastPlayedAt)
                    .put("parent", item.parentUriString ?: "")
                    .put("size", item.sizeBytes)
                    .put("mod", item.lastModified)
                    .put("thumbUrl", item.remoteThumbUrl ?: "")
            )
        }

        val offsetsObj = JSONObject()
        for ((k, v) in progressPrefs.all) {
            if (k.startsWith("offset:") && v is Long && v != 0L) {
                offsetsObj.put(k.removePrefix("offset:"), v)
            }
        }

        return JSONObject()
            .put("app", "localtv")
            .put("schemaVersion", 1)
            .put("exportedAt", System.currentTimeMillis())
            .put("includeCredentials", includeCredentials)
            .put("settings", settingsObj)
            .put("storageAccounts", accountsArr)
            .put("savedSources", sourcesArr)
            .put("progress", progressArr)
            .put("subtitleOffsets", offsetsObj)
            .toString(2)
    }

    fun importBackupJson(rawJson: String): Result<BackupImportResult> = runCatching {
        val root = JSONObject(rawJson)
        val appTag = root.optString("app")
        val hasKnownSection = root.has("settings") || root.has("storageAccounts") ||
            root.has("savedSources") || root.has("progress")
        if (appTag.isNotEmpty() && appTag != "localtv") {
            error("备份文件不是本地影院导出的设置")
        }
        if (!hasKnownSection) {
            error("备份文件格式无效")
        }
        if (root.optString("type") == "cloud_logins") {
            val res = importCloudLoginsJson(rawJson).getOrThrow()
            return@runCatching BackupImportResult(
                accountsImported = res.accountsAdded,
                sourcesImported = res.sourcesAdded,
                progressImported = 0,
                includesCredentials = true,
            )
        }

        val includesCreds = root.optBoolean("includeCredentials", false)

        // 1) 合并设置
        root.optJSONObject("settings")?.let { s ->
            val current = loadSettings()
            val merged = PlayerSettings(
                speed = s.optDouble("speed", current.speed.toDouble()).toFloat().coerceIn(0.5f, 3f),
                aspectMode = AspectMode.entries.firstOrNull { it.name == s.optString("aspectMode") }
                    ?: current.aspectMode,
                autoPlayNext = s.optBoolean("autoPlayNext", current.autoPlayNext),
                subSizeSp = s.optInt("subSizeSp", current.subSizeSp).coerceIn(14, 48),
                subBottomPercent = s.optInt("subBottomPercent", current.subBottomPercent).coerceIn(2, 50),
                subBackdrop = s.optBoolean("subBackdrop", current.subBackdrop),
                thumbMode = ThumbMode.entries.firstOrNull { it.name == s.optString("thumbMode") }
                    ?: current.thumbMode,
                remoteThumbPolicy = RemoteThumbPolicy.entries.firstOrNull { it.name == s.optString("remoteThumbPolicy") }
                    ?: current.remoteThumbPolicy,
                viewMode = ViewMode.entries.firstOrNull { it.name == s.optString("viewMode") }
                    ?: current.viewMode,
                sortMode = SortMode.entries.firstOrNull { it.name == s.optString("sortMode") }
                    ?: current.sortMode,
                continueWatchingPerFolderOnly = s.optBoolean(
                    "continueWatchingPerFolderOnly",
                    current.continueWatchingPerFolderOnly,
                ),
            )
            saveSettings(merged)
        }

        // 2) 合并存储账号（若备份不含凭据且本地已有同 id 账号，保留本地凭据）
        var accountsImported = 0
        root.optJSONArray("storageAccounts")?.let { arr ->
            val currentMap = loadStorageAccounts().associateByTo(LinkedHashMap()) { it.id }
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                val serverUrl = obj.optString("serverUrl").takeIf { it.isNotBlank() } ?: continue
                val proto = StorageProtocol.entries.firstOrNull { it.name == obj.optString("protocol") }
                    ?: StorageProtocol.AUTO
                val existing = currentMap[id]
                val incomingUser = obj.optString("username", "")
                val incomingPass = obj.optString("password", "")
                val incomingDeviceId = obj.optString("deviceId", "")
                val incomingRefresh = obj.optString("refreshToken", "")
                val incomingQuery = obj.optString("queryToken", "")
                val incoming189Sk = obj.optString("cloud189SessionKey", "")
                val incoming189Ss = obj.optString("cloud189SessionSecret", "")
                val incoming189Fsk = obj.optString("cloud189FamilySessionKey", "")
                val incoming189Fss = obj.optString("cloud189FamilySessionSecret", "")
                val mergedAcc = StorageAccount(
                    id = id,
                    name = obj.optString("name", existing?.name ?: "存储空间"),
                    serverUrl = serverUrl,
                    initialPath = obj.optString("initialPath", ""),
                    username = incomingUser.ifBlank { existing?.username.orEmpty() },
                    password = incomingPass.ifBlank { existing?.password.orEmpty() },
                    protocol = proto,
                    addedAt = obj.optLong("addedAt", existing?.addedAt ?: System.currentTimeMillis()),
                    deviceId = incomingDeviceId.ifBlank { existing?.deviceId.orEmpty() },
                    refreshToken = incomingRefresh.ifBlank { existing?.refreshToken.orEmpty() },
                    queryToken = incomingQuery.ifBlank { existing?.queryToken.orEmpty() },
                    quarkLinkMethod = obj.optString("quarkLinkMethod", "download").ifBlank { "download" },
                    cloud189SessionKey = incoming189Sk.ifBlank { existing?.cloud189SessionKey.orEmpty() },
                    cloud189SessionSecret = incoming189Ss.ifBlank { existing?.cloud189SessionSecret.orEmpty() },
                    cloud189FamilySessionKey = incoming189Fsk.ifBlank { existing?.cloud189FamilySessionKey.orEmpty() },
                    cloud189FamilySessionSecret = incoming189Fss.ifBlank { existing?.cloud189FamilySessionSecret.orEmpty() },
                )
                currentMap[id] = mergedAcc
                if (mergedAcc.protocol == StorageProtocol.CLOUD_189_TV) {
                    Cloud189TvClient.clearSession(id)
                } else if (mergedAcc.protocol == StorageProtocol.QUARK_TV && mergedAcc.refreshToken.isNotBlank()) {
                    QuarkTvClient.clearToken(id)
                } else if (mergedAcc.protocol != StorageProtocol.ALIST && mergedAcc.protocol != StorageProtocol.QUARK_TV) {
                    val creds = JSONObject()
                        .put("user", mergedAcc.username)
                        .put("pass", mergedAcc.password)
                    webDavCredsPrefs.edit().putString(mergedAcc.rootUriString, creds.toString()).apply()
                }
                accountsImported++
            }
            persistStorageAccounts(currentMap.values.toList())
        }

        // 3) 合并片源（按 uri 去重）
        var sourcesImported = 0
        root.optJSONArray("savedSources")?.let { arr ->
            val existing = loadSavedSources().toMutableList()
            val seen = existing.mapTo(mutableSetOf()) { it.uriString }
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val uriStr = obj.optString("uri").takeIf { it.isNotBlank() } ?: continue
                if (!seen.add(uriStr)) continue
                existing.add(
                    SavedSource(
                        uriString = uriStr,
                        displayName = obj.optString("name", "视频文件夹"),
                        isSafTree = obj.optBoolean("isSafTree", true),
                        addedAt = obj.optLong("addedAt", 0L),
                        accountId = obj.optString("accountId").takeIf { it.isNotBlank() },
                    )
                )
                sourcesImported++
            }
            persistSources(existing)
        }

        // 4) 合并播放进度（同视频保留较新记录）
        var progressImported = 0
        root.optJSONArray("progress")?.let { arr ->
            val currentMap = loadAllProgressMap()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val parsed = parseProgressJson(obj.toString()) ?: continue
                val existing = currentMap[parsed.key]
                if (existing == null || parsed.lastPlayedAt >= existing.lastPlayedAt) {
                    saveProgress(parsed)
                    progressImported++
                }
            }
        }

        // 5) 合并字幕时间偏移
        root.optJSONObject("subtitleOffsets")?.let { offsets ->
            val editor = progressPrefs.edit()
            val keys = offsets.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = offsets.optLong(key, 0L)
                if (value != 0L) {
                    editor.putLong("offset:$key", value)
                }
            }
            editor.apply()
        }

        BackupImportResult(
            accountsImported = accountsImported,
            sourcesImported = sourcesImported,
            progressImported = progressImported,
            includesCredentials = includesCreds,
        )
    }
}
