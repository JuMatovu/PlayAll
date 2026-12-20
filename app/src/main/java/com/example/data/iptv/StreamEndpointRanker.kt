package com.example.data.iptv

import com.example.data.local.StreamEndpointMetricEntity
import com.example.data.local.StreamSourceEntity
import java.security.MessageDigest

data class RankedStreamEndpoint(
    val stream: StreamSourceEntity,
    val score: Double,
    val isUserPreferred: Boolean,
    val successRate: Double?,
    val measuredBitrateKbps: Int,
    val lastSuccessAt: Long
)

/**
 * Pure weighted endpoint ranker combining:
 * - 35% historical playback success rate
 * - 25% minimal buffering rate
 * - 15% fast startup latency
 * - 15% session stability
 * - 10% measured bitrate / quality hint
 *
 * Respects explicit "Remember this source" preference (`isUserPreferred = true`) at the top.
 */
object StreamEndpointRanker {

    fun urlHash(url: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(M3uParser.normalizeStreamUrl(url).toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(24)
    }

    fun rankEndpoints(
        streams: List<StreamSourceEntity>,
        metricsByUrlHash: Map<String, StreamEndpointMetricEntity>
    ): List<RankedStreamEndpoint> {
        val deduped = LinkedHashMap<String, StreamSourceEntity>()
        streams.forEach { st ->
            val h = urlHash(st.url)
            deduped.putIfAbsent(h, st)
        }

        return deduped.entries.map { (hash, stream) ->
            val metric = metricsByUrlHash[hash]
            val score = computeWeightedScore(stream, metric)
            val totalAttempts = (metric?.successCount ?: 0) + (metric?.failureCount ?: 0)
            val rate = if (totalAttempts > 0) (metric!!.successCount.toDouble() / totalAttempts) else null
            RankedStreamEndpoint(
                stream = stream,
                score = score,
                isUserPreferred = metric?.isUserPreferred ?: false,
                successRate = rate,
                measuredBitrateKbps = metric?.measuredBitrateKbps?.takeIf { it > 0 }
                    ?: (stream.bandwidthHintKbps ?: 0),
                lastSuccessAt = metric?.lastSuccessAt ?: 0L
            )
        }.sortedWith(
            compareByDescending<RankedStreamEndpoint> { it.isUserPreferred }
                .thenByDescending { it.score }
                .thenByDescending { it.stream.url.startsWith("https://", true) }
                .thenBy { it.stream.priority }
        )
    }

    fun computeWeightedScore(
        stream: StreamSourceEntity,
        metric: StreamEndpointMetricEntity?
    ): Double {
        if (metric == null) {
            val qualityScore = ((stream.bandwidthHintKbps ?: 1500) / 4500.0).coerceIn(0.2, 1.0)
            val httpsBonus = if (stream.url.startsWith("https://", true)) 0.05 else 0.0
            // Untouched neutral baseline ~0.72 so proven working endpoints beat untouched or failing ones
            return (0.35 * 0.75) + (0.25 * 0.80) + (0.15 * 0.70) + (0.15 * 0.75) + (0.10 * qualityScore) + httpsBonus
        }

        val total = (metric.successCount + metric.failureCount).coerceAtLeast(1)
        val successRatio = metric.successCount.toDouble() / total.toDouble()
        val bufferPenalty = (metric.totalBufferEvents.toDouble() / (metric.successCount + 2).toDouble()).coerceIn(0.0, 1.0)
        val minimalBuffering = 1.0 - bufferPenalty
        val fastStartup = if (metric.avgStartupMs <= 0L) 0.70 else (1.0 - (metric.avgStartupMs / 8000.0)).coerceIn(0.0, 1.0)
        val stability = metric.stabilityScore.toDouble().coerceIn(0.0, 1.0)
        val bitrateKbps = metric.measuredBitrateKbps.takeIf { it > 0 } ?: (stream.bandwidthHintKbps ?: 1500)
        val quality = (bitrateKbps / 4500.0).coerceIn(0.0, 1.0)

        return (0.35 * successRatio) +
            (0.25 * minimalBuffering) +
            (0.15 * fastStartup) +
            (0.15 * stability) +
            (0.10 * quality)
    }
}
