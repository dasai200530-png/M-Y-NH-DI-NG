package com.tetherlut.app.beauty

import com.tetherlut.edit.beauty.AnalysisStore
import com.tetherlut.edit.beauty.CategoryMask
import com.tetherlut.edit.beauty.FaceData
import com.tetherlut.edit.beauty.FaceMesh
import com.tetherlut.edit.beauty.PhotoAnalysis
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AnalysisRepositoryTest {
    private lateinit var dir: File
    private val logs = mutableListOf<String>()
    private val original get() = File(dir, "originals/IMG_0042.jpg")

    @Before fun setUp() {
        dir = Files.createTempDirectory("analysis").toFile()
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun log(line: String) = synchronized(logs) { logs += line }

    private fun storeFor(sessionId: String) = AnalysisStore(File(dir, sessionId), ::log)

    private fun repo(analyzer: Analyzer) = AnalysisRepository({ analyzer }, ::storeFor, ::log)

    private fun sample(): Pair<PhotoAnalysis, CategoryMask> {
        val face = FaceData(FloatArray(FaceMesh.COUNT * 2) { i -> (i % 100) / 100f })
        val mask = CategoryMask(4, 3, ByteArray(12) { (it % 6).toByte() })
        return PhotoAnalysis(imageW = 40, imageH = 30, faces = listOf(face), maskW = 4, maskH = 3) to mask
    }

    /** Analyzer giả đếm số lần gọi; [gate] (nếu có) giữ lời gọi lại tới khi được mở. */
    private class FakeAnalyzer(
        private val result: () -> Pair<PhotoAnalysis, CategoryMask>,
        private val gate: CompletableDeferred<Unit>? = null,
    ) : Analyzer {
        val calls = AtomicInteger()
        override suspend fun analyze(original: File): Pair<PhotoAnalysis, CategoryMask> {
            calls.incrementAndGet()
            gate?.await()
            return result()
        }
    }

    @Test fun `lan dau goi analyzer va luu xuong dia`() = runBlocking {
        val expected = sample()
        val fake = FakeAnalyzer({ expected })
        val r = repo(fake)

        val got = r.get("s1", "p1", original)

        assertNotNull(got)
        assertEquals(1, fake.calls.get())
        assertEquals(expected.first, got!!.first)
        assertArrayEquals(expected.second.data, got.second.data)
        val onDisk = storeFor("s1").load("p1")
        assertNotNull(onDisk)
        assertEquals(expected.first, onDisk!!.first)
        assertEquals(AnalysisStatus.DONE, r.status.value["p1"])
    }

    @Test fun `lan sau doc tu dia khong goi lai analyzer`() = runBlocking {
        val expected = sample()
        val fake = FakeAnalyzer({ expected })
        repo(fake).get("s1", "p1", original)

        val fresh = repo(fake)
        val got = fresh.get("s1", "p1", original)

        assertEquals(1, fake.calls.get())
        assertEquals(expected.first, got!!.first)
        assertArrayEquals(expected.second.data, got.second.data)
        assertEquals(AnalysisStatus.DONE, fresh.status.value["p1"])
    }

    @Test fun `cached chi doc dia khong phan tich`() = runBlocking {
        val fake = FakeAnalyzer({ sample() })
        val r = repo(fake)

        assertNull(r.cached("s1", "p1"))
        assertEquals(0, fake.calls.get())

        r.get("s1", "p1", original)
        val got = r.cached("s1", "p1")

        assertEquals(1, fake.calls.get())
        assertEquals(sample().first, got!!.first)
    }

    @Test fun `cachedKey tra khoa phan tich da luu, nho trong bo nho`() = runBlocking {
        val fake = FakeAnalyzer({ sample() })
        val r = repo(fake)

        assertNull(r.cachedKey("s1", "p1"))

        r.get("s1", "p1", original)
        assertEquals(sample().first.key, r.cachedKey("s1", "p1"))
        // Một repo mới đọc từ đĩa; sau đó nhớ khóa, không đọc lại tệp.
        val fresh = repo(fake)
        assertEquals(sample().first.key, fresh.cachedKey("s1", "p1"))
        File(dir, "s1/analysis/p1.mask").delete()
        assertEquals(sample().first.key, fresh.cachedKey("s1", "p1"))
        assertEquals(1, fake.calls.get())
    }

    @Test fun `5 loi goi get song song chi phan tich mot lan`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val fake = FakeAnalyzer({ sample() }, gate)
        val r = repo(fake)

        val calls = (1..5).map { async(Dispatchers.Default) { r.get("s1", "p1", original) } }
        while (fake.calls.get() == 0) Thread.sleep(5)
        assertEquals(AnalysisStatus.RUNNING, r.status.value["p1"])
        gate.complete(Unit)
        val results = calls.awaitAll()

        assertEquals(1, fake.calls.get())
        assertTrue(results.all { it != null && it.first == sample().first })
        assertEquals(AnalysisStatus.DONE, r.status.value["p1"])
    }

    @Test fun `analyzer nem RuntimeException thi tra null FAILED va log ten anh`() = runBlocking {
        val r = repo(FakeAnalyzer({ throw RuntimeException("model hỏng") }))

        val got = r.get("s1", "p1", original)

        assertNull(got)
        assertEquals(AnalysisStatus.FAILED, r.status.value["p1"])
        assertTrue(logs.toString(), logs.any { "IMG_0042.jpg" in it && "model hỏng" in it })
        assertNull(storeFor("s1").load("p1"))
    }

    @Test fun `analyzer nem OutOfMemoryError thi tra null FAILED va log ten anh`() = runBlocking {
        val r = repo(FakeAnalyzer({ throw OutOfMemoryError("hết bộ nhớ") }))

        val got = r.get("s1", "p1", original)

        assertNull(got)
        assertEquals(AnalysisStatus.FAILED, r.status.value["p1"])
        assertTrue(logs.toString(), logs.any { "IMG_0042.jpg" in it && "OutOfMemoryError" in it })
    }

    @Test fun `factory analyzer nem loi cung tra null FAILED`() = runBlocking {
        val r = AnalysisRepository({ throw IllegalStateException("không nạp được mô hình") }, ::storeFor, ::log)

        val got = r.get("s1", "p1", original)

        assertNull(got)
        assertEquals(AnalysisStatus.FAILED, r.status.value["p1"])
        assertTrue(logs.toString(), logs.any { "IMG_0042.jpg" in it && "không nạp được mô hình" in it })
    }

    private fun v1() = sample()
    private fun v2() = sample().let { (a, m) -> a.copy(version = PhotoAnalysis.CURRENT_VERSION) to m }

    @Test fun `v1 tren dia va khong can dang nguoi thi khong goi analyzer`() = runBlocking {
        storeFor("s1").save("p1", v1().first, v1().second)
        val fake = FakeAnalyzer({ v2() })

        val got = repo(fake).get("s1", "p1", original, needBodies = false)

        assertEquals(0, fake.calls.get())
        assertEquals(1, got!!.first.version)
    }

    @Test fun `v1 tren dia va can dang nguoi thi phan tich lai va luu v2`() = runBlocking {
        storeFor("s1").save("p1", v1().first, v1().second)
        val fake = FakeAnalyzer({ v2() })

        val got = repo(fake).get("s1", "p1", original, needBodies = true)

        assertEquals(1, fake.calls.get())
        assertEquals(2, got!!.first.version)
        assertEquals(2, storeFor("s1").load("p1")!!.first.version)
    }

    @Test fun `v2 voi bodies rong khong phan tich lai khi can dang nguoi`() = runBlocking {
        storeFor("s1").save("p1", v2().first, v2().second)
        val fake = FakeAnalyzer({ v2() })
        val r = repo(fake)

        r.get("s1", "p1", original, needBodies = true)
        r.get("s1", "p1", original, needBodies = true)

        assertEquals(0, fake.calls.get())
    }

    @Test fun `phan tich lai that bai thi giu ket qua v1 cu`() = runBlocking {
        storeFor("s1").save("p1", v1().first, v1().second)
        val r = repo(FakeAnalyzer({ throw RuntimeException("hỏng") }))

        val got = r.get("s1", "p1", original, needBodies = true)

        assertEquals(1, got!!.first.version)
        assertEquals(AnalysisStatus.DONE, r.status.value["p1"])
    }
}
