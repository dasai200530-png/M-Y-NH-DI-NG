package com.tetherlut.app.quality

import com.tetherlut.app.media.LumaImage
import com.tetherlut.edit.beauty.PhotoAnalysis
import com.tetherlut.edit.quality.QualityFlag
import com.tetherlut.edit.quality.QualityStore
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.Session
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QualityRunnerTest {
    private lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val logs = mutableListOf<String>()
    private val lumaCalls = mutableListOf<String>()
    private val storesMade = mutableListOf<String>()
    private val seen = mutableListOf<Pair<Int, Int>>()

    @Before fun setUp() {
        dir = Files.createTempDirectory("quality").toFile()
    }

    @After fun tearDown() {
        scope.coroutineContext[kotlinx.coroutines.Job]?.let { runBlocking { it.cancelAndJoin() } }
        dir.deleteRecursively()
    }

    private fun photo(i: Int) = Photo("p$i", "p$i.jpg", "p$i", PhotoSource.LIBRARY, i * 60_000L, 0)
    private fun session(n: Int) = Session("s", "S", 0, photos = (1..n).associate { "p$it" to photo(it) })

    private fun gradient(seed: Int) = LumaImage(32, 32, ByteArray(32 * 32) { ((it * 7 + seed * 31) % 256).toByte() })

    private fun runner(
        analysis: suspend (Session, Photo) -> PhotoAnalysis? = { _, _ -> null },
        luma: (File) -> LumaImage? = { f -> synchronized(lumaCalls) { lumaCalls += f.name }; gradient(f.name.hashCode()) },
    ): QualityRunner {
        lateinit var r: QualityRunner
        r = QualityRunner(
            scope = scope,
            storeFor = { storesMade += it; QualityStore(dir) },
            analysis = { s, p ->
                seen += (r.progress.value?.done ?: -1) to (r.progress.value?.total ?: -1)
                analysis(s, p)
            },
            luma = luma,
            fileOf = { _, p -> File(p.file) },
            photosOf = { MutableStateFlow(session(3).photos.values.toList()) },
            log = { synchronized(logs) { logs += it } },
        )
        return r
    }

    @Test fun runsAllPhotosAndReportsProgress() = runBlocking {
        val r = runner()
        r.start(session(3)).join()
        assertEquals(setOf("p1", "p2", "p3"), QualityStore(dir).load().infos.keys)
        assertEquals(listOf(0 to 3, 1 to 3, 2 to 3), seen)
        assertNull(r.progress.value)
    }

    @Test fun skipsPhotosAlreadyMeasured() = runBlocking {
        runner().start(session(3)).join()
        lumaCalls.clear()
        runner().start(session(3)).join()
        assertTrue(lumaCalls.isEmpty())
    }

    @Test fun analysisFailureStillWritesInfo() = runBlocking {
        val r = runner(analysis = { _, _ -> throw IllegalStateException("hỏng") })
        r.start(session(1)).join()
        val info = QualityStore(dir).load().infos.getValue("p1")
        assertEquals(0, info.faces)
        assertFalse(info.eyesClosed)
        assertEquals(1, logs.count { it.contains("phân tích") })
    }

    @Test fun cancelKeepsFinishedInfosOnly() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val r = runner(analysis = { _, p -> if (p.id == "p2") gate.await(); null })
        val job = r.start(session(3))
        while (r.progress.value?.done != 1) kotlinx.coroutines.delay(5)
        r.cancel()
        job.join()
        assertEquals(setOf("p1"), QualityStore(dir).load().infos.keys)
        assertNull(r.progress.value)
    }

    @Test fun startOnSameSessionWhileRunningIsNoop() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val r = runner(analysis = { _, _ -> gate.await(); null })
        val a = r.start(session(2))
        val b = r.start(session(2))
        assertSame(a, b)
        gate.complete(Unit)
        a.join()
    }

    @Test fun cancelThenRestartKeepsProgressAndNeverMeasuresTwice() = runBlocking {
        val gate1 = CompletableDeferred<Unit>()
        val gate2 = CompletableDeferred<Unit>()
        var p2Calls = 0
        val r = runner(analysis = { _, p ->
            if (p.id == "p2") {
                val call = synchronized(this@QualityRunnerTest) { ++p2Calls }
                if (call == 1) {
                    gate1.await()
                } else {
                    gate2.await()
                }
            }
            null
        }, luma = { f -> synchronized(lumaCalls) { lumaCalls += f.name }; gradient(f.name.hashCode()) })
        val first = r.start(session(3))
        while (p2Calls < 1) kotlinx.coroutines.delay(5)
        r.cancel()
        val second = r.start(session(3))
        first.join()
        while (p2Calls < 2) kotlinx.coroutines.delay(5)
        // Lượt cũ đã kết thúc, lượt mới đang chạy: thanh tiến độ phải còn.
        assertEquals(1, r.progress.value?.done)
        gate2.complete(Unit)
        second.join()
        assertNull(r.progress.value)
        assertEquals(lumaCalls.distinct(), lumaCalls.toList())
        assertEquals(setOf("p1", "p2", "p3"), QualityStore(dir).load().infos.keys)
    }

    @Test fun oneStorePerSession() = runBlocking {
        val r = runner()
        r.start(session(2)).join()
        r.dismiss("s", "p1")
        r.flags("s")
        assertEquals(listOf("s"), storesMade)
        assertTrue("p1" in QualityStore(dir).load().dismissed)
    }

    @Test fun cancelledFromOutsideRethrows() = runBlocking {
        val r = runner(analysis = { _, _ -> throw CancellationException("x") })
        r.start(session(1)).join()
        assertTrue(QualityStore(dir).load().infos.isEmpty())
    }

    @Test fun flagsAreEmptyWithoutData() {
        assertEquals(emptyMap<String, Set<QualityFlag>>(), runner().flags("s").value.filterValues { it.isNotEmpty() })
    }
}
