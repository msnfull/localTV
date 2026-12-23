package com.example

import com.example.core.PlaybackProgress
import com.example.core.SavedSource
import com.example.core.SubtitleCue
import com.example.core.cueTextAt
import com.example.core.decodeText
import com.example.core.filterContinueWatching
import com.example.core.formatFileSize
import com.example.core.formatSeekDelta
import com.example.core.formatTime
import com.example.core.frameScore
import com.example.core.matchSubtitles
import com.example.core.naturalOrder
import com.example.core.parseSubtitles
import com.example.core.resolutionBadge
import com.example.core.resolveFolderDisplayPath
import com.example.core.resumePosition
import com.example.core.scrubBucketMs
import com.example.core.seekStep
import com.example.core.stableThumbKey
import org.junit.Assert.assertEquals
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
}
