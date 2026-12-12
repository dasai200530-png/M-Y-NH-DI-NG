package com.tetherlut.app.ai

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CancellableTest {
    @Test fun cancelDisconnectsAndReturnsPromptly() = runBlocking {
        val blocked = CountDownLatch(1)
        val started = CountDownLatch(1)
        val job = async(Dispatchers.Default) {
            cancellableBlocking(onCancel = { blocked.countDown() }) {
                started.countDown()
                // Giả kết nối chặn tới khi bị ngắt, như HttpURLConnection.disconnect().
                if (!blocked.await(30, TimeUnit.SECONDS)) error("not disconnected")
                throw IOException("disconnected")
            }
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        val t0 = System.nanoTime()
        job.cancel()
        var cancelled = false
        try { job.await() } catch (e: CancellationException) { cancelled = true }
        assertTrue(cancelled)
        assertTrue("returned in ${(System.nanoTime() - t0) / 1_000_000} ms", System.nanoTime() - t0 < 5_000_000_000L)
    }

    @Test fun noCancelDoesNotDisconnect() = runBlocking {
        var disconnected = false
        val r = cancellableBlocking(onCancel = { disconnected = true }) { 42 }
        assertTrue(r == 42)
        assertFalse(disconnected)
    }

    @Test fun runTokenOnlyLatestIsCurrent() {
        val t = RunToken()
        val a = t.begin()
        assertTrue(t.isCurrent(a))
        val b = t.begin()
        assertFalse(t.isCurrent(a))
        assertTrue(t.isCurrent(b))
        t.invalidate()
        assertFalse(t.isCurrent(b))
    }
}
