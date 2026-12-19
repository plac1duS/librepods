package me.kavishdevar.librepods.services

import kotlinx.coroutines.CompletableDeferred

/** One switch-on request. Its readiness signals cannot wake an older or newer request. */
internal class HeartRateProbeSession {
    val connected = CompletableDeferred<Unit>()
    val controlAcquired = CompletableDeferred<Unit>()

    // Sampling and retry transitions are serialized by AirPodsService's heartRateProbeLock.
    private var samplingStartedAt: Long? = null
    private var warmupRemaining = 0
    private var consecutiveFailures = 0
    var lastSampleAt: Long? = null
        private set

    fun beginSampling(now: Long) {
        samplingStartedAt = now
        warmupRemaining = 3
        lastSampleAt = null
    }

    /** Only a publishable reading after warmup restores the retry budget. */
    fun acceptSample(now: Long): Boolean {
        if (samplingStartedAt == null) return false
        lastSampleAt = now
        if (warmupRemaining > 0) {
            warmupRemaining--
            return false
        }
        consecutiveFailures = 0
        return true
    }

    enum class Timeout { FIRST_SAMPLE, STALLED }

    fun timeout(now: Long): Timeout? {
        val start = samplingStartedAt ?: return null
        val last = lastSampleAt
        return when {
            last == null && now - start >= 10_000L -> Timeout.FIRST_SAMPLE
            last != null && now - last >= 6_000L -> Timeout.STALLED
            else -> null
        }
    }

    /** Ignore in-flight readings while discovery or another start sequence is pending. */
    fun endAttempt(): Long? {
        samplingStartedAt = null
        lastSampleAt = null
        return RETRY_BACKOFF_MILLIS.getOrNull(consecutiveFailures++)
    }

    private companion object {
        val RETRY_BACKOFF_MILLIS = longArrayOf(500L, 1_000L, 2_000L)
    }
}
