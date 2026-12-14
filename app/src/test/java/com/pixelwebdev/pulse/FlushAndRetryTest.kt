package com.pixelwebdev.pulse

import com.pixelwebdev.pulse.domain.ConnectGeneration
import com.pixelwebdev.pulse.domain.ReconnectPolicy
import com.pixelwebdev.pulse.domain.RequeueingBuffer
import com.pixelwebdev.pulse.domain.SerialRunner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class FlushAndRetryTest {
    private data class Row(val second: Long, val bpm: Int)

    private fun buffer() = RequeueingBuffer<Row, Long> { it.second }

    @Test
    fun successfulFlushWritesEverythingOnceAndEmptiesTheQueue() = runBlocking {
        val buffer = buffer()
        buffer.add(Row(1, 60)); buffer.add(Row(2, 61))
        val written = mutableListOf<List<Row>>()
        assertTrue(buffer.flush { written += it })
        assertEquals(listOf(listOf(Row(1, 60), Row(2, 61))), written)
        assertEquals(0, buffer.size())
        assertTrue(buffer.flush { written += it })
        assertEquals(1, written.size)
    }

    @Test
    fun failedWriteKeepsTheBatchAndTheNextFlushRetriesIt() = runBlocking {
        val buffer = buffer()
        buffer.add(Row(1, 60)); buffer.add(Row(2, 61))
        assertFalse(buffer.flush { throw IllegalStateException("disk full") })
        assertEquals(2, buffer.size())
        val written = mutableListOf<Row>()
        assertTrue(buffer.flush { written += it })
        assertEquals(listOf(Row(1, 60), Row(2, 61)), written)
        assertEquals(0, buffer.size())
    }

    @Test
    fun rowsAddedDuringAFailedWriteStayBehindTheRetriedBatch() = runBlocking {
        val buffer = buffer()
        buffer.add(Row(1, 60))
        buffer.flush {
            buffer.add(Row(2, 61))
            throw IllegalStateException("locked")
        }
        val written = mutableListOf<Row>()
        buffer.flush { written += it }
        assertEquals(listOf(Row(1, 60), Row(2, 61)), written)
    }

    @Test
    fun aRowWithAQueuedKeyIsNotAddedTwice() = runBlocking {
        val buffer = buffer()
        assertTrue(buffer.add(Row(5, 70)))
        assertFalse(buffer.add(Row(5, 71)))
        assertEquals(1, buffer.size())
    }

    @Test
    fun retriedRowsDoNotDuplicateRowsQueuedUnderTheSameKey() = runBlocking {
        val buffer = buffer()
        buffer.add(Row(1, 60))
        buffer.flush {
            // Same second queued again while the write was failing.
            buffer.add(Row(1, 99))
            throw IllegalStateException("locked")
        }
        assertEquals(1, buffer.size())
        assertEquals(1, buffer.count { it.second == 1L })
    }

    @Test
    fun theFlushLoopKeepsRunningAfterAFailure() = runBlocking {
        // The loop in WorkoutRecorder calls flush() and ignores a false result.
        val buffer = buffer()
        buffer.add(Row(1, 60))
        var attempts = 0
        val written = mutableListOf<Row>()
        repeat(3) {
            buffer.flush {
                attempts += 1
                if (attempts < 3) throw IllegalStateException("busy")
                written += it
            }
        }
        assertEquals(3, attempts)
        assertEquals(listOf(Row(1, 60)), written)
    }

    @Test
    fun aStaleRetryIsDroppedAfterANewConnectOrDisconnect() {
        val generation = ConnectGeneration()
        val scheduled = generation.current
        assertTrue(generation.isCurrent(scheduled))
        generation.bump() // connect() or disconnect()
        assertFalse(generation.isCurrent(scheduled))
    }

    @Test
    fun aRetryScheduledAfterTheLastBumpStillRuns() {
        val generation = ConnectGeneration()
        generation.bump()
        val scheduled = generation.current
        assertTrue(generation.isCurrent(scheduled))
    }

    @Test
    fun aLinkThatConnectedInTheMeantimeInvalidatesOlderRetries() {
        val generation = ConnectGeneration()
        val retryA = generation.current
        generation.bump() // connectOnThread for another attempt
        val retryB = generation.current
        generation.bump() // connected
        assertFalse(generation.isCurrent(retryA))
        assertFalse(generation.isCurrent(retryB))
    }

    @Test
    fun syncsNeverOverlap() = runBlocking {
        val runner = SerialRunner()
        val running = AtomicInteger(0)
        val maxSeen = AtomicInteger(0)
        val results = (1..6).map { id ->
            async {
                runner.run {
                    val now = running.incrementAndGet()
                    maxSeen.updateAndGet { maxOf(it, now) }
                    delay(20)
                    running.decrementAndGet()
                    id
                }
            }
        }.awaitAll()
        assertEquals(1, maxSeen.get())
        assertEquals((1..6).toList(), results.sorted())
    }

    @Test
    fun aSecondSyncWaitsForTheFirstAndStillRunsAfterAFailure() = runBlocking {
        val runner = SerialRunner()
        val gate = CompletableDeferred<Unit>()
        val order = mutableListOf<String>()
        val first = async {
            runCatching {
                runner.run {
                    order += "first-start"
                    gate.await()
                    order += "first-fail"
                    throw IllegalStateException("network")
                }
            }
        }
        delay(30)
        val second = async { runner.run { order += "second"; "done" } }
        delay(30)
        assertEquals(listOf("first-start"), order)
        gate.complete(Unit)
        first.await()
        assertEquals("done", second.await())
        assertEquals(listOf("first-start", "first-fail", "second"), order)
    }

    @Test
    fun bluetoothComingBackDoesNotReopenTheStrapAfterAUserStopOrWithAutoReconnectOff() {
        assertTrue(ReconnectPolicy.mayAutoReconnect(false, true, "AA:BB", true))
        assertFalse(ReconnectPolicy.mayAutoReconnect(true, true, "AA:BB", true))
        assertFalse(ReconnectPolicy.mayAutoReconnect(false, false, "AA:BB", true))
        assertFalse(ReconnectPolicy.mayAutoReconnect(false, true, null, true))
        assertFalse(ReconnectPolicy.mayAutoReconnect(false, true, "AA:BB", false))
    }

    @Test
    fun exportsSeeBufferedRowsWhenFlushRunsFirst() = runBlocking {
        // CsvExporter, NasSync and DriveSync call their flush hook before reading.
        val buffer = buffer()
        val database = mutableListOf<Row>()
        buffer.add(Row(10, 62)); buffer.add(Row(11, 63))
        val export = suspend {
            buffer.flush { database += it }
            database.toList()
        }
        assertEquals(listOf(Row(10, 62), Row(11, 63)), export())
    }
}
