package com.qgming.zlib.core.data.domain

import com.qgming.zlib.core.network.DomainPolicy
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory download health & throughput tracker per mirror host.
 *
 * Complements `/eapi/info/domains` probe latency: a mirror that answers small JSON probes quickly
 * may still deliver slow or blocked book downloads (e.g. congested reverse proxy or DiamWall on
 * `/eapi/book/.../file`). Cleared automatically on network changes and never persisted to disk.
 */
@Singleton
class MirrorDownloadHealth internal constructor(
    private val clock: () -> Long,
) {
    @Inject
    constructor() : this(System::currentTimeMillis)

    private data class Record(
        val ewmaBytesPerSecond: Long? = null,
        val throughputUpdatedAtMs: Long = 0L,
        val slowStrikes: Int = 0,
        val failureStrikes: Int = 0,
        val penaltyUntilMs: Long = 0L,
        val blocked: Boolean = false,
    )

    private val records = ConcurrentHashMap<String, Record>()

    fun recordSuccess(host: String?, bytesPerSecond: Long?) {
        val key = normalize(host) ?: return
        val now = clock()
        records.compute(key) { _, existing ->
            val currentEwma = existing
                ?.takeIf { now - it.throughputUpdatedAtMs <= THROUGHPUT_TTL_MS }
                ?.ewmaBytesPerSecond
            val nextEwma = when {
                bytesPerSecond == null || bytesPerSecond <= 0L -> currentEwma
                currentEwma == null -> bytesPerSecond
                else -> (currentEwma * 6 + bytesPerSecond * 4) / 10
            }
            Record(
                ewmaBytesPerSecond = nextEwma,
                throughputUpdatedAtMs = if (nextEwma != null) now else 0L,
                slowStrikes = 0,
                failureStrikes = 0,
                penaltyUntilMs = 0L,
                blocked = false,
            )
        }
    }

    fun recordSlowTransfer(host: String?, bytesPerSecond: Long?) {
        val key = normalize(host) ?: return
        val now = clock()
        records.compute(key) { _, existing ->
            val active = existing?.takeIf { now < it.penaltyUntilMs }
            val nextStrikes = ((active?.slowStrikes ?: 0) + 1).coerceAtMost(MAX_STRIKES)
            val measured = bytesPerSecond?.coerceAtLeast(0L)
            Record(
                ewmaBytesPerSecond = measured ?: existing?.ewmaBytesPerSecond,
                throughputUpdatedAtMs = if (measured != null) now else (existing?.throughputUpdatedAtMs ?: 0L),
                slowStrikes = nextStrikes,
                failureStrikes = active?.failureStrikes ?: 0,
                penaltyUntilMs = now + PENALTY_TTL_MS,
                blocked = active?.blocked ?: false,
            )
        }
    }

    fun recordDownloadFailure(host: String?, blocked: Boolean) {
        val key = normalize(host) ?: return
        val now = clock()
        records.compute(key) { _, existing ->
            val active = existing?.takeIf { now < it.penaltyUntilMs }
            val nextStrikes = ((active?.failureStrikes ?: 0) + 1).coerceAtMost(MAX_STRIKES)
            Record(
                ewmaBytesPerSecond = existing?.ewmaBytesPerSecond,
                throughputUpdatedAtMs = existing?.throughputUpdatedAtMs ?: 0L,
                slowStrikes = active?.slowStrikes ?: 0,
                failureStrikes = nextStrikes,
                penaltyUntilMs = now + PENALTY_TTL_MS,
                blocked = blocked || (active?.blocked == true),
            )
        }
    }

    fun isPenalized(host: String): Boolean {
        val key = normalize(host) ?: return false
        val record = records[key] ?: return false
        return clock() < record.penaltyUntilMs && (record.slowStrikes > 0 || record.failureStrikes > 0 || record.blocked)
    }

    /**
     * Adjusts a measured probe RTT using observed download health so auto-selection prefers hosts
     * proven to download reliably and quickly, while avoiding recently slow or blocked mirrors.
     * Hosts with no download history keep their raw [measuredLatencyMs] unchanged.
     */
    fun effectiveLatencyMs(host: String, measuredLatencyMs: Long?): Long? {
        if (measuredLatencyMs == null) return null
        val key = normalize(host) ?: return measuredLatencyMs
        val record = records[key] ?: return measuredLatencyMs
        val now = clock()

        if (now < record.penaltyUntilMs && (record.slowStrikes > 0 || record.failureStrikes > 0 || record.blocked)) {
            val penalty = record.slowStrikes * SLOW_PENALTY_MS +
                record.failureStrikes * FAILURE_PENALTY_MS +
                if (record.blocked) BLOCKED_PENALTY_MS else 0L
            return measuredLatencyMs + penalty
        }

        val ewma = record.ewmaBytesPerSecond
        if (ewma != null && now - record.throughputUpdatedAtMs <= THROUGHPUT_TTL_MS) {
            return when {
                ewma >= FAST_BYTES_PER_SEC -> (measuredLatencyMs - FAST_BONUS_MS).coerceAtLeast(1L)
                ewma >= MEDIUM_BYTES_PER_SEC -> (measuredLatencyMs - MEDIUM_BONUS_MS).coerceAtLeast(1L)
                ewma < SLOW_BYTES_PER_SEC -> measuredLatencyMs + LOW_THROUGHPUT_PENALTY_MS
                else -> measuredLatencyMs
            }
        }
        return measuredLatencyMs
    }

    fun clear() {
        records.clear()
    }

    private fun normalize(host: String?): String? = DomainPolicy.normalizeHostInput(host)

    internal companion object {
        const val PENALTY_TTL_MS = 15L * 60_000L
        const val THROUGHPUT_TTL_MS = 30L * 60_000L
        const val FAST_BYTES_PER_SEC = 512L * 1024L
        const val MEDIUM_BYTES_PER_SEC = 128L * 1024L
        const val SLOW_BYTES_PER_SEC = 48L * 1024L
        const val FAST_BONUS_MS = 150L
        const val MEDIUM_BONUS_MS = 50L
        const val LOW_THROUGHPUT_PENALTY_MS = 2_000L
        const val SLOW_PENALTY_MS = 10_000L
        const val FAILURE_PENALTY_MS = 20_000L
        const val BLOCKED_PENALTY_MS = 30_000L
        private const val MAX_STRIKES = 5
    }
}
