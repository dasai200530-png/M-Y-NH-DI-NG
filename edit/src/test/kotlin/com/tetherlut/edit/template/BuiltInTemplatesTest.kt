package com.tetherlut.edit.template

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BuiltInTemplatesTest {
    @Test
    fun tenValidTemplatesWithUniqueIds() {
        val all = BuiltInTemplates.all()
        assertEquals(10, all.size)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(BuiltInTemplates.ids, all.map { it.id })
        all.forEach { assertEquals(emptyList(), TemplateValidator.validate(it, emptySet()), it.id) }
    }

    @Test
    fun builtInsUseNoImages() {
        BuiltInTemplates.all().forEach { assertTrue(it.overlays.isEmpty() && it.backgroundImage == null, it.id) }
    }

    @Test
    fun boothDoubleHasSixCellsAndThreeSlots() {
        val t = BuiltInTemplates.byId("booth-double")!!
        assertEquals(6, t.cells.size)
        assertEquals(setOf(0, 1, 2), t.cells.map { it.slot }.toSet())
        assertEquals(1200, t.width)
        assertEquals(1800, t.height)
    }

    @Test
    fun categoriesAndSizes() {
        val by = BuiltInTemplates.all().associateBy { it.id }
        listOf("story-1", "story-2", "story-3").forEach { assertEquals("Story", by.getValue(it).category) }
        listOf("booth-3", "booth-4", "booth-double").forEach { assertEquals("Photobooth", by.getValue(it).category) }
        listOf("polaroid", "grid-4", "magazine", "filmstrip").forEach { assertEquals("Khung", by.getValue(it).category) }
        assertEquals(3, by.getValue("booth-3").cells.size)
        assertEquals(4, by.getValue("booth-4").cells.size)
        assertEquals(600 to 1800, by.getValue("booth-3").let { it.width to it.height })
        assertEquals("script", by.getValue("polaroid").texts.first().font)
        assertEquals("serif", by.getValue("magazine").texts.first().font)
    }
}
