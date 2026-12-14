package com.pixelwebdev.pulse.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Rows waiting to be written to the database. [flush] takes the whole batch out,
 * hands it to [write], and on any failure puts it back at the front of the queue
 * so the next flush retries it. Rows that arrived meanwhile stay behind the retried
 * batch, and a row whose key is already queued is not added twice.
 */
class RequeueingBuffer<T, K>(private val keyOf: (T) -> K) {
    private val mutex = Mutex()
    private val pending = ArrayList<T>()

    /** Queues [item] unless one with the same key is already waiting. */
    suspend fun add(item: T): Boolean = mutex.withLock {
        val key = keyOf(item)
        if (pending.any { keyOf(it) == key }) {
            false
        } else {
            pending += item
            true
        }
    }

    suspend fun size(): Int = mutex.withLock { pending.size }

    suspend fun count(predicate: (T) -> Boolean): Int = mutex.withLock { pending.count(predicate) }

    suspend fun snapshot(): List<T> = mutex.withLock { pending.toList() }

    suspend fun clear() = mutex.withLock { pending.clear() }

    /**
     * @return true when the queue was empty or the batch was written, false when the
     * write failed and the batch was put back. Cancellation is not swallowed, but the
     * batch is still put back first.
     */
    suspend fun flush(write: suspend (List<T>) -> Unit): Boolean {
        val batch = mutex.withLock {
            if (pending.isEmpty()) return true
            pending.toList().also { pending.clear() }
        }
        try {
            write(batch)
            return true
        } catch (error: Throwable) {
            requeue(batch)
            if (error is CancellationException) throw error
            return false
        }
    }

    private suspend fun requeue(batch: List<T>) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            mutex.withLock {
                val kept = pending.map(keyOf).toSet()
                pending.addAll(0, batch.filter { keyOf(it) !in kept })
            }
        }
    }
}
