package com.tetherlut.edit.ai

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.AdjustGroup
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

data class LutChoice(val id: String, val name: String, val group: String)

data class SuggestionOption(
    val title: String,
    val explanation: String,
    val lutId: String?,
    val values: Map<Adjust, Float>,
)

object SuggestionPrompt {
    const val MAX_LUTS = 200

    fun build(luts: List<LutChoice>): String = buildString {
        appendLine("Bạn là chuyên gia chỉnh màu ảnh. Hãy xem ảnh đính kèm và gợi ý 1 đến 3 phương án chỉnh ảnh cho tự nhiên, đẹp, không chỉnh quá tay.")
        appendLine("Mỗi phương án có thể chọn một LUT trong danh sách và/hoặc đặt giá trị cho các thông số dưới đây (tất cả áp dụng ở mức cả ảnh).")
        appendLine()
        appendLine("Thông số (TÊN (nhỏ nhất..lớn nhất): ý nghĩa):")
        for (a in Adjust.entries) {
            appendLine("${a.name} (${a.min.toInt()}..${a.max.toInt()}): ${a.labelVi}")
        }
        appendLine()
        appendLine("Danh sách LUT (id | tên | nhóm), chỉ được chọn id có trong danh sách:")
        luts.take(MAX_LUTS).forEach { appendLine("${it.id} | ${it.name} | ${it.group}") }
        appendLine()
        appendLine("Chỉ trả về JSON đúng dạng sau, không thêm chữ nào khác:")
        appendLine("""{"options":[{"title":"tên ngắn","explanation":"giải thích tiếng Việt, tối đa 300 ký tự","lut":"<id hoặc null>","values":{"EXPOSURE":10}}]}""")
        appendLine("Giải thích bằng tiếng Việt, tự nhiên, tối đa 300 ký tự. Chỉ dùng tên thông số ở trên, giá trị trong khoảng cho phép.")
    }
}

object SuggestionParser {
    private val ALLOWED_GROUPS = setOf(AdjustGroup.COLOR, AdjustGroup.BEAUTY, AdjustGroup.EFFECT)
    private const val MAX_OPTIONS = 3
    private const val MAX_TITLE = 40
    private const val MAX_EXPLANATION = 300

    fun parse(json: String, luts: List<LutChoice>): List<SuggestionOption> {
        val root = try {
            Json.parseToJsonElement(json)
        } catch (e: SerializationException) {
            throw GeminiError.BadResponse("suggestion not json")
        } catch (e: IllegalArgumentException) {
            throw GeminiError.BadResponse("suggestion not json")
        }
        val options = (root as? JsonObject)?.get("options") as? JsonArray
            ?: throw GeminiError.BadResponse("suggestion has no options")
        val result = options.mapNotNull { (it as? JsonObject)?.let { o -> option(o, luts) } }.take(MAX_OPTIONS)
        if (result.isEmpty()) throw GeminiError.BadResponse("suggestion has no usable option")
        return result
    }

    private fun option(o: JsonObject, luts: List<LutChoice>): SuggestionOption? {
        val lutId = matchLut(o["lut"], luts)
        val values = LinkedHashMap<Adjust, Float>()
        (o["values"] as? JsonObject)?.forEach { (k, v) ->
            val adjust = Adjust.entries.firstOrNull { it.name == k } ?: return@forEach
            if (adjust != Adjust.LUT_STRENGTH && adjust.group !in ALLOWED_GROUPS) return@forEach
            val d = (v as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: return@forEach
            if (d.isNaN()) return@forEach
            values[adjust] = d.toFloat().coerceIn(adjust.min, adjust.max)
        }
        if (lutId == null && values.isEmpty()) return null
        return SuggestionOption(
            title = (o["title"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim().take(MAX_TITLE),
            explanation = (o["explanation"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim().take(MAX_EXPLANATION),
            lutId = lutId,
            values = values,
        )
    }

    private fun matchLut(el: kotlinx.serialization.json.JsonElement?, luts: List<LutChoice>): String? {
        if (el == null || el is JsonNull) return null
        val s = (el as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return (luts.firstOrNull { it.id == s } ?: luts.firstOrNull { it.name.equals(s, ignoreCase = true) })?.id
    }
}
