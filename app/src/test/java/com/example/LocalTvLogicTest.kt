package com.example

import com.example.core.AlistClient
import com.example.core.PlaybackProgress
import com.example.core.Cloud189Node
import com.example.core.Cloud189TvClient
import com.example.core.QuarkTvClient
import com.example.core.RemoteThumbPolicy
import com.example.core.SavedSource
import com.example.core.StorageAccount
import com.example.core.StorageProtocol
import com.example.core.SubtitleCue
import com.example.core.WebDavClient
import com.example.core.cueTextAt
import com.example.core.decodeText
import com.example.core.filterContinueWatching
import com.example.core.formatFileSize
import com.example.core.formatSeekDelta
import com.example.core.formatTime
import com.example.core.frameScore
import com.example.core.isLanHttpUrl
import com.example.core.isRemoteMediaUri
import com.example.core.isUriUnderSource
import com.example.core.matchSubtitles
import com.example.core.naturalOrder
import com.example.core.parseSubtitles
import com.example.core.resolutionBadge
import com.example.core.resolveFolderDisplayPath
import com.example.core.resumePosition
import com.example.core.scrubBucketMs
import com.example.core.seekStep
import com.example.core.shouldAutoExtractVideoFrame
import com.example.core.stableThumbKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class LocalTvLogicTest {

    @Test
    fun `natural order sorts episode numbers numerically`() {
        val list = listOf("ep10.mkv", "ep2.mkv", "ep1.mkv", "ep100.mkv", "ep3.mkv")
        val sorted = list.sortedWith(naturalOrder)
        assertEquals(listOf("ep1.mkv", "ep2.mkv", "ep3.mkv", "ep10.mkv", "ep100.mkv"), sorted)
    }

    @Test
    fun `matchSubtitles prioritizes exact and chinese suffix matches`() {
        val candidates = listOf("other.srt", "movie.en.srt", "movie.zh.ass", "movie.chs.srt", "readme.txt")
        val (matched, hasMatch) = matchSubtitles("movie.mkv", candidates) { it }
        assertTrue(hasMatch)
        assertEquals("movie.chs.srt", matched.first())
        assertEquals(4, matched.size)
        assertTrue("readme.txt" !in matched)
    }

    @Test
    fun `parseSubtitles handles malformed ASS header without crashing`() {
        val badAss = """
            [Events]
            Format: Layer, Style, Text
            Dialogue: 0,Default,ShouldSkipSafely
        """.trimIndent()
        val cues = parseSubtitles(badAss, "ass")
        assertTrue(cues.isEmpty())
    }

    @Test
    fun `parseSubtitles parses valid SRT and cleans html tags and entities`() {
        val srt = """
            1
            00:00:01,000 --> 00:00:04,500
            <i>Hello</i>&nbsp;&amp;&nbsp;World

            2
            00:00:03,000 --> 00:00:06,000
            Second line
        """.trimIndent()
        val cues = parseSubtitles(srt, "srt")
        assertEquals(2, cues.size)
        assertEquals("Hello & World", cues[0].text)
        assertEquals("Hello & World\nSecond line", cueTextAt(cues, 3_500L))
        assertEquals("Second line", cueTextAt(cues, 5_000L))
        assertEquals("", cueTextAt(cues, 500L))
    }

    @Test
    fun `binary search cueTextAt finds cues accurately in large list`() {
        val cues = (0 until 2500).map { i ->
            val start = i * 2000L
            SubtitleCue(start, start + 1500L, "cue_$i")
        }
        assertEquals("cue_0", cueTextAt(cues, 500L))
        assertEquals("cue_1234", cueTextAt(cues, 1234 * 2000L + 100L))
        assertEquals("", cueTextAt(cues, 1234 * 2000L + 1800L))
        assertEquals("cue_2499", cueTextAt(cues, 2499 * 2000L + 1499L))
    }

    @Test
    fun `decodeText detects BOM and GB18030 fallback`() {
        val gbText = "本地影院字幕测试"
        val gbBytes = gbText.toByteArray(Charset.forName("GB18030"))
        assertEquals(gbText, decodeText(gbBytes))

        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "你好".toByteArray(Charsets.UTF_8)
        assertEquals("你好", decodeText(utf8Bom))
    }

    @Test
    fun `frameScore penalizes pure black and solid colors`() {
        val black = IntArray(64) { 0xFF000000.toInt() }
        val midContrast = IntArray(64) { idx ->
            if (idx % 2 == 0) 0xFF202020.toInt() else 0xFFD0D0D0.toInt()
        }
        val darkDim = IntArray(64) { idx ->
            if (idx % 2 == 0) 0xFF050505.toInt() else 0xFF202020.toInt()
        }
        assertEquals(0.0, frameScore(black), 0.001)
        assertTrue(frameScore(midContrast) > frameScore(darkDim))
    }

    @Test
    fun `seekStep scales with repeat and long duration`() {
        val dur = 2L * 3600L * 1000L // 2 hours
        assertEquals(10_000L, seekStep(0, dur))
        assertEquals(30_000L, seekStep(5, dur))
        assertEquals(60_000L, seekStep(15, dur))
        assertEquals(144_000L, seekStep(30, dur))
    }

    @Test
    fun `resumePosition skips intro and outro`() {
        assertEquals(0L, resumePosition(5_000L, 600_000L))
        assertEquals(120_000L, resumePosition(120_000L, 600_000L))
        assertEquals(0L, resumePosition(585_000L, 600_000L))
        assertEquals(0L, resumePosition(575_000L, 600_000L))
    }

    @Test
    fun `formatting and hashing helpers work reliably`() {
        assertEquals("05:12", formatTime(312_000L))
        assertEquals("1:01:05", formatTime(3_665_000L))
        assertEquals("+01:30", formatSeekDelta(150_000L, 60_000L))
        assertEquals("-00:45", formatSeekDelta(15_000L, 60_000L))
        assertEquals("1.5 GB", formatFileSize((1.5 * 1024 * 1024 * 1024).toLong()))
        assertEquals("4K", resolutionBadge(3840, 2160))
        assertEquals("1080P", resolutionBadge(1920, 1080))
        assertEquals("720P", resolutionBadge(1280, 720))
        assertNull(resolutionBadge(640, 480))
        assertEquals(15_000L, scrubBucketMs(19_999L, 5_000L))
        assertNotEquals(
            stableThumbKey("content://a/1", 100L, 1L),
            stableThumbKey("content://a/2", 100L, 1L),
        )
    }

    @Test
    fun `filterContinueWatching keeps only latest video per folder when enabled`() {
        val items = listOf(
            PlaybackProgress("k1", "content://f/a/1.mp4", "A1", 20_000L, 100_000L, 20, 100L, "folder://A"),
            PlaybackProgress("k2", "content://f/a/2.mp4", "A2", 30_000L, 100_000L, 30, 300L, "folder://A"),
            PlaybackProgress("k3", "content://f/b/1.mp4", "B1", 15_000L, 100_000L, 15, 200L, "folder://B"),
            PlaybackProgress("k4", "content://f/b/2.mp4", "B2", 2_000L, 100_000L, 0, 500L, "folder://B"),
        )
        val perFolder = filterContinueWatching(items, perFolderOnly = true)
        assertEquals(listOf("k2", "k3"), perFolder.map { it.key })

        val allRecent = filterContinueWatching(items, perFolderOnly = false)
        assertEquals(listOf("k2", "k3", "k1"), allRecent.map { it.key })

        // Verify no artificial 16-item cap
        val many = (1..25).map { i ->
            PlaybackProgress("m$i", "content://f/d$i/v.mp4", "V$i", 10_000L, 100_000L, 10, i.toLong(), "folder://d$i")
        }
        assertEquals(25, filterContinueWatching(many, perFolderOnly = true).size)
    }

    @Test
    fun `resolveFolderDisplayPath shows full relative path for subfolders`() {
        val bbcRoot = SavedSource(
            uriString = "content://com.android.externalstorage.documents/tree/primary%3AMovies%2FBBC%E5%AD%97%E6%AF%8D",
            displayName = "BBC字母",
            isSafTree = true,
        )
        val appRoot = SavedSource(
            uriString = "file:///storage/emulated/0/Android/data/com.example/files/Videos",
            displayName = "应用内置视频",
            isSafTree = false,
        )
        val sources = listOf(bbcRoot, appRoot)

        // Exact root folder
        assertEquals("BBC字母", resolveFolderDisplayPath(bbcRoot.uriString, sources))

        // Nested SAF subfolder (1 level & 2 levels)
        val sub1 = "content://com.android.externalstorage.documents/tree/primary%3AMovies%2FBBC%E5%AD%97%E6%AF%8D/document/primary%3AMovies%2FBBC%E5%AD%97%E6%AF%8D%2F%E5%8E%BB%E5%A4%B4%E5%8E%BB%E5%B0%BEvideo"
        assertEquals("BBC字母 / 去头去尾video", resolveFolderDisplayPath(sub1, sources))

        val sub2 = "content://com.android.externalstorage.documents/tree/primary%3AMovies%2FBBC%E5%AD%97%E6%AF%8D/document/primary%3AMovies%2FBBC%E5%AD%97%E6%AF%8D%2FS01%2F1080P"
        assertEquals("BBC字母 / S01 / 1080P", resolveFolderDisplayPath(sub2, sources))

        // Nested file:// subfolder
        assertEquals(
            "应用内置视频 / 动画 / 第一季",
            resolveFolderDisplayPath(
                "file:///storage/emulated/0/Android/data/com.example/files/Videos/动画/第一季",
                sources,
            ),
        )

        // Fallback when unmatched
        assertEquals(
            "Screenrecords",
            resolveFolderDisplayPath(
                "content://com.android.externalstorage.documents/tree/primary%3ADCIM%2FScreenrecords",
                sources,
            ),
        )
    }

    @Test
    fun `webdav url normalization auth header and display name work`() {
        assertEquals("http://192.168.1.10:5244/dav", WebDavClient.normalizeUrl("  192.168.1.10:5244/dav/ "))
        assertEquals("https://nas.example.com/videos", WebDavClient.normalizeUrl("https://nas.example.com/videos///"))
        assertNull(WebDavClient.buildBasicAuthHeader("", ""))
        assertEquals("Basic YWRtaW46MTIzNA==", WebDavClient.buildBasicAuthHeader("admin", "1234"))
        assertEquals("电影库 (192.168.1.10)", WebDavClient.defaultDisplayName("http://192.168.1.10:5244/dav/%E7%94%B5%E5%BD%B1%E5%BA%93/"))
    }

    @Test
    fun `webdav parsePropfindXml parses namespaces decodes names and skips self and dotfiles`() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>/dav/Videos/</D:href>
                <D:propstat><D:prop>
                  <D:resourcetype><D:collection/></D:resourcetype>
                </D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/Videos/.hidden.mp4</D:href>
                <D:propstat><D:prop>
                  <D:getcontentlength>1024</D:getcontentlength>
                </D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/Videos/%E5%8A%A8%E7%94%BB/</D:href>
                <D:propstat><D:prop>
                  <D:resourcetype><D:collection/></D:resourcetype>
                  <D:getlastmodified>Mon, 01 Jan 2024 12:00:00 GMT</D:getlastmodified>
                </D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/Videos/EP01%20%E6%B5%8B%E8%AF%95.mkv</D:href>
                <D:propstat><D:prop>
                  <D:displayname>EP01 测试.mkv</D:displayname>
                  <D:getcontentlength>2048000</D:getcontentlength>
                </D:prop></D:propstat>
              </D:response>
            </D:multistatus>
        """.trimIndent()
        val items = WebDavClient.parsePropfindXml(xml, "http://192.168.1.10:5244/dav/Videos/")
        assertEquals(2, items.size)
        assertTrue(items[0].isDirectory)
        assertEquals("动画", items[0].name)
        assertEquals("http://192.168.1.10:5244/dav/Videos/%E5%8A%A8%E7%94%BB", items[0].url)
        assertEquals("EP01 测试.mkv", items[1].name)
        assertEquals(2_048_000L, items[1].sizeBytes)
        assertEquals(false, items[1].isDirectory)
    }

    @Test
    fun `resolveFolderDisplayPath preserves casing for webdav subfolders`() {
        val davRoot = SavedSource(
            uriString = "http://192.168.1.10:5244/dav/Movies",
            displayName = "家里NAS",
            isSafTree = false,
        )
        assertEquals("家里NAS", resolveFolderDisplayPath("HTTP://192.168.1.10:5244/dav/Movies/", listOf(davRoot)))
        assertEquals(
            "家里NAS / BBC字母 / S01_1080P",
            resolveFolderDisplayPath(
                "http://192.168.1.10:5244/dav/Movies/BBC%E5%AD%97%E6%AF%8D/S01_1080P",
                listOf(davRoot),
            ),
        )
    }

    @Test
    fun `storage account normalizes urls paths and root uri per protocol`() {
        val webdavAcc = StorageAccount(
            id = "acc-1",
            name = "家里NAS",
            serverUrl = " 192.168.1.10:5244/// ",
            initialPath = " dav/Movies/ ",
            protocol = StorageProtocol.WEBDAV,
        )
        assertEquals("http://192.168.1.10:5244", webdavAcc.normalizedServerUrl)
        assertEquals("/dav/Movies", webdavAcc.normalizedInitialPath)
        assertEquals("http://192.168.1.10:5244/dav/Movies", webdavAcc.rootUriString)

        val autoAcc = webdavAcc.copy(protocol = StorageProtocol.AUTO, initialPath = "")
        assertEquals("", autoAcc.normalizedInitialPath)
        assertEquals("http://192.168.1.10:5244", autoAcc.rootUriString)

        val alistAcc = StorageAccount(
            id = "alist-id",
            name = "夸克",
            serverUrl = "https://list.example.com/",
            initialPath = "\\夸克\\电影\\",
            protocol = StorageProtocol.ALIST,
        )
        assertEquals("https://list.example.com", alistAcc.normalizedServerUrl)
        assertEquals("/夸克/电影", alistAcc.normalizedInitialPath)
        assertEquals("alist://alist-id/夸克/电影", alistAcc.rootUriString)
    }

    @Test
    fun `webdav isSameOrigin matches host case-insensitively and port strictly`() {
        assertTrue(WebDavClient.isSameOrigin("http://192.168.1.10:5244/dav/a.mp4", "http://192.168.1.10:5244/d/b.mp4"))
        assertTrue(WebDavClient.isSameOrigin("https://NAS.Example.com/a", "https://nas.example.com:443/b"))
        assertFalse(WebDavClient.isSameOrigin("http://192.168.1.10:5244/a", "https://cdn.quark.cn/video.mp4"))
        assertFalse(WebDavClient.isSameOrigin("http://192.168.1.10:5244/a", "http://192.168.1.10:5245/a"))
        assertFalse(WebDavClient.isSameOrigin("http://192.168.1.10/a", "https://192.168.1.10/a"))
    }

    @Test
    fun `alist uri build and parse preserve chinese spaces and plus signs`() {
        assertEquals("alist://acc1", AlistClient.buildAlistUri("acc1", "/"))
        assertEquals("acc1" to "/", AlistClient.parseAlistUri("alist://acc1"))
        assertEquals("acc1" to "/", AlistClient.parseAlistUri("alist://acc1/"))

        val built = AlistClient.buildAlistUri("acc1", "/电影/BBC 字母/1080P+HDR")
        assertEquals("alist://acc1/%E7%94%B5%E5%BD%B1/BBC%20%E5%AD%97%E6%AF%8D/1080P%2BHDR", built)
        assertEquals("acc1" to "/电影/BBC 字母/1080P+HDR", AlistClient.parseAlistUri(built))
    }

    @Test
    fun `resolveFolderDisplayPath supports alist nested folders`() {
        val alistRoot = SavedSource(
            uriString = "alist://acc9/Movies",
            displayName = "Alist网盘",
            isSafTree = false,
            accountId = "acc9",
        )
        assertEquals("Alist网盘", resolveFolderDisplayPath("alist://acc9/Movies/", listOf(alistRoot)))
        assertEquals(
            "Alist网盘 / BBC字母 / S01",
            resolveFolderDisplayPath(
                "alist://acc9/Movies/BBC%E5%AD%97%E6%AF%8D/S01",
                listOf(alistRoot),
            ),
        )
    }

    @Test
    fun `quark tv sign uri helpers and folder resolution work`() {
        val sign = QuarkTvClient.generateReqSign(
            method = "GET",
            pathname = "/file",
            deviceId = "dev123",
            timestampMs = 1700000000000L,
            signKey = "testkey",
        )
        assertEquals("1700000000000", sign.timestamp)
        assertEquals("dev123", sign.deviceId)
        assertEquals(QuarkTvClient.md5Hex("dev1231700000000000"), sign.reqId)
        assertEquals(QuarkTvClient.sha256Hex("GET&/file&1700000000000&testkey"), sign.xPanToken)

        val autoDev = QuarkTvClient.generateReqSign("GET", "/oauth/authorize", "", 1700000000000L)
        assertEquals(QuarkTvClient.md5Hex("1700000000000"), autoDev.deviceId)

        val acc = StorageAccount(
            id = "q1",
            name = "夸克网盘",
            serverUrl = QuarkTvClient.API_BASE,
            protocol = StorageProtocol.QUARK_TV,
            deviceId = "dev123",
            refreshToken = "rt_abc",
        )
        assertEquals("quark://q1/0", acc.rootUriString)
        assertEquals("quark://q1/0", QuarkTvClient.buildQuarkUri("q1", "0"))
        val folderUri = QuarkTvClient.buildQuarkUri("q1", "fid99", "BBC 字母+4K")
        assertEquals("quark://q1/fid99/BBC%20%E5%AD%97%E6%AF%8D%2B4K", folderUri)
        assertEquals("q1" to "fid99", QuarkTvClient.parseQuarkUri(folderUri))
        assertEquals("BBC 字母+4K", QuarkTvClient.displayNameFromQuarkUri(folderUri))

        val qRoot = SavedSource("quark://q1/0", "我的夸克", isSafTree = false, accountId = "q1")
        assertTrue(qRoot.isQuark)
        assertTrue(qRoot.isWebDav)
        assertTrue(isUriUnderSource(folderUri, qRoot))
        assertEquals("我的夸克", resolveFolderDisplayPath("quark://q1/0", listOf(qRoot)))
        assertEquals("我的夸克 / BBC 字母+4K", resolveFolderDisplayPath(folderUri, listOf(qRoot)))
    }

    @Test
    fun `remote thumbnail policy protects quark and gates webdav and alist properly`() {
        assertFalse(isRemoteMediaUri("file:///storage/emulated/0/Movies/a.mp4"))
        assertFalse(isRemoteMediaUri("content://com.android.externalstorage.documents/tree/primary%3AMovies"))
        assertTrue(isRemoteMediaUri("http://192.168.1.10:5244/dav/a.mp4"))
        assertTrue(isRemoteMediaUri("https://nas.example.com/a.mp4"))
        assertTrue(isRemoteMediaUri("alist://acc1/Movies/a.mp4"))
        assertTrue(isRemoteMediaUri("quark://q1/fid1/a.mp4"))

        assertTrue(isLanHttpUrl("http://192.168.1.10:5244/dav/a.mp4"))
        assertTrue(isLanHttpUrl("http://10.0.0.5/a.mp4"))
        assertTrue(isLanHttpUrl("http://172.16.5.4/a.mp4"))
        assertTrue(isLanHttpUrl("http://nas.local:8080/a.mp4"))
        assertTrue(isLanHttpUrl("http://localhost:5244/a.mp4"))
        assertFalse(isLanHttpUrl("http://172.32.0.1/a.mp4"))
        assertFalse(isLanHttpUrl("https://161.33.213.126:5244/dav/a.mp4"))
        assertFalse(isLanHttpUrl("https://cdn.quark.cn/video.mp4"))

        // Local always allowed regardless of policy
        assertTrue(shouldAutoExtractVideoFrame("file:///a.mp4", RemoteThumbPolicy.OFF))
        assertTrue(shouldAutoExtractVideoFrame("content://a/1", RemoteThumbPolicy.OFF))

        // Quark always disallowed from auto frame extraction
        assertFalse(shouldAutoExtractVideoFrame("quark://q1/fid1/a.mp4", RemoteThumbPolicy.OFF))
        assertFalse(shouldAutoExtractVideoFrame("quark://q1/fid1/a.mp4", RemoteThumbPolicy.LAN_ONLY))
        assertFalse(shouldAutoExtractVideoFrame("quark://q1/fid1/a.mp4", RemoteThumbPolicy.ALL))

        // WebDAV / Alist respect policy
        val lanDav = "http://192.168.1.10:5244/dav/a.mkv"
        val wanDav = "https://161.33.213.126:5244/dav/a.mkv"
        assertFalse(shouldAutoExtractVideoFrame(lanDav, RemoteThumbPolicy.OFF))
        assertTrue(shouldAutoExtractVideoFrame(lanDav, RemoteThumbPolicy.LAN_ONLY))
        assertFalse(shouldAutoExtractVideoFrame(wanDav, RemoteThumbPolicy.LAN_ONLY))
        assertTrue(shouldAutoExtractVideoFrame(wanDav, RemoteThumbPolicy.ALL))

        assertTrue(shouldAutoExtractVideoFrame("alist://a1/m.mkv", RemoteThumbPolicy.LAN_ONLY, "http://192.168.1.10:5244"))
        assertFalse(shouldAutoExtractVideoFrame("alist://a1/m.mkv", RemoteThumbPolicy.LAN_ONLY, "https://list.example.com"))

        // Cloud 189 always disallowed from auto frame extraction
        assertTrue(isRemoteMediaUri("cloud189://c1/p:123/a.mp4"))
        assertFalse(shouldAutoExtractVideoFrame("cloud189://c1/p:123/a.mp4", RemoteThumbPolicy.OFF))
        assertFalse(shouldAutoExtractVideoFrame("cloud189://c1/p:123/a.mp4", RemoteThumbPolicy.LAN_ONLY))
        assertFalse(shouldAutoExtractVideoFrame("cloud189://c1/p:123/a.mp4", RemoteThumbPolicy.ALL))
    }

    @Test
    fun `cloud189 uri signing session parsing and folder resolution work`() {
        val acc = StorageAccount(
            id = "c1",
            name = "天翼云盘",
            serverUrl = Cloud189TvClient.API_BASE,
            protocol = StorageProtocol.CLOUD_189_TV,
            cloud189SessionKey = "sk_1",
            cloud189SessionSecret = "ss_1",
        )
        assertEquals("cloud189://c1/root", acc.rootUriString)
        assertEquals("cloud189://c1/root", Cloud189TvClient.buildRootUri("c1"))

        val personalNode = Cloud189TvClient.personalNodeId("12345")
        val personalUri = Cloud189TvClient.buildUri("c1", personalNode, "动画片+4K")
        assertEquals("c1" to "p:12345", Cloud189TvClient.parseUri(personalUri))
        assertEquals("动画片+4K", Cloud189TvClient.displayNameFromUri(personalUri))
        assertEquals(Cloud189Node.Personal("12345"), Cloud189TvClient.parseNode("p:12345"))

        val familyNode = Cloud189TvClient.familyNodeId("987", "555")
        val familyUri = Cloud189TvClient.buildUri("c1", familyNode, "家庭云")
        assertEquals("c1" to "f:987:555", Cloud189TvClient.parseUri(familyUri))
        assertEquals(Cloud189Node.Family("987", "555"), Cloud189TvClient.parseNode("f:987:555"))
        assertEquals(Cloud189Node.VirtualRoot, Cloud189TvClient.parseNode("root"))

        val rootSrc = SavedSource("cloud189://c1/root", "我的天翼", isSafTree = false, accountId = "c1")
        assertTrue(rootSrc.isCloud189)
        assertTrue(rootSrc.isWebDav)
        assertTrue(isUriUnderSource(personalUri, rootSrc))
        assertTrue(isUriUnderSource(familyUri, rootSrc))
        assertEquals("我的天翼", resolveFolderDisplayPath("cloud189://c1/root", listOf(rootSrc)))
        assertEquals("我的天翼 / 动画片+4K", resolveFolderDisplayPath(personalUri, listOf(rootSrc)))

        // HMAC-SHA1 canonical request signing
        val sig = Cloud189TvClient.signSessionRequest(
            sessionKey = "sk",
            sessionSecret = "secret",
            method = "get",
            requestUri = "/open/file/listFiles.action",
            dateHeader = "Sat, 26 Dec 2026 10:00:00 GMT",
        )
        val expected = Cloud189TvClient.hmacSha1Hex(
            "SessionKey=sk&Operate=GET&RequestURI=/open/file/listFiles.action&Date=Sat, 26 Dec 2026 10:00:00 GMT",
            "secret",
        )
        assertEquals(expected, sig)
        assertEquals(40, sig.length)

        // XML session parsing (JSONObject is verified in Robolectric test)
        val xmlSession = Cloud189TvClient.parseSessionPayload(
            "<userSession><sessionKey>skX</sessionKey><sessionSecret>ssX</sessionSecret><accessToken>atX</accessToken></userSession>"
        )
        assertEquals("skX", xmlSession?.sessionKey)
        assertEquals("ssX", xmlSession?.sessionSecret)
        assertEquals("atX", xmlSession?.accessToken)

        assertEquals(
            "https://download.cloud.189.cn/f?a=1&b=2",
            Cloud189TvClient.normalizeDownloadUrl("https://download.cloud.189.cn/f?a=1&amp;b=2"),
        )
    }

    @Test
    fun cloud189_qr_poll_status_classification_handles_scanned_pending_expired_and_device_lock() {
        assertEquals(
            com.example.core.Cloud189PollResult.Pending,
            Cloud189TvClient.classifyQrPollStatus(-106, ""),
        )
        assertEquals(
            com.example.core.Cloud189PollResult.Scanned,
            Cloud189TvClient.classifyQrPollStatus(-11002, ""),
        )
        assertEquals(
            com.example.core.Cloud189PollResult.Expired,
            Cloud189TvClient.classifyQrPollStatus(-11001, ""),
        )
        assertEquals(
            com.example.core.Cloud189PollResult.Pending,
            Cloud189TvClient.classifyQrPollStatus(-11002, "二维码未扫描"),
        )
        assertEquals(
            com.example.core.Cloud189PollResult.Scanned,
            Cloud189TvClient.classifyQrPollStatus(-106, "已扫码，请在手机确认"),
        )
        assertEquals(
            com.example.core.Cloud189PollResult.Cancelled,
            Cloud189TvClient.classifyQrPollStatus(-1, "用户取消登录"),
        )
        assertEquals(null, Cloud189TvClient.classifyQrPollStatus(0, "ok"))

        val lockErr = Cloud189TvClient.classifyQrPollStatus(50002, "触发设备锁二次验证")
        assertTrue(lockErr is com.example.core.Cloud189PollResult.Error && lockErr.isTerminal)

        val loginUrl = Cloud189TvClient.buildLoginWebUrl(12345L)
        assertTrue(loginUrl.startsWith("https://cloud.189.cn/api/portal/unifyLoginForPC.action"))
        assertTrue(loginUrl.contains("appId=8025431004"))
        assertTrue(loginUrl.contains("timeStamp=12345"))

        val dateStr = Cloud189TvClient.rfc1123Date(1766743200000L)
        assertTrue("Expected strict GMT suffix, got: $dateStr", dateStr.endsWith(" GMT"))

        val openSig = Cloud189TvClient.signOpenApiParams(
            queryParams = listOf("folderId" to "-11", "pageNum" to "1"),
            timestampMs = 1700000000000L,
            appKey = Cloud189TvClient.APP_KEY_OPEN,
        )
        assertEquals(
            Cloud189TvClient.md5Hex("AppKey=600100422&Timestamp=1700000000000&folderId=-11&pageNum=1"),
            openSig,
        )
        assertEquals(32, openSig.length)

        val openAtSig = Cloud189TvClient.signOpenApiParams(
            queryParams = listOf("folderId" to "-11", "pageNum" to "1"),
            timestampMs = 1700000000000L,
            appKey = Cloud189TvClient.APP_KEY_OPEN,
            accessToken = "tok_123",
        )
        assertEquals(
            Cloud189TvClient.md5Hex("AccessToken=tok_123&AppKey=600100422&Timestamp=1700000000000&folderId=-11&pageNum=1"),
            openAtSig,
        )

        val atHmacSig = Cloud189TvClient.signAccessTokenRequest(
            accessToken = "tok_123",
            sessionSecret = "secret",
            method = "get",
            requestUri = "/open/file/listFiles.action",
            dateHeader = "Sat, 26 Dec 2026 10:00:00 GMT",
        )
        assertEquals(
            Cloud189TvClient.hmacSha1Hex(
                "AccessToken=tok_123&Operate=GET&RequestURI=/open/file/listFiles.action&Date=Sat, 26 Dec 2026 10:00:00 GMT",
                "secret",
            ),
            atHmacSig,
        )

        assertTrue(Cloud189TvClient.isSignatureOrDateError(400, """{"errorCode":"AccessTokenSignature","errorMsg":"accessTokenSignature is not match"}"""))
        assertTrue(Cloud189TvClient.isSignatureOrDateError(200, """{"res_code":"InvalidSignature","res_message":"date/signature is null"}"""))
        assertTrue(Cloud189TvClient.isSignatureOrDateError(404, "not found"))
        assertFalse(Cloud189TvClient.isSignatureOrDateError(400, """{"errorCode":"FileNotFound","errorMsg":"folder does not exist"}"""))

        assertEquals(
            "https://img.cloud.189.cn/600?a=1&b=2",
            Cloud189TvClient.extractBestThumbnailUrl(
                "https://img.cloud.189.cn/600?a=1&amp;b=2",
                "https://img.cloud.189.cn/320",
                "https://img.cloud.189.cn/160",
                "https://img.cloud.189.cn/80",
            ),
        )
        assertEquals(
            "https://img.cloud.189.cn/320",
            Cloud189TvClient.extractBestThumbnailUrl("", "https://img.cloud.189.cn/320", null, "https://img.cloud.189.cn/80"),
        )
        assertEquals(
            "https://img.cloud.189.cn/160",
            Cloud189TvClient.extractBestThumbnailUrl(null, "", "https://img.cloud.189.cn/160", "https://img.cloud.189.cn/80"),
        )
        assertNull(Cloud189TvClient.extractBestThumbnailUrl("", null, "not-a-url"))
    }
}
