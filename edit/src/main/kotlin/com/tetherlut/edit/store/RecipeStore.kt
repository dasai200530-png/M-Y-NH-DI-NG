package com.tetherlut.edit.store

import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.EditJson
import com.tetherlut.edit.EditLayer
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

@Serializable
data class Recipe(val name: String, val layer: EditLayer)

class RecipeStore(private val file: File) {
    private val serializer = ListSerializer(Recipe.serializer())

    fun list(): List<Recipe> =
        runCatching { EditJson.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyList())

    fun save(recipe: Recipe) {
        val all = list()
        val next = if (all.any { it.name == recipe.name }) {
            all.map { if (it.name == recipe.name) recipe else it }
        } else {
            all + recipe
        }
        write(next)
    }

    /** Thêm combo nhận từ người khác: trùng tên thì thêm số, không đè combo của mình. Trả tên đã dùng. */
    fun add(recipe: Recipe): String {
        val names = list().map { it.name }.toSet()
        val name = if (recipe.name !in names) recipe.name else (2..names.size + 2).map { "${recipe.name} ($it)" }.first { it !in names }
        save(recipe.copy(name = name))
        return name
    }

    fun delete(name: String) = write(list().filter { it.name != name })

    private fun write(recipes: List<Recipe>) =
        AtomicFiles.writeText(file, EditJson.encodeToString(serializer, recipes))
}
