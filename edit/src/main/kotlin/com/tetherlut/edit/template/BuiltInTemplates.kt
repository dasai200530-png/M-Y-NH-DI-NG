package com.tetherlut.edit.template

import com.tetherlut.edit.EditJson

/** 10 mẫu dựng sẵn (chỉ hình khối + chữ), đọc từ tài nguyên `templates/<id>.json`. */
object BuiltInTemplates {
    val ids: List<String> = listOf(
        "story-1", "story-2", "story-3", "polaroid", "grid-4",
        "magazine", "filmstrip", "booth-3", "booth-4", "booth-double",
    )

    private val cache: List<Template> by lazy { ids.map(::load) }

    fun all(): List<Template> = cache

    fun byId(id: String): Template? = cache.firstOrNull { it.id == id }

    private fun load(id: String): Template {
        val stream = BuiltInTemplates::class.java.getResourceAsStream("/templates/$id.json")
            ?: error("Thiếu tài nguyên mẫu $id")
        val text = stream.use { it.readBytes().toString(Charsets.UTF_8) }
        return EditJson.decodeFromString(Template.serializer(), text)
    }
}
