package com.tetherlut.edit.store

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class RecipeStoreTest {
    private val file = Files.createTempDirectory("recipes").resolve("recipes.json").toFile()

    @Test
    fun saveReplaceDeleteAndReload() {
        val store = RecipeStore(file)
        val a = Recipe("A", EditLayer().with(Adjust.EXPOSURE, 10f))
        val b = Recipe("B", EditLayer())
        store.save(a)
        store.save(b)
        assertEquals(listOf(a, b), RecipeStore(file).list())
        val a2 = Recipe("A", EditLayer().with(Adjust.CONTRAST, 5f))
        store.save(a2)
        assertEquals(listOf(a2, b), RecipeStore(file).list())
        store.delete("A")
        assertEquals(listOf(b), RecipeStore(file).list())
    }

    @Test
    fun missingFileIsEmpty() {
        assertEquals(emptyList(), RecipeStore(file).list())
    }

    @Test
    fun settingsClampAndDefaults() {
        val sf = file.resolveSibling("settings.json")
        val store = SettingsStore(sf)
        assertEquals(Settings(), store.get())
        store.update { it.copy(sceneGapMinutes = 500, activeSessionId = "x") }
        assertEquals(Settings(120, "x"), SettingsStore(sf).get())
        store.update { it.copy(sceneGapMinutes = 0) }
        assertEquals(1, store.get().sceneGapMinutes)
    }
}
