package com.tetherlut.edit.tablet

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TabletAssetsTest {
    private fun text(name: String) = String(TabletAssets.read(name)!!, Charsets.UTF_8)

    @Test
    fun `the three files exist and are small`() {
        val names = listOf("index.html", "app.js", "app.css")
        for (n in names) assertNotNull(TabletAssets.read(n), n)
        val total = names.sumOf { TabletAssets.read(it)!!.size }
        assertTrue(total < 64 * 1024, "total $total")
    }

    @Test
    fun `nothing else can be read`() {
        assertNull(TabletAssets.read("../tablet/app.js"))
        assertNull(TabletAssets.read("/tablet/app.js"))
        assertNull(TabletAssets.read("secret.txt"))
        assertNull(TabletAssets.read(""))
    }

    @Test
    fun `no file loads anything from the internet`() {
        for (n in listOf("index.html", "app.js", "app.css")) {
            val t = text(n)
            assertFalse(t.contains("http://"), n)
            assertFalse(t.contains("https://"), n)
            assertFalse(t.contains("@import"), n)
            assertFalse(Regex("""url\(\s*['"]?(?!data:)[a-z]+:""").containsMatchIn(t), n)
        }
    }

    @Test
    fun `index html is vietnamese and loads only the two local files`() {
        val html = text("index.html")
        assertTrue(html.contains("lang=\"vi\""))
        val refs = Regex("""(?:src|href)\s*=\s*"([^"]*)"""").findAll(html).map { it.groupValues[1] }.toList()
        assertEquals(setOf("/app.css", "/app.js"), refs.toSet())
        assertTrue(html.contains("name=\"viewport\""))
        assertTrue(html.contains("user-scalable=no"))
        assertTrue(html.contains("apple-mobile-web-app-capable"))
    }

    @Test
    fun `app js sticks to es2017 and lazy loads the grid`() {
        val js = text("app.js")
        assertFalse(js.contains("?."))
        assertFalse(js.contains("??"))
        assertFalse(js.contains("import "))
        assertFalse(js.contains("export "))
        assertTrue(Regex("""loading\s*=\s*'lazy'""").containsMatchIn(js))
        assertTrue(js.contains("'/s.jpg'"))
        assertTrue(js.contains("'/l.jpg'"))
        assertTrue(js.contains("encodeURIComponent"))
    }

    @Test
    fun `idle slideshow, select all and a big take button`() {
        val html = text("index.html")
        val js = text("app.js")
        val css = text("app.css")
        assertTrue(html.contains("id=\"slideshow\""))
        assertTrue(html.contains("id=\"all\""))
        assertTrue(Regex("""var IDLE_MS = \d+""").containsMatchIn(js))
        assertTrue(js.contains("startSlideshow"))
        assertTrue(Regex("""#take \{[^}]*min-height:\s*88px""").containsMatchIn(css))
    }

    @Test
    fun `touch sizes meet the minimums`() {
        val css = text("app.css")
        assertTrue(Regex("""font:\s*24px""").containsMatchIn(css))
        assertTrue(Regex("""min-height:\s*64px""").containsMatchIn(css))
    }
}
