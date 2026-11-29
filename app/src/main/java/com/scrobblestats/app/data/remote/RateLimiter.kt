package com.scrobblestats.app.data.remote

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Spaces request starts at least [intervalMs] apart, shared by all callers of one API. */
class RateLimiter(private val intervalMs: Long) {
    private val lock = Mutex()
    private var last = 0L

    suspend fun acquire() = lock.withLock {
        val wait = last + intervalMs - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        last = System.currentTimeMillis()
    }
}
