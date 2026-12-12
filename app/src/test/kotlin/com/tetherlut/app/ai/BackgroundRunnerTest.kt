package com.tetherlut.app.ai

import com.tetherlut.app.beauty.DecodedImage
import com.tetherlut.app.beauty.RegionFiller
import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.ai.GeminiError
import com.tetherlut.edit.ai.GenerativeMode
import com.tetherlut.edit.background.Backgrounds
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.inpaint.PatchStore
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BackgroundRunnerTest {
    private lateinit var dir: File
    private val logs = mutableListOf<String>()
    private val photoColor = 0xFF804020.toInt()
    private val request = { BackgroundRequest("s1", "photo1", File("IMG.jpg"), emptyList()) }
    private val white = Backgrounds.builtIn.first { it.id == "trang" }

    @Before fun setUp() {
        dir = Files.createTempDirectory("bg").toFile()
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun store() = PatchStore(dir, { synchronized(logs) { logs += it } })

    private fun centrePerson(w: Int = 64, h: Int = 32): PersonMask {
        val v = ByteArray(w * h)
        for (y in h / 4 until 3 * h / 4) for (x in w / 4 until 3 * w / 4) v[y * w + x] = -1
        return PersonMask(w, h, v)
    }

    private class FakeFiller(val color: Int = 0xFF00FF00.toInt(), val failWith: GeminiError? = null, val gate: CompletableDeferred<Unit>? = null) : RegionFiller {
        override val maxWorkSide = 1536
        var calls = 0
        var gotPixels: IntArray? = null
        var gotW = 0
        var gotH = 0
        var gotMask: ByteArray? = null

        override suspend fun fill(pixels: IntArray, w: Int, h: Int, mask: ByteArray): IntArray? {
            calls++
            gotPixels = pixels.copyOf()
            gotW = w
            gotH = h
            gotMask = mask.copyOf()
            gate?.await()
            failWith?.let { throw it }
            return IntArray(w * h) { color }
        }
    }

    private var modeSeen: GenerativeMode? = null

    private fun runner(
        person: PersonSource? = PersonSource(400, 200, centrePerson()),
        personThrows: Throwable? = null,
        gate: GateResult = GateResult.Ok,
        filler: FakeFiller = FakeFiller(),
        gallery: (String, Int, Int) -> DecodedImage? = { _, _, _ -> null },
    ) = BackgroundRunner(
        storeFor = { store() },
        person = { _ ->
            personThrows?.let { throw it }
            person
        },
        gallery = gallery,
        photo = { _, w, h -> IntArray(w * h) { photoColor } },
        fillerFor = { modeSeen = it; filler },
        gate = { gate },
        log = { synchronized(logs) { logs += it } },
        newId = { "bg1" },
    )

    private fun patchFiles() = File(dir, "patches").walkTopDown().filter { it.isFile }.toList()

    @Test fun `nen Trang cho PatchRef toan khung va manh dung patchSize`() = runBlocking {
        val r = runner().run(request(), BackgroundChoice.BuiltIn(white), cloud = false)
        val done = r as BackgroundResult.Done
        assertEquals(PatchRef("bg1", 0f, 0f, 1f, 1f), done.ref)
        assertEquals(null, done.notice)
        val stored = store().load("photo1", "bg1")!!
        assertEquals(400, stored.w)
        assertEquals(200, stored.h)
        assertEquals(0xFFF5F5F5.toInt(), stored.argb[2 * 400 + 2]) // góc: nền đục
        assertTrue(stored.argb[100 * 400 + 200] ushr 24 <= 2) // giữa người: trong suốt
    }

    @Test fun `khong co nguoi bao loi va khong luu manh`() = runBlocking {
        val r = runner(person = null).run(request(), BackgroundChoice.BuiltIn(white), cloud = false)
        assertEquals(BackgroundResult.Failed(BackgroundRunner.NO_PERSON_MESSAGE), r)
        assertEquals("Không nhận ra người trong ảnh – không đổi nền được", BackgroundRunner.NO_PERSON_MESSAGE)
        assertTrue(patchFiles().isEmpty())
    }

    @Test fun `mat na nguoi rong cung bao khong co nguoi`() = runBlocking {
        val empty = PersonSource(400, 200, PersonMask(64, 32, ByteArray(64 * 32)))
        val r = runner(person = empty).run(request(), BackgroundChoice.BuiltIn(white), cloud = false)
        assertEquals(BackgroundResult.Failed(BackgroundRunner.NO_PERSON_MESSAGE), r)
    }

    @Test fun `anh nen trong may giai ma hong bao Khong doc duoc anh nen`() = runBlocking {
        val r = runner().run(request(), BackgroundChoice.Gallery("content://x"), cloud = false)
        assertEquals(BackgroundResult.Failed("Không đọc được ảnh nền"), r)
        assertTrue(patchFiles().isEmpty())
    }

    @Test fun `anh nen trong may duoc cat giua phu kin manh`() = runBlocking {
        // 800x200: trái đỏ, phải xanh; vào khung 400x200 chỉ giữ x 200..599 → nửa đỏ, nửa xanh.
        val img = DecodedImage(IntArray(800 * 200) { if (it % 800 < 400) 0xFFFF0000.toInt() else 0xFF0000FF.toInt() }, 800, 200)
        val r = runner(gallery = { _, _, _ -> img }).run(request(), BackgroundChoice.Gallery("content://x"), cloud = false)
        assertTrue(r is BackgroundResult.Done)
        val stored = store().load("photo1", "bg1")!!
        assertEquals(0xFFFF0000.toInt(), stored.argb[2 * 400 + 2])
        assertEquals(0xFF0000FF.toInt(), stored.argb[2 * 400 + 397])
    }

    @Test fun `hoa anh sang gui anh da ghep thu ve 1536 voi mat na la vung nen`() = runBlocking {
        val bigPerson = PersonSource(2000, 1000, centrePerson())
        val filler = FakeFiller()
        val r = runner(person = bigPerson, filler = filler).run(request(), BackgroundChoice.BuiltIn(white), cloud = true)
        assertTrue(r is BackgroundResult.Done)
        assertEquals(null, (r as BackgroundResult.Done).notice)
        assertEquals(GenerativeMode.BACKGROUND, modeSeen)
        assertEquals(1, filler.calls)
        assertEquals(1536, filler.gotW)
        assertEquals(768, filler.gotH)
        val sent = filler.gotPixels!!
        assertEquals(0xF5F5F5, sent[5 * 1536 + 5] and 0xFFFFFF) // nền đã ghép
        assertEquals(photoColor and 0xFFFFFF, sent[384 * 1536 + 768] and 0xFFFFFF) // người giữ màu ảnh
        val mask = filler.gotMask!!
        assertTrue(mask.all { it.toInt() == 0 || it.toInt() == -1 })
        assertEquals(-1, mask[5 * 1536 + 5].toInt()) // nền = vùng sửa
        assertEquals(0, mask[384 * 1536 + 768].toInt()) // người không sửa
        // mảnh cuối ở cỡ làm việc, alpha = vùng nền, màu = kết quả Gemini
        val stored = store().load("photo1", "bg1")!!
        assertEquals(1536, stored.w)
        assertEquals(768, stored.h)
        assertEquals(0x00FF00, stored.argb[5 * 1536 + 5] and 0xFFFFFF)
        assertTrue(stored.argb[5 * 1536 + 5] ushr 24 >= 253)
        assertTrue(stored.argb[384 * 1536 + 768] ushr 24 <= 2)
        assertEquals(PatchRef("bg1", 0f, 0f, 1f, 1f), r.ref)
    }

    @Test fun `cong cloud chan thi khong goi client va nen tren may van duoc ap kem ly do`() = runBlocking {
        val filler = FakeFiller()
        val r = runner(gate = GateResult.NoKey, filler = filler).run(request(), BackgroundChoice.BuiltIn(white), cloud = true)
        val done = r as BackgroundResult.Done
        assertEquals(0, filler.calls)
        assertTrue(done.notice!!.contains(SuggestionRunner.GATE_NO_KEY))
        assertEquals(400, store().load("photo1", "bg1")!!.w)
    }

    @Test fun `Gemini loi thi ap nen tren may kem messageVi`() = runBlocking {
        val filler = FakeFiller(failWith = GeminiError.Quota())
        val r = runner(filler = filler).run(request(), BackgroundChoice.BuiltIn(white), cloud = true)
        val done = r as BackgroundResult.Done
        assertEquals(1, filler.calls)
        assertTrue(done.notice!!.contains(GeminiError.Quota().messageVi))
        assertEquals(400, store().load("photo1", "bg1")!!.w)
        assertEquals(1, patchFiles().size)
    }

    @Test fun `cham gioi han hoi truoc khi goi va chay tiep khi da xac nhan`() = runBlocking {
        val filler = FakeFiller()
        val over = GateResult.OverLimit(100, 100)
        val ask = runner(gate = over, filler = filler).run(request(), BackgroundChoice.BuiltIn(white), cloud = true)
        assertEquals(BackgroundResult.AskLimit(100, 100), ask)
        assertEquals(0, filler.calls)
        assertTrue(patchFiles().isEmpty())
        val go = runner(gate = over, filler = filler).run(request(), BackgroundChoice.BuiltIn(white), cloud = true, confirmedLimit = true)
        assertTrue(go is BackgroundResult.Done)
        assertEquals(1, filler.calls)
    }

    @Test fun `tat hoa anh sang thi khong dung cong cloud`() = runBlocking {
        val filler = FakeFiller()
        val r = runner(gate = GateResult.OverLimit(1, 1), filler = filler).run(request(), BackgroundChoice.BuiltIn(white), cloud = false)
        assertTrue(r is BackgroundResult.Done)
        assertEquals(0, filler.calls)
    }

    @Test fun `huy giua luc goi Gemini khong de lai tep manh`() = runBlocking {
        val hold = CompletableDeferred<Unit>()
        val filler = FakeFiller(gate = hold)
        val runner = runner(filler = filler)
        val job = async(start = CoroutineStart.UNDISPATCHED) {
            runCatching { runner.run(request(), BackgroundChoice.BuiltIn(white), cloud = true) }
        }
        while (filler.calls == 0) kotlinx.coroutines.delay(5)
        job.cancel()
        job.join()
        assertTrue(patchFiles().isEmpty())
        assertTrue(runner.inFlight.isEmpty())
    }

    @Test fun `het bo nho bao Khong du bo nho de doi nen`() = runBlocking {
        val r = runner(personThrows = OutOfMemoryError("x")).run(request(), BackgroundChoice.BuiltIn(white), cloud = false)
        assertEquals(BackgroundResult.Failed("Không đủ bộ nhớ để đổi nền"), r)
    }

    @Test fun `phan tich hong bao ly do cua nguon`() = runBlocking {
        val r = runner(personThrows = BackgroundFailure("Không phân tích được ảnh này")).run(request(), BackgroundChoice.BuiltIn(white), cloud = false)
        assertEquals(BackgroundResult.Failed("Không phân tích được ảnh này"), r)
    }

    @Test fun `manh moi nam trong inFlight toi khi release`() = runBlocking {
        val r = runner()
        r.run(request(), BackgroundChoice.BuiltIn(white), cloud = false)
        assertEquals(setOf("bg1"), r.inFlight)
        r.release("bg1")
        assertFalse(r.inFlight.contains("bg1"))
    }
}
