package com.example.campusnav.depth

/** Expiry blocks old positions, but must not hide the reason a match failed. */
fun freshVisualResult(result: DepthResult, frameTimeMs: Long, nowMs: Long): DepthResult {
    if (nowMs >= frameTimeMs && nowMs - frameTimeMs <= 1800) return result
    if (result.pose == null) return result.copy(candidates = emptyList())
    return DepthResult(null, "Pengamatan visual kedaluwarsa.")
}

/** One bounded, rate-limited visual match; invalidated work must never publish. */
class VisualWorkGate(private val intervalMs: Long = 500L) {
    private var running = false
    private var lastStart: Long? = null
    private var generation = 0L

    @Synchronized fun tryStart(nowMs: Long): Long? {
        val last = lastStart
        if (running || (last != null && nowMs >= last && nowMs - last < intervalMs)) return null
        running = true
        lastStart = nowMs
        return generation
    }

    @Synchronized fun invalidate() { generation++ }
    @Synchronized fun isCurrent(token: Long): Boolean = token == generation
    @Synchronized fun finish() { running = false }
}
