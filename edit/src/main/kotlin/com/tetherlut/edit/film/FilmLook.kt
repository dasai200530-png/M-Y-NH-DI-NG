package com.tetherlut.edit.film

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.LiveSkin
import com.tetherlut.edit.resolve

/**
 * Màu của phim từ một bộ chỉnh ảnh (combo). Video dùng được LUT, chỉnh màu, HSL, hiệu ứng tính riêng từng điểm
 * ảnh và phần làm đẹp da, răng, mắt ([LiveSkin]). Bóp mặt và dáng bị bỏ qua vì sai một chút giữa hai khung là nền rung theo;
 * xóa phông, ánh sáng lan, viền sáng, rõ nét và khử mờ cần bản làm mờ của từng khung nên cũng bị bỏ qua ([dropped] cho biết để nói với người dùng).
 */
object FilmLook {
    private val NEEDS_BLUR = setOf(Adjust.BG_BLUR, Adjust.BLOOM, Adjust.HALATION, Adjust.CLARITY)
    private val usable: Set<Adjust> = (Adjust.color + Adjust.effects + LiveSkin.ADJUSTS).toSet() - NEEDS_BLUR

    /** Thanh chỉnh màu và hiệu ứng dùng được cho video, theo thứ tự hiện trên màn hình (HSL tách riêng). */
    val basic: List<Adjust> = Adjust.basicColor.filter { it in usable && it != Adjust.LUT_STRENGTH }
    val beauty: List<Adjust> = LiveSkin.ADJUSTS
    val effects: List<Adjust> = Adjust.effects.filter { it in usable }

    private fun works(a: Adjust, v: Float) = a in usable && !(a == Adjust.DEHAZE && v > 0f)

    fun params(layer: EditLayer): EditParams =
        resolve(EditLayer(lutId = layer.lutId, values = layer.values.filter { (a, v) -> works(a, v) }))

    /** Các mục của [layer] đang khác mặc định mà video không dùng được. */
    fun dropped(layer: EditLayer): List<Adjust> = layer.values.filter { (a, v) -> v != a.default && !works(a, v) }.keys.sorted()

    fun note(layer: EditLayer): String? {
        val all = (if (layer.locals.isEmpty()) emptyList() else listOf("Chỉnh theo vùng")) + dropped(layer).map { it.labelVi }
        if (all.isEmpty()) return null
        val names = all.take(3).joinToString(", ") + if (all.size > 3) " và ${all.size - 3} mục khác" else ""
        return "Video không dùng được: $names (chỉ có tác dụng với ảnh)."
    }
}
