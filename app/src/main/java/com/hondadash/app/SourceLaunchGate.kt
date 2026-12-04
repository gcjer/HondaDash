package com.hondadash.app

/** Prevent rapid repeated activity launches from restarting the phone's CarLife host. */
internal class SourceLaunchGate(private val intervalMs: Long = 3_000) {
    private var last: Long? = null

    @Synchronized
    fun allow(now: Long): Boolean {
        val previous = last
        if (previous != null && now >= previous && now - previous < intervalMs) return false
        last = now
        return true
    }
}
