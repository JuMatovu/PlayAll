package com.example.playback

import android.content.Context
import android.os.StatFs
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure buffered segment metadata tracked by the rolling HLS TimeShift ring.
 */
data class BufferedHlsSegment(
    val segmentKey: String,
    val remoteUrl: String,
    val extInfLine: String,
    val durationSec: Double,
    val mediaSequence: Long,
    val localFile: File?,
    val sizeBytes: Long,
    val createdAtMs: Long
)

enum class LiveCapabilityMode {
    PROVIDER_DVR,
    LOCAL_TIMESHIFT,
    LIVE_ONLY
}

/**
 * Opt-in, app-private rolling HLS TimeShift manager for clear (unprotected) live HLS streams.
 *
 * - Runs a local loopback HTTP proxy (`127.0.0.1:<ephemeral>`) so ExoPlayer fetches playlists &
 *   segments through a single HTTP pass (never double-downloading segments).
 * - Immediately bypasses caching and downgrades to LIVE_ONLY when `#EXT-X-KEY` (with METHOD != NONE),
 *   `#EXT-X-SESSION-KEY`, or DRM tags are detected.
 * - Bounds segments by configured duration window (`maxWindowSeconds`), max cache byte budget,
 *   and minimum free disk space (`MIN_FREE_DISK_BYTES` via StatFs).
 * - Purges temporary segments automatically on channel switch, clear, or service destroy.
 */
class HlsTimeShiftManager(
    context: Context,
    private val okHttpClient: OkHttpClient = defaultClient()
) {
    companion object {
        private const val TAG = "HlsTimeShiftManager"
        const val MIN_FREE_DISK_BYTES = 150L * 1024L * 1024L
        const val MAX_CACHE_BYTES_HARD = 256L * 1024L * 1024L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        /**
         * Returns true if an HLS playlist declares encryption (`METHOD != NONE`) or DRM signaling.
         */
        fun isPlaylistEncryptedOrDrm(manifestText: String): Boolean {
            manifestText.lineSequence().forEach { raw ->
                val line = raw.trim()
                if (line.startsWith("#EXT-X-KEY", ignoreCase = true) ||
                    line.startsWith("#EXT-X-SESSION-KEY", ignoreCase = true)
                ) {
                    val upper = line.uppercase(Locale.ROOT)
                    if (!upper.contains("METHOD=NONE")) {
                        return true
                    }
                }
                if (line.contains("SAMPLE-AES", ignoreCase = true) ||
                    line.contains("KEYFORMAT=", ignoreCase = true) && !line.contains("METHOD=NONE", ignoreCase = true)
                ) {
                    return true
                }
            }
            return false
        }

        /**
         * Pure eviction helper returning segments to remove to satisfy duration, byte cap, and disk floor.
         */
        fun computeEvictions(
            segments: List<BufferedHlsSegment>,
            maxWindowSeconds: Double,
            maxCacheBytes: Long,
            availableDiskBytes: Long,
            minFreeDiskBytes: Long = MIN_FREE_DISK_BYTES
        ): List<BufferedHlsSegment> {
            if (segments.isEmpty()) return emptyList()
            val toEvict = ArrayList<BufferedHlsSegment>()
            var totalDuration = segments.sumOf { it.durationSec }
            var totalBytes = segments.sumOf { it.sizeBytes }
            var freeBytes = availableDiskBytes

            for (seg in segments) {
                val mustKeepOne = (segments.size - toEvict.size) <= 2
                if (mustKeepOne && freeBytes >= minFreeDiskBytes) break
                val overDuration = maxWindowSeconds > 0.0 && totalDuration > maxWindowSeconds
                val overBytes = maxCacheBytes > 0L && totalBytes > maxCacheBytes
                val lowDisk = freeBytes < minFreeDiskBytes
                if (overDuration || overBytes || lowDisk) {
                    toEvict.add(seg)
                    totalDuration -= seg.durationSec
                    totalBytes -= seg.sizeBytes
                    freeBytes += seg.sizeBytes
                } else {
                    break
                }
            }
            return toEvict
        }

        fun resolveUrl(baseUrl: String, relativeOrAbs: String): String {
            val trimmed = relativeOrAbs.trim()
            if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) return trimmed
            return runCatching {
                java.net.URL(java.net.URL(baseUrl), trimmed).toString()
            }.getOrDefault(trimmed)
        }
    }

    private val cacheRoot = File(context.cacheDir, "playall_timeshift").apply { mkdirs() }
    private val executor = Executors.newCachedThreadPool()
    private val isRunning = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var proxyPort: Int = 0

    @Volatile
    var configuredWindowSeconds: Int = 0
        set(value) {
            field = value.coerceIn(0, 3600)
            if (field == 0) clearBuffer()
        }

    @Volatile
    var onEncryptionDetected: ((String) -> Unit)? = null

    @Volatile
    var onBufferLowSpace: ((String) -> Unit)? = null

    @Volatile
    private var activeSessionId: String = ""

    @Volatile
    private var activeUserAgent: String? = null

    @Volatile
    private var activeReferer: String? = null

    @Volatile
    private var encryptedBypassed: Boolean = false

    private val segmentsLock = Any()
    private val segmentOrder = ArrayList<BufferedHlsSegment>()
    private val segmentByKey = ConcurrentHashMap<String, BufferedHlsSegment>()
    private val seqCounter = AtomicLong(1L)
    private val segIdCounter = AtomicInteger(1)

    fun startSession(
        originalUrl: String,
        windowSeconds: Int,
        userAgent: String? = null,
        httpReferrer: String? = null
    ): String {
        configuredWindowSeconds = windowSeconds
        if (windowSeconds <= 0) {
            clearBuffer()
            return originalUrl
        }
        clearBuffer()
        activeSessionId = System.currentTimeMillis().toString()
        activeUserAgent = userAgent
        activeReferer = httpReferrer
        encryptedBypassed = false
        ensureServerStarted()
        if (proxyPort <= 0) return originalUrl
        val encoded = URLEncoder.encode(originalUrl, "UTF-8")
        return "http://127.0.0.1:$proxyPort/manifest?url=$encoded&sid=$activeSessionId"
    }

    fun isActiveAndBuffered(): Boolean =
        configuredWindowSeconds > 0 && !encryptedBypassed && segmentOrder.isNotEmpty()

    fun currentBufferedSeconds(): Double = synchronized(segmentsLock) {
        segmentOrder.sumOf { it.durationSec }
    }

    fun currentCacheBytes(): Long = synchronized(segmentsLock) {
        segmentOrder.sumOf { it.sizeBytes }
    }

    fun clearBuffer() {
        synchronized(segmentsLock) {
            segmentOrder.forEach { runCatching { it.localFile?.delete() } }
            segmentOrder.clear()
            segmentByKey.clear()
        }
        runCatching {
            cacheRoot.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    fun shutdown() {
        isRunning.set(false)
        clearBuffer()
        runCatching { serverSocket?.close() }
        serverSocket = null
        proxyPort = 0
        runCatching { executor.shutdownNow() }
    }

    private fun ensureServerStarted() {
        if (isRunning.get() && serverSocket?.isClosed == false && proxyPort > 0) return
        synchronized(this) {
            if (isRunning.get() && serverSocket?.isClosed == false && proxyPort > 0) return
            runCatching {
                val ss = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
                serverSocket = ss
                proxyPort = ss.localPort
                isRunning.set(true)
                executor.execute { acceptLoop(ss) }
            }.onFailure {
                Log.w(TAG, "Unable to start local TimeShift loopback proxy: ${it.message}")
            }
        }
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (isRunning.get() && !ss.isClosed) {
            runCatching {
                val client = ss.accept()
                executor.execute { handleClient(client) }
            }.onFailure {
                if (isRunning.get()) Log.d(TAG, "Proxy accept ended: ${it.message}")
            }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 20_000
            val input = BufferedInputStream(sock.getInputStream())
            val output = BufferedOutputStream(sock.getOutputStream())
            val requestLine = readAsciiLine(input) ?: return
            // Consume remaining HTTP headers
            while (true) {
                val h = readAsciiLine(input)
                if (h.isNullOrEmpty()) break
            }

            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val pathAndQuery = parts[1]
            when {
                pathAndQuery.startsWith("/manifest") -> {
                    val targetUrl = extractQueryParam(pathAndQuery, "url")
                    if (targetUrl.isNullOrBlank()) {
                        writeHttpError(output, 400, "Missing url")
                    } else {
                        serveManifest(targetUrl, output)
                    }
                }
                pathAndQuery.startsWith("/segment") -> {
                    val key = extractQueryParam(pathAndQuery, "key")
                    val seg = key?.let { segmentByKey[it] }
                    if (seg == null) {
                        writeHttpError(output, 404, "Segment expired")
                    } else {
                        serveSegment(seg, output)
                    }
                }
                else -> writeHttpError(output, 404, "Not found")
            }
        }
    }

    private fun serveManifest(targetUrl: String, output: BufferedOutputStream) {
        val req = buildUpstreamRequest(targetUrl)
        val resp = runCatching { okHttpClient.newCall(req).execute() }.getOrNull()
        if (resp == null || !resp.isSuccessful) {
            resp?.close()
            writeHttpError(output, resp?.code ?: 502, "Upstream manifest error")
            return
        }

        val finalUrl = resp.request.url.toString()
        val bodyText = resp.use { it.body?.string().orEmpty() }
        if (bodyText.isBlank()) {
            writeHttpError(output, 502, "Empty playlist")
            return
        }

        // Security check: encrypted / DRM playlists bypass TimeShift immediately
        if (isPlaylistEncryptedOrDrm(bodyText)) {
            if (!encryptedBypassed) {
                encryptedBypassed = true
                clearBuffer()
                onEncryptionDetected?.invoke("Encrypted stream • Live only")
            }
            val rawRewritten = rewritePassthroughManifest(finalUrl, bodyText)
            writeHttpResponse(output, 200, "application/vnd.apple.mpegurl", rawRewritten.toByteArray(Charsets.UTF_8))
            return
        }

        // Master playlist: rewrite variant URIs back through /manifest
        if (bodyText.contains("#EXT-X-STREAM-INF", ignoreCase = true) ||
            bodyText.contains("#EXT-X-MEDIA:", ignoreCase = true)
        ) {
            val rewrittenMaster = rewriteMasterPlaylist(finalUrl, bodyText)
            writeHttpResponse(output, 200, "application/vnd.apple.mpegurl", rewrittenMaster.toByteArray(Charsets.UTF_8))
            return
        }

        // Clear media playlist: maintain rolling DVR cache window
        if (configuredWindowSeconds <= 0 || encryptedBypassed) {
            val passthrough = rewritePassthroughManifest(finalUrl, bodyText)
            writeHttpResponse(output, 200, "application/vnd.apple.mpegurl", passthrough.toByteArray(Charsets.UTF_8))
            return
        }

        val rewrittenMedia = updateRollingWindowAndBuildManifest(finalUrl, bodyText)
        writeHttpResponse(output, 200, "application/vnd.apple.mpegurl", rewrittenMedia.toByteArray(Charsets.UTF_8))
    }

    private fun rewriteMasterPlaylist(baseUrl: String, raw: String): String {
        val out = StringBuilder()
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                out.append('\n')
            } else if (trimmed.startsWith("#EXT-X-MEDIA", ignoreCase = true) && trimmed.contains("URI=\"")) {
                val uriMatch = Regex("""URI="([^"]+)"""").find(trimmed)
                if (uriMatch != null) {
                    val abs = resolveUrl(baseUrl, uriMatch.groupValues[1])
                    val proxied = "http://127.0.0.1:$proxyPort/manifest?url=${URLEncoder.encode(abs, "UTF-8")}&sid=$activeSessionId"
                    out.append(trimmed.replace(uriMatch.value, """URI="$proxied"""")).append('\n')
                } else {
                    out.append(line).append('\n')
                }
            } else if (trimmed.startsWith("#")) {
                out.append(line).append('\n')
            } else {
                val abs = resolveUrl(baseUrl, trimmed)
                out.append("http://127.0.0.1:$proxyPort/manifest?url=${URLEncoder.encode(abs, "UTF-8")}&sid=$activeSessionId\n")
            }
        }
        return out.toString()
    }

    private fun rewritePassthroughManifest(baseUrl: String, raw: String): String {
        val out = StringBuilder()
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                out.append(line).append('\n')
            } else {
                out.append(resolveUrl(baseUrl, trimmed)).append('\n')
            }
        }
        return out.toString()
    }

    private fun updateRollingWindowAndBuildManifest(baseUrl: String, raw: String): String {
        var targetDuration = 6
        var upstreamMediaSeq = 0L
        var pendingExtInfLine = "#EXTINF:6.0,"
        var pendingDuration = 6.0
        val parsedSegments = ArrayList<BufferedHlsSegment>()

        raw.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("#EXT-X-TARGETDURATION:", ignoreCase = true) -> {
                    targetDuration = line.substringAfter(":").trim().toIntOrNull()?.coerceAtLeast(1) ?: 6
                }
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                    upstreamMediaSeq = line.substringAfter(":").trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    pendingExtInfLine = line
                    val durStr = line.substringAfter(":").substringBefore(",").trim()
                    pendingDuration = durStr.toDoubleOrNull()?.coerceAtLeast(0.5) ?: 6.0
                }
                line.startsWith("#") || line.isEmpty() -> Unit
                else -> {
                    val absUrl = resolveUrl(baseUrl, line)
                    val idx = parsedSegments.size
                    val existing = synchronized(segmentsLock) {
                        segmentOrder.firstOrNull { it.remoteUrl == absUrl }
                    }
                    if (existing != null) {
                        parsedSegments.add(existing)
                    } else {
                        val key = "seg_${segIdCounter.getAndIncrement()}"
                        parsedSegments.add(
                            BufferedHlsSegment(
                                segmentKey = key,
                                remoteUrl = absUrl,
                                extInfLine = pendingExtInfLine,
                                durationSec = pendingDuration,
                                mediaSequence = upstreamMediaSeq + idx,
                                localFile = null,
                                sizeBytes = 0L,
                                createdAtMs = System.currentTimeMillis()
                            )
                        )
                    }
                }
            }
        }

        val currentWindowList: List<BufferedHlsSegment>
        val firstMediaSeq: Long
        synchronized(segmentsLock) {
            parsedSegments.forEach { seg ->
                if (segmentOrder.none { it.remoteUrl == seg.remoteUrl }) {
                    val assignedSeq = if (segmentOrder.isEmpty()) seg.mediaSequence else (segmentOrder.last().mediaSequence + 1L)
                    val registered = seg.copy(mediaSequence = assignedSeq)
                    segmentOrder.add(registered)
                    segmentByKey[registered.segmentKey] = registered
                }
            }
            evictLockedIfNeeded()
            currentWindowList = segmentOrder.toList()
            firstMediaSeq = currentWindowList.firstOrNull()?.mediaSequence ?: seqCounter.get()
        }

        val out = StringBuilder()
        out.append("#EXTM3U\n")
        out.append("#EXT-X-VERSION:3\n")
        out.append("#EXT-X-TARGETDURATION:$targetDuration\n")
        out.append("#EXT-X-MEDIA-SEQUENCE:$firstMediaSeq\n")
        for (seg in currentWindowList) {
            out.append(seg.extInfLine).append('\n')
            out.append("http://127.0.0.1:$proxyPort/segment?key=${seg.segmentKey}\n")
        }
        return out.toString()
    }

    private fun serveSegment(seg: BufferedHlsSegment, output: BufferedOutputStream) {
        val cached = seg.localFile
        if (cached != null && cached.exists() && cached.length() > 0L) {
            val bytes = cached.readBytes()
            writeHttpResponse(output, 200, guessSegmentMime(seg.remoteUrl), bytes)
            return
        }

        // Single upstream fetch: stream to ExoPlayer AND tee into bounded local cache file
        val req = buildUpstreamRequest(seg.remoteUrl)
        val resp = runCatching { okHttpClient.newCall(req).execute() }.getOrNull()
        if (resp == null || !resp.isSuccessful) {
            resp?.close()
            writeHttpError(output, resp?.code ?: 502, "Segment upstream error")
            return
        }

        val bytes = resp.use { it.body?.bytes() ?: ByteArray(0) }
        if (bytes.isEmpty()) {
            writeHttpError(output, 502, "Empty segment")
            return
        }

        // Persist segment to rolling ring if disk budget allows
        val availableBytes = runCatching { StatFs(cacheRoot.absolutePath).availableBytes }.getOrDefault(0L)
        if (availableBytes >= MIN_FREE_DISK_BYTES && configuredWindowSeconds > 0 && !encryptedBypassed) {
            runCatching {
                cacheRoot.mkdirs()
                val file = File(cacheRoot, "${seg.segmentKey}.seg")
                file.writeBytes(bytes)
                synchronized(segmentsLock) {
                    val idx = segmentOrder.indexOfFirst { it.segmentKey == seg.segmentKey }
                    if (idx >= 0) {
                        val updated = segmentOrder[idx].copy(localFile = file, sizeBytes = file.length())
                        segmentOrder[idx] = updated
                        segmentByKey[updated.segmentKey] = updated
                    } else {
                        file.delete()
                    }
                    evictLockedIfNeeded()
                }
            }
        } else if (availableBytes in 1L until MIN_FREE_DISK_BYTES) {
            onBufferLowSpace?.invoke("Low storage space — TimeShift paused")
        }

        val mime = resp.header("Content-Type") ?: guessSegmentMime(seg.remoteUrl)
        writeHttpResponse(output, 200, mime, bytes)
    }

    private fun evictLockedIfNeeded() {
        val available = runCatching { StatFs(cacheRoot.absolutePath).availableBytes }.getOrDefault(MIN_FREE_DISK_BYTES * 2L)
        val budgetBytes = (configuredWindowSeconds.toLong() * 512L * 1024L)
            .coerceIn(24L * 1024L * 1024L, MAX_CACHE_BYTES_HARD)
        val evicted = computeEvictions(
            segments = segmentOrder,
            maxWindowSeconds = configuredWindowSeconds.toDouble(),
            maxCacheBytes = budgetBytes,
            availableDiskBytes = available
        )
        if (evicted.isNotEmpty()) {
            val keys = evicted.map { it.segmentKey }.toSet()
            evicted.forEach { runCatching { it.localFile?.delete() } }
            segmentOrder.removeAll { it.segmentKey in keys }
            keys.forEach { segmentByKey.remove(it) }
        }
    }

    private fun buildUpstreamRequest(url: String): Request {
        val b = Request.Builder()
            .url(url)
            .header("User-Agent", activeUserAgent ?: "PlayAll-Android/1.0")
        activeReferer?.takeIf { it.isNotBlank() }?.let { b.header("Referer", it) }
        return b.build()
    }

    private fun guessSegmentMime(url: String): String {
        val lower = url.lowercase(Locale.ROOT)
        return when {
            lower.contains(".m4s") || lower.contains(".mp4") -> "video/iso.segment"
            lower.contains(".aac") -> "audio/aac"
            else -> "video/mp2t"
        }
    }

    private fun writeHttpResponse(out: BufferedOutputStream, status: Int, contentType: String, body: ByteArray) {
        val header = "HTTP/1.1 $status OK\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(body)
        out.flush()
    }

    private fun writeHttpError(out: BufferedOutputStream, status: Int, msg: String) {
        val body = msg.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status Error\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(body)
        out.flush()
    }

    private fun readAsciiLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun extractQueryParam(pathAndQuery: String, name: String): String? {
        val qIdx = pathAndQuery.indexOf('?')
        if (qIdx < 0) return null
        val query = pathAndQuery.substring(qIdx + 1)
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0 && pair.substring(0, eq) == name) {
                return URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
            }
        }
        return null
    }
}
