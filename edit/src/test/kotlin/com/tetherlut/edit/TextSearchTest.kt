package com.tetherlut.edit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TextSearchTest {
    @Test fun khongDau() {
        assertTrue(TextSearch.matches("da sang", "Da sáng"))
        assertTrue(TextSearch.matches("do", "Đỏ rực"))
        assertTrue(TextSearch.matches("DA", "da sáng"))
        assertTrue(TextSearch.matches("", "bất kỳ"))
        assertFalse(TextSearch.matches("xanh", "Đỏ"))
    }

    @Test fun chuanHoa() {
        assertEquals("am ap", TextSearch.normalize(" Ấm  Áp "))
    }
}
