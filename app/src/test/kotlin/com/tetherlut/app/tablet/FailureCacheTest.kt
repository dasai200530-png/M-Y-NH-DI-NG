package com.tetherlut.app.tablet

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FailureCacheTest {
    private var t = 1_000L
    private val cache = FailureCache({ t })

    @Test fun `loi bi nho trong 30 giay`() {
        assertTrue(cache.record("s/p:a/5"))
        t += 29_999
        assertTrue(cache.isBlocked("s/p:a/5"))
        assertFalse(cache.isBlocked("s/p:b/5"))
    }

    @Test fun `thu lai sau 30 giay va log chi mot lan`() {
        assertTrue(cache.record("k"))
        t += 30_000
        assertFalse(cache.isBlocked("k"))
        assertFalse("lỗi lặp lại không log lần nữa", cache.record("k"))
        assertTrue(cache.isBlocked("k"))
    }

    @Test fun `thanh cong xoa loi`() {
        cache.record("k")
        cache.clear("k")
        assertFalse(cache.isBlocked("k"))
        assertTrue("sau khi xóa, lỗi mới log lại", cache.record("k"))
    }

    @Test fun `retain chi giu khoa cua buoi hien tai`() {
        cache.record("s1/a/1")
        cache.record("s2/a/1")
        cache.retain { it.startsWith("s2/") }
        assertFalse(cache.isBlocked("s1/a/1"))
        assertTrue(cache.isBlocked("s2/a/1"))
    }
}
