package com.tetherlut.edit.lut

import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LutLibraryTest {
    private companion object {
        val GROUPS = listOf(
            "Có sẵn", "Thiên nhiên", "Chân dung nữ", "Chân dung nam", "Phố", "Đêm, trong nhà", "Đồ ăn, tiệc cưới", "Đen trắng", "Chưa phân nhóm",
        )

        /** Số LUT kèm app: 5 có sẵn, 10 thiên nhiên, 28 kiểu máy ảnh. */
        const val SHIPPED = 43
    }

    @TempDir lateinit var tmp: File

    private fun cube(title: String? = null): ByteArray {
        val sb = StringBuilder()
        if (title != null) sb.append("TITLE \"$title\"\n")
        sb.append("LUT_3D_SIZE 2\n")
        for (b in 0..1) for (g in 0..1) for (r in 0..1) sb.append("$r $g $b\n")
        return sb.toString().toByteArray()
    }

    private fun lib(): LutLibrary = LutLibrary(File(tmp, "lib")).also { it.load() }

    private fun zip(vararg items: Pair<String, ByteArray>): ByteArrayInputStream {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            for ((n, b) in items) {
                z.putNextEntry(ZipEntry(n))
                z.write(b)
                z.closeEntry()
            }
        }
        return ByteArrayInputStream(bos.toByteArray())
    }

    @Test fun thuMucTrongTaoNhomVaLutCoSan() {
        val l = lib()
        assertEquals(GROUPS, l.groups.map { it.name })
        assertEquals(5, l.ordered(LutLibrary.BUILTIN_GROUP).size)
        assertEquals(15, l.ordered(LutLibrary.NATURE_GROUP).size)
        assertTrue(l.entries.all { it.contentHash.length == 16 && l.get(it.id) != null })
        l.load()
        assertEquals(9, l.groups.size)
        assertEquals(SHIPPED, l.entries.size)
    }

    @Test fun thuVienBanCuDuocThemBoThienNhienMotLan() {
        val dir = File(tmp, "lib")
        val own = lib().importCube("Rieng.cube", cube("Riêng"), LutLibrary.UNGROUPED_GROUP)
        // Tệp mục lục của bản app trước: chưa có trường packs, chưa có nhóm Thiên nhiên.
        File(dir, "luts.json").writeText(
            """{"groups":[{"id":"builtin","name":"Có sẵn"},{"id":"ungrouped","name":"Chưa phân nhóm"}],
              "entries":[{"id":"${own.id}","name":"Riêng","groupId":"ungrouped","favorite":true,"contentHash":"${own.contentHash}"}]}""",
        )
        val up = LutLibrary(dir).also { it.load() }
        assertEquals(GROUPS, up.groups.map { it.name })
        assertEquals(1 + SHIPPED - 5, up.entries.size)
        assertTrue(up.entries.first { it.id == own.id }.favorite)
        // Người dùng xóa nhóm và một LUT: lần mở sau không hiện lại.
        up.delete(up.ordered(LutLibrary.NATURE_GROUP).first().id)
        up.deleteGroup(LutLibrary.NATURE_GROUP)
        val again = LutLibrary(dir).also { it.load() }
        assertEquals(GROUPS - "Thiên nhiên", again.groups.map { it.name })
        assertEquals(SHIPPED - 5, again.entries.size)
    }

    @Test fun banTruocDaCoThienNhienThiChiThemBoMayAnh() {
        val dir = File(tmp, "lib")
        lib()
        File(dir, "luts.json").writeText(
            """{"groups":[{"id":"mine","name":"Của tôi"},{"id":"builtin","name":"Có sẵn"},{"id":"nature","name":"Cảnh"},{"id":"ungrouped","name":"Chưa phân nhóm"}],
              "entries":[],"packs":["nature"]}""",
        )
        val up = LutLibrary(dir).also { it.load() }
        // Tên nhóm và thứ tự người dùng đã đặt giữ nguyên.
        assertEquals(listOf("Của tôi", "Có sẵn", "Cảnh", "Chân dung nữ"), up.groups.map { it.name }.take(4))
        assertEquals(28, up.entries.size)
        assertEquals(5, up.ordered(LutLibrary.NATURE_GROUP).size)
        assertEquals(28, LutLibrary(dir).also { it.load() }.entries.size)
    }

    @Test fun nhapFileLoiKhongDeLaiFile() {
        val l = lib()
        val before = File(tmp, "lib").list()!!.toSet()
        assertFailsWith<LutFormatException> { l.importCube("x.cube", "rac".toByteArray(), LutLibrary.UNGROUPED_GROUP) }
        assertEquals(before, File(tmp, "lib").list()!!.toSet())
        assertEquals(SHIPPED, l.entries.size)
    }

    @Test fun tenLayTuTitleHoacTenFile() {
        val l = lib()
        assertEquals("Phim", l.importCube("a.cube", cube("Phim"), LutLibrary.UNGROUPED_GROUP).name)
        assertEquals("my lut", l.importCube("my lut.cube", cube(), LutLibrary.UNGROUPED_GROUP).name)
    }

    @Test fun nhapZip() {
        val l = lib()
        val res = l.importZip(
            zip(
                "a.cube" to cube(),
                "B.CUBE" to cube(),
                "__MACOSX/._a.cube" to cube(),
                "../../x.cube" to cube(),
                "hong.cube" to "rac".toByteArray(),
                "doc.txt" to "x".toByteArray(),
            ),
            LutLibrary.UNGROUPED_GROUP,
        )
        assertEquals(3, res.added.size)
        assertEquals(1, res.errors.size)
        assertTrue(res.errors[0].startsWith("hong.cube: "))
        assertEquals(setOf("a", "B", "x"), res.added.map { it.name }.toSet())
        assertFalse(File(tmp, "x.cube").exists())
        assertFalse(File(tmp.parentFile, "x.cube").exists())
        val files = File(tmp, "lib").listFiles()!!.map { it.name }
        assertTrue(files.all { it == "luts.json" || it.endsWith(".cube") })
        assertEquals(1 + SHIPPED + 3, files.size)
    }

    @Test fun timKiemVaSapXep() {
        val l = lib()
        assertEquals(listOf("Ấm áp"), l.search("am ap").map { it.name })
        val mat = l.entries.first { it.name == "Mát lạnh" }
        l.setFavorite(mat.id, true)
        val ord = l.ordered(LutLibrary.BUILTIN_GROUP)
        assertEquals("Mát lạnh", ord.first().name)
        assertEquals(5, ord.size)
    }

    @Test fun xoaNhomVaXoaLut() {
        val l = lib()
        val g = l.createGroup("Phim")
        val e = l.importCube("a.cube", cube(), g.id)
        l.deleteGroup(g.id)
        assertFalse(l.groups.any { it.id == g.id })
        assertEquals(LutLibrary.UNGROUPED_GROUP, l.entries.first { it.id == e.id }.groupId)
        assertNotNull(l.get(e.id))
        l.delete(e.id)
        assertNull(l.get(e.id))
        assertFalse(File(tmp, "lib/${e.id}.cube").exists())
    }

    @Test fun docLaiDungSauKhiTaoMoi() {
        val l = lib()
        val g = l.createGroup("Phim")
        l.renameGroup(g.id, "Phim cũ")
        val e = l.importCube("a.cube", cube(), g.id)
        l.rename(e.id, "Tên mới")
        l.setFavorite(e.id, true)
        l.moveGroup(g.id, 0)
        val l2 = LutLibrary(File(tmp, "lib"))
        l2.load()
        assertEquals(l.groups, l2.groups)
        assertEquals(l.entries, l2.entries)
        assertEquals("Phim cũ", l2.groups.first().name)
        assertEquals(LutEntry(e.id, "Tên mới", g.id, true, e.contentHash), l2.entries.first { it.id == e.id })
        assertNotNull(l2.get(e.id))
    }

    @Test fun zipCoTienToChamGachVanNhap() {
        val l = lib()
        val res = l.importZip(zip("./a.cube" to cube(), "./sub/b.cube" to cube(), "./.an.cube" to cube()), LutLibrary.UNGROUPED_GROUP)
        assertEquals(setOf("a", "b"), res.added.map { it.name }.toSet())
        assertTrue(res.errors.isEmpty())
    }

    @Test fun cacheLruGioiHanTheoDungLuongVaDocLaiDung() {
        // LUT 2³: 8×3 float = 96 byte; ngân sách đủ cho đúng 2 LUT.
        val l = LutLibrary(File(tmp, "lib"), cacheBudgetBytes = 2 * 96L).also { it.load() }
        val a = l.importCube("a.cube", cube(), LutLibrary.UNGROUPED_GROUP).id
        val b = l.importCube("b.cube", cube(), LutLibrary.UNGROUPED_GROUP).id
        val c = l.importCube("c.cube", cube(), LutLibrary.UNGROUPED_GROUP).id
        val la = l.get(a)!!
        val lb = l.get(b)!!
        assertSame(la, l.get(a)) // a vừa dùng gần nhất, b cũ nhất
        assertEquals(2 * 96L, l.cachedBytes)
        val lc = l.get(c)!! // vượt ngân sách → bỏ b
        assertEquals(2 * 96L, l.cachedBytes)
        assertSame(la, l.get(a))
        assertSame(lc, l.get(c))
        val lb2 = l.get(b)!! // đọc lại từ tệp
        assertNotSame(lb, lb2)
        assertEquals(lb.data.toList(), lb2.data.toList())
        assertEquals(2, lb2.size)
        assertEquals(2 * 96L, l.cachedBytes)
        l.delete(b)
        assertEquals(96L, l.cachedBytes)
        assertNull(l.get(b))
    }

    @Test fun nhapVaDocSongSongKhongMatLutKhongLoi() {
        val l = lib()
        val errors = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
        val writers = (0 until 4).map { w ->
            Thread {
                try {
                    repeat(10) { i -> l.importCube("w${w}_$i.cube", cube(), LutLibrary.UNGROUPED_GROUP) }
                } catch (t: Throwable) {
                    errors += t
                }
            }
        }
        val readers = (0 until 4).map {
            Thread {
                try {
                    repeat(200) {
                        for (e in l.entries) assertNotNull(l.get(e.id))
                        l.ordered(null)
                        l.search("w")
                    }
                } catch (t: Throwable) {
                    errors += t
                }
            }
        }
        (writers + readers).forEach { it.start() }
        (writers + readers).forEach { it.join() }
        assertTrue(errors.isEmpty(), "lỗi: ${errors.firstOrNull()}")
        assertEquals(40 + SHIPPED, l.entries.size)
        assertEquals(40 + SHIPPED, LutLibrary(File(tmp, "lib")).also { it.load() }.entries.size)
    }

    @Test
    fun `groupByName khop nguyen van`() {
        val l = lib()
        assertNull(l.groupByName("Từ ảnh mẫu"))
        val g = l.createGroup("Từ ảnh mẫu")
        assertEquals(g, l.groupByName("Từ ảnh mẫu"))
        assertNull(l.groupByName("từ ảnh mẫu"))
    }
}
