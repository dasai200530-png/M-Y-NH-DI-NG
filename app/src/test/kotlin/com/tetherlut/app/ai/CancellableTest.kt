package com.tetherlut.app.ai

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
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

    @Test fun onCancelRunsOffTheCallerThread() = runBlocking {
        val caller = Thread.currentThread()
        val cancelThread = java.util.concurrent.atomic.AtomicReference<Thread?>(null)
        val blocked = CountDownLatch(1)
        val started = CountDownLatch(1)
        // Chạy trên luồng của runBlocking (như Main): khối hủy chạy ở đây.
        val job = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            try {
                cancellableBlocking(onCancel = { cancelThread.set(Thread.currentThread()); blocked.countDown() }) {
                    started.countDown()
                    blocked.await(30, TimeUnit.SECONDS)
                    throw IOException("disconnected")
                }
            } catch (e: CancellationException) {
                // mong đợi
            }
        }
        assertTrue(runInterruptibleAwait(started))
        job.cancelAndJoin()
        assertTrue(blocked.await(5, TimeUnit.SECONDS))
        assertTrue(cancelThread.get() != null && cancelThread.get() !== caller)
    }

    @Test fun cancelBeforeConnectIsVisibleToBlock() = runBlocking {
        val seen = java.util.concurrent.atomic.AtomicReference<Boolean?>(null)
        val release = CountDownLatch(1)
        val started = CountDownLatch(1)
        val job = launch(Dispatchers.Default) {
            try {
                cancellableBlocking(onCancel = { release.countDown() }) { isCancelled ->
                    started.countDown()
                    release.await(30, TimeUnit.SECONDS) // như openConnection() xong, chưa kết nối; disconnect() chưa có tác dụng
                    seen.set(isCancelled())
                    if (isCancelled()) throw CancellationException("cancelled")
                    "connected"
                }
            } catch (e: CancellationException) {
                // mong đợi
            }
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        job.cancelAndJoin()
        assertTrue(seen.get() == true)
    }

    private fun runInterruptibleAwait(l: CountDownLatch) = l.await(5, TimeUnit.SECONDS)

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
