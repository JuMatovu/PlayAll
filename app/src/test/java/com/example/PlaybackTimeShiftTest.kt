package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.playback.BufferedHlsSegment
import com.example.playback.HlsTimeShiftManager
import com.example.playback.PlayAllPlaybackController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlaybackTimeShiftTest {

    @Test
    fun `hls timeshift detects encrypted and drm playlists while allowing clear unprotected hls`() {
        val clearManifest = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXTINF:6.0,
            seg1.ts
        """.trimIndent()
        assertFalse(HlsTimeShiftManager.isPlaylistEncryptedOrDrm(clearManifest))

        val methodNoneManifest = """
            #EXTM3U
            #EXT-X-KEY:METHOD=NONE
            #EXTINF:6.0,
            seg1.ts
        """.trimIndent()
        assertFalse(HlsTimeShiftManager.isPlaylistEncryptedOrDrm(methodNoneManifest))

        val aesEncrypted = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="https://keys.example.com/k"
            #EXTINF:6.0,
            seg1.ts
        """.trimIndent()
        assertTrue(HlsTimeShiftManager.isPlaylistEncryptedOrDrm(aesEncrypted))

        val sampleAesSession = """
            #EXTM3U
            #EXT-X-SESSION-KEY:METHOD=SAMPLE-AES,URI="skd://fairplay"
        """.trimIndent()
        assertTrue(HlsTimeShiftManager.isPlaylistEncryptedOrDrm(sampleAesSession))
    }

    @Test
    fun `rolling timeshift evicts oldest segments on duration budget or low disk floor`() {
        val dummyFile = File.createTempFile("ts_seg", ".ts").apply { deleteOnExit() }
        val segments = (1..6).map { i ->
            BufferedHlsSegment(
                segmentKey = "seg_$i",
                remoteUrl = "https://cdn.example.com/seg_$i.ts",
                extInfLine = "#EXTINF:10.0,",
                durationSec = 10.0,
                mediaSequence = i.toLong(),
                localFile = dummyFile,
                sizeBytes = 5_000_000L,
                createdAtMs = i * 10_000L
            )
        }

        // Max 30s window out of 60s total -> must evict first 3 segments (30s left)
        val evictedByDur = HlsTimeShiftManager.computeEvictions(
            segments = segments,
            maxWindowSeconds = 30.0,
            maxCacheBytes = 100_000_000L,
            availableDiskBytes = 500_000_000L
        )
        assertEquals(3, evictedByDur.size)
        assertEquals(listOf("seg_1", "seg_2", "seg_3"), evictedByDur.map { it.segmentKey })

        // Disk floor violation (< 150 MB free) triggers aggressive eviction
        val evictedLowDisk = HlsTimeShiftManager.computeEvictions(
            segments = segments,
            maxWindowSeconds = 300.0,
            maxCacheBytes = 200_000_000L,
            availableDiskBytes = 100_000_000L
        )
        assertTrue(evictedLowDisk.isNotEmpty())
    }

    @Test
    fun `timeshift startSession proxies clear url when enabled and clearBuffer cleans disk cache`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val mgr = HlsTimeShiftManager(context)
        try {
            val direct = mgr.startSession("https://cdn.example.com/live.m3u8", windowSeconds = 0)
            assertEquals("https://cdn.example.com/live.m3u8", direct)

            val proxied = mgr.startSession("https://cdn.example.com/live.m3u8", windowSeconds = 300)
            assertTrue(proxied.startsWith("http://127.0.0.1:"))
            assertTrue(proxied.contains("/manifest?url="))

            mgr.clearBuffer()
            assertEquals(0L, mgr.currentCacheBytes())
        } finally {
            mgr.shutdown()
        }
    }

    @Test
    fun `seek bounds clamp vod and dvr at edges while disabling live-only seek`() {
        // LIVE_ONLY rejects seek
        assertNull(
            PlayAllPlaybackController.computeClampedSeekTarget(
                currentPosMs = 20_000L,
                deltaMs = -10_000L,
                maxBoundaryMs = 20_000L,
                allowLiveSeek = false,
                isLive = true
            )
        )

        // DVR / TimeShift live stream cannot overshoot past live edge
        val edgeClamped = PlayAllPlaybackController.computeClampedSeekTarget(
            currentPosMs = 55_000L,
            deltaMs = 15_000L,
            maxBoundaryMs = 60_000L,
            allowLiveSeek = true,
            isLive = true
        )
        assertEquals(60_000L, edgeClamped)

        // Local video rewind clamps cleanly at 0ms
        val floorClamped = PlayAllPlaybackController.computeClampedSeekTarget(
            currentPosMs = 4_000L,
            deltaMs = -10_000L,
            maxBoundaryMs = 120_000L,
            allowLiveSeek = true,
            isLive = false
        )
        assertEquals(0L, floorClamped)

        // Burst double-tap coalescing (-10 -> -20 -> -30)
        val first = PlayAllPlaybackController.accumulateSeekHud(0, -10)
        val second = PlayAllPlaybackController.accumulateSeekHud(first, -10)
        assertEquals(-20, second)
    }
}
