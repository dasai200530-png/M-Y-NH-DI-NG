package com.tetherlut.edit.ai

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.AdjustGroup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SuggestionTest {
    private val luts = listOf(
        LutChoice("lut-1", "Kodak Gold", "Film"),
        LutChoice("lut-2", "Soft Pastel", "Tươi"),
    )

    @Test
    fun promptListsAdjustsLutsAndFormat() {
        val p = SuggestionPrompt.build(luts)
        for (a in Adjust.entries) {
            assertTrue(p.contains("${a.name} (${a.min.toInt()}..${a.max.toInt()}): ${a.labelVi}"), a.name)
        }
        assertTrue(p.contains("lut-1 | Kodak Gold | Film"))
        assertTrue(p.contains("lut-2 | Soft Pastel | Tươi"))
        assertTrue(p.contains("\"options\""))
        assertTrue(p.contains("\"explanation\""))
        assertTrue(p.contains("300"))
    }

    @Test
    fun promptCapsLutsAt200() {
        val many = (1..250).map { LutChoice("id$it", "n$it", "g") }
        val p = SuggestionPrompt.build(many)
        assertTrue(p.contains("id200 | n200 | g"))
        assertFalse(p.contains("id201 | n201 | g"))
    }

    @Test
    fun parsesValidOption() {
        val json = """{"options":[{"title":"Ấm áp","explanation":"Tăng nhẹ ấm.","lut":"lut-1","values":{"EXPOSURE":10,"SKIN_SMOOTH":20}}]}"""
        val r = SuggestionParser.parse(json, luts)
        assertEquals(1, r.size)
        assertEquals("Ấm áp", r[0].title)
        assertEquals("lut-1", r[0].lutId)
        assertEquals(mapOf(Adjust.EXPOSURE to 10f, Adjust.SKIN_SMOOTH to 20f), r[0].values)
    }

    @Test
    fun dropsUnknownKeysClampsAndKeepsLutStrength() {
        val json = """{"options":[{"title":"t","explanation":"e","lut":null,"values":{"FOO":5,"EXPOSURE":500,"CONTRAST":-500,"LUT_STRENGTH":70,"SKIN_SMOOTH":-30}}]}"""
        val v = SuggestionParser.parse(json, luts)[0].values
        assertEquals(setOf(Adjust.EXPOSURE, Adjust.CONTRAST, Adjust.LUT_STRENGTH, Adjust.SKIN_SMOOTH), v.keys)
        assertEquals(100f, v[Adjust.EXPOSURE])
        assertEquals(-100f, v[Adjust.CONTRAST])
        assertEquals(70f, v[Adjust.LUT_STRENGTH])
        assertEquals(0f, v[Adjust.SKIN_SMOOTH])
    }

    @Test
    fun allValueGroupsAccepted() {
        val groups = Adjust.entries.map { it.group }.toSet()
        assertTrue(groups.all { it in setOf(AdjustGroup.COLOR, AdjustGroup.BEAUTY, AdjustGroup.EFFECT) })
        val json = """{"options":[{"title":"t","explanation":"e","lut":null,"values":{"VIGNETTE":-20,"GRAIN":10}}]}"""
        assertEquals(2, SuggestionParser.parse(json, luts)[0].values.size)
    }

    @Test
    fun lutMatchedByNameCaseInsensitiveElseNull() {
        val byName = """{"options":[{"title":"t","explanation":"e","lut":"kodak gold","values":{}}]}"""
        assertEquals("lut-1", SuggestionParser.parse(byName, luts)[0].lutId)
        val unknown = """{"options":[{"title":"t","explanation":"e","lut":"nope","values":{"EXPOSURE":5}}]}"""
        assertNull(SuggestionParser.parse(unknown, luts)[0].lutId)
    }

    @Test
    fun truncatesTitleAndExplanation() {
        val json = """{"options":[{"title":"${"a".repeat(80)}","explanation":"${"b".repeat(500)}","lut":"lut-2","values":{}}]}"""
        val o = SuggestionParser.parse(json, luts)[0]
        assertEquals(40, o.title.length)
        assertEquals(300, o.explanation.length)
    }

    @Test
    fun dropsOptionsWithNoLutAndNoValuesAndTakesMax3() {
        val opt = """{"title":"t","explanation":"e","lut":"lut-1","values":{}}"""
        val empty = """{"title":"x","explanation":"e","lut":"zzz","values":{"BAD":1}}"""
        val json = """{"options":[$empty,$opt,$opt,$opt,$opt]}"""
        val r = SuggestionParser.parse(json, luts)
        assertEquals(3, r.size)
        assertTrue(r.none { it.title == "x" })
    }

    @Test
    fun badInputThrowsBadResponse() {
        listOf(
            "not json",
            """{"options":[]}""",
            """{"nothing":1}""",
            """{"options":[{"title":"t","explanation":"e","lut":"zzz","values":{"BAD":1}}]}""",
            """[1,2]""",
            """{"options":{"a":1}}""",
            """{"options":"x"}""",
            """{"options":["x",1,null]}""",
            """{"options":[{"title":"t","explanation":"e","lut":null,"values":[1,2]}]}""",
            """{"options":[{"title":"t","explanation":"e","lut":null,"values":"x"}]}""",
            """{"options":[{"title":"t","explanation":"e","lut":null,"values":{"EXPOSURE":"10"}}]}""",
            """{"options":[{"title":"t","explanation":"e","lut":null,"values":{"EXPOSURE":[1]}}]}""",
            """{"options":[{"title":{"a":1},"explanation":[1],"lut":{"a":1},"values":{}}]}""",
        ).forEach { j ->
            assertFailsWith<GeminiError.BadResponse>(j) { SuggestionParser.parse(j, luts) }
        }
    }
}
