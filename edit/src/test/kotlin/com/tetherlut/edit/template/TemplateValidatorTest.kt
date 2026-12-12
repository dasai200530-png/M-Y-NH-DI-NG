package com.tetherlut.edit.template

import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TemplateValidatorTest {
    private fun ok() = Template(
        id = "t1", name = "Mẫu", width = 1000, height = 1000,
        cells = listOf(TemplateCell(0.1f, 0.1f, 0.8f, 0.5f, 0)),
        texts = listOf(TemplateText("a", "x", 0.1f, 0.7f, 0.8f, 0.1f, 0.05f)),
    )

    private fun errors(t: Template, images: Set<String> = emptySet()) = TemplateValidator.validate(t, images)

    private fun assertRejected(t: Template, images: Set<String> = emptySet()) =
        assertTrue(errors(t, images).isNotEmpty(), "should be rejected: $t")

    @Test fun validPasses() = assertEquals(emptyList(), errors(ok()))

    @Test fun formatMustBeOne() = assertRejected(ok().copy(format = 2))
    @Test fun idPattern() {
        assertRejected(ok().copy(id = "a/b"))
        assertRejected(ok().copy(id = ""))
        assertRejected(ok().copy(id = "x".repeat(65)))
    }
    @Test fun nameRules() {
        assertRejected(ok().copy(name = "  "))
        assertRejected(ok().copy(name = "x".repeat(61)))
    }
    @Test fun sizeRange() {
        assertRejected(ok().copy(width = 199))
        assertRejected(ok().copy(height = 6001))
    }
    @Test fun areaCapped() {
        assertEquals(emptyList(), errors(ok().copy(width = 4000, height = 6000))) // đúng 24 triệu
        val e = errors(ok().copy(width = 6000, height = 6000))
        assertEquals(listOf("Khổ mẫu quá lớn: rộng × cao tối đa 24 triệu điểm ảnh (ví dụ 4000 × 6000)."), e)
        assertRejected(ok().copy(width = 4001, height = 6000))
    }
    @Test fun cellCount() {
        assertRejected(ok().copy(cells = emptyList()))
        assertRejected(ok().copy(cells = List(10) { TemplateCell(0.1f, 0.1f, 0.1f, 0.1f, it) }))
    }
    @Test fun slotsContiguous() {
        assertRejected(ok().copy(cells = listOf(TemplateCell(0.1f, 0.1f, 0.2f, 0.2f, 1))))
        assertEquals(
            emptyList(),
            errors(ok().copy(cells = listOf(TemplateCell(0f, 0f, 0.4f, 0.4f, 0), TemplateCell(0.5f, 0f, 0.4f, 0.4f, 0)))),
        )
    }
    @Test fun frameMustBePositiveAndInRange() {
        assertRejected(ok().copy(cells = listOf(TemplateCell(0.1f, 0.1f, 0f, 0.5f, 0))))
        assertRejected(ok().copy(cells = listOf(TemplateCell(-0.6f, 0.1f, 0.5f, 0.5f, 0))))
        assertRejected(ok().copy(cells = listOf(TemplateCell(0.1f, 0.1f, 1.6f, 0.5f, 0))))
    }
    @Test fun colors() {
        assertRejected(ok().copy(background = "red"))
        assertRejected(ok().copy(shapes = listOf(TemplateShape("rect", 0f, 0f, 0.1f, 0.1f, "#12345"))))
        assertEquals(emptyList(), errors(ok().copy(background = "#80FF00AA")))
    }
    @Test fun referencedImagesMustExist() {
        assertRejected(ok().copy(backgroundImage = "bg.png"))
        assertRejected(ok().copy(overlays = listOf(TemplateImage("o.png", 0f, 0f, 1f, 1f))))
        assertEquals(emptyList(), errors(ok().copy(backgroundImage = "bg.png"), setOf("bg.png")))
    }
    @Test fun textIdsUnique() {
        val t = TemplateText("a", "x", 0.1f, 0.7f, 0.8f, 0.1f, 0.05f)
        assertRejected(ok().copy(texts = listOf(t, t)))
    }
    @Test fun textSizeRange() {
        assertRejected(ok().copy(texts = listOf(TemplateText("a", "x", 0.1f, 0.7f, 0.8f, 0.1f, 0.004f))))
        assertRejected(ok().copy(texts = listOf(TemplateText("a", "x", 0.1f, 0.7f, 0.8f, 0.1f, 0.31f))))
    }
    @Test fun enumSets() {
        assertRejected(ok().copy(shapes = listOf(TemplateShape("star", 0f, 0f, 0.1f, 0.1f, "#000000"))))
        assertRejected(ok().copy(texts = listOf(TemplateText("a", "x", 0.1f, 0.7f, 0.8f, 0.1f, 0.05f, align = "justify"))))
        assertRejected(ok().copy(texts = listOf(TemplateText("a", "x", 0.1f, 0.7f, 0.8f, 0.1f, 0.05f, font = "comic"))))
    }

    @Test
    fun resolveReplacesPlaceholders() {
        val ms = 1_700_000_000_000L // 2023-11-14T22:13:20Z
        val out = TemplateText.resolve("{buoi} - {ngay}", "Đám cưới", ms, ZoneOffset.UTC)
        assertEquals("Đám cưới - 14/11/2023", out)
    }
}
