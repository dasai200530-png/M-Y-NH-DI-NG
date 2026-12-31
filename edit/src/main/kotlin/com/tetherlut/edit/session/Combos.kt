package com.tetherlut.edit.session

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.effects.LocalMath
import com.tetherlut.edit.resolve

/** Phần của một combo mà người dùng chọn được khi lưu. Màu và các thanh chung thì luôn có. */
enum class ComboPart(val labelVi: String) {
    LOCALS("Chỉnh theo vùng"),
    PEOPLE("Riêng từng người"),
    CROP("Khung cắt"),
}

/**
 * Combo: bộ chỉnh đã lưu, một chạm là áp cho ảnh đang sửa, rồi vẫn chỉnh tay tiếp được. Combo giữ LUT, mọi thanh chung,
 * vùng chỉnh, chỉnh riêng từng mặt / từng người, điểm chân và khung cắt. Cọ đẩy, chấm phục hồi, chấm mụn và xóa vật thì
 * không: chúng là điểm ảnh của đúng tấm đó, áp sang ảnh khác là hỏng hình ([leftOut] cho biết để nói với người dùng).
 * Gắn combo vào ảnh mới về: xem [NextPhoto].
 */
object Combos {
    /** Màu và các thanh chung đang thấy trên ảnh [photoId] (công thức buổi + cảnh + ảnh). */
    fun look(s: Session, photoId: String): EditLayer {
        val p = SessionOps.resolvedParams(s, photoId)
        return EditLayer(lutId = p.lutId?.let { LutRef.Use(it) } ?: LutRef.None, values = p.values)
    }

    /** Combo từ những gì đang thấy trên ảnh [photoId], gồm các phần [parts]. */
    fun capture(s: Session, photoId: String, parts: Set<ComboPart> = ComboPart.entries.toSet()): EditLayer {
        val p = SessionOps.resolvedParams(s, photoId)
        val people = ComboPart.PEOPLE in parts
        return look(s, photoId).copy(
            faces = if (people) p.faces else emptyMap(),
            people = if (people) p.people else emptyMap(),
            legStart = p.legStart.takeIf { people || p[Adjust.LEG_LENGTHEN] != 0f },
            crop = p.activeCrop.takeIf { ComboPart.CROP in parts },
            locals = if (ComboPart.LOCALS in parts) p.locals.map { it.copy(fromCombo = false) } else emptyList(),
        )
    }

    /** Các phần chọn được mà ảnh [photoId] đang có. */
    fun partsOf(s: Session, photoId: String): List<ComboPart> {
        val p = SessionOps.resolvedParams(s, photoId)
        return ComboPart.entries.filter {
            when (it) {
                ComboPart.LOCALS -> p.locals.isNotEmpty()
                ComboPart.PEOPLE -> p.faces.isNotEmpty() || p.people.isNotEmpty()
                ComboPart.CROP -> p.activeCrop != null
            }
        }
    }

    /** Tên các thao tác của ảnh [photoId] mà combo không mang theo được. */
    fun leftOut(s: Session, photoId: String): List<String> {
        val p = SessionOps.resolvedParams(s, photoId)
        return buildList {
            if (p.pushes.isNotEmpty()) add("cọ đẩy")
            if (p.restores.isNotEmpty()) add("cọ phục hồi")
            if (p.patches.isNotEmpty()) add("chấm mụn, xóa vật")
        }
    }

    /** Combo [layer] có gì ngoài màu và các thanh chung, để ghi dưới tên combo. */
    fun extras(layer: EditLayer): List<String> = buildList {
        if (layer.locals.isNotEmpty()) add("${layer.locals.size} vùng")
        if (layer.faces.isNotEmpty() || layer.people.isNotEmpty()) add("từng người")
        if (layer.crop != null) add("khung cắt")
    }

    /**
     * Áp [combo] cho lớp riêng của ảnh [photoId] thành một mục lịch sử. Thanh nào bậc trên (buổi, cảnh) có chỉnh
     * mà combo không có thì đưa về mặc định, để ảnh trông đúng như lúc lưu combo. Vùng tự thêm trên ảnh, nét đẩy, vùng
     * xóa vẫn giữ; những gì combo trước mang tới thì thay.
     */
    fun apply(s: Session, photoId: String, combo: EditLayer): Session =
        SessionOps.edit(s, EditTarget.PHOTO, photoId) { layer -> withCombo(s, photoId, layer, combo) }

    private fun withCombo(s: Session, photoId: String, layer: EditLayer, combo: EditLayer): EditLayer {
        val above = resolve(s.recipeLayer, SessionOps.sceneOf(s, photoId).layer)
        val reset = (above.values.keys - combo.values.keys).associateWith { it.default }
        val brought = combo.locals.take(LocalMath.MAX_LOCALS).map { it.copy(fromCombo = true) }
        val locals = layer.locals.filter { !it.fromCombo }.take(LocalMath.MAX_LOCALS - brought.size) + brought
        val own = combo.faces.isNotEmpty() || combo.people.isNotEmpty()
        val clear = !own && layer.fromCombo
        return layer.copy(
            lutId = combo.lutId ?: layer.lutId,
            values = reset + combo.values,
            faces = if (own) combo.faces else if (clear) emptyMap() else layer.faces,
            people = if (own) combo.people else if (clear) emptyMap() else layer.people,
            legStart = combo.legStart ?: layer.legStart.takeUnless { layer.fromCombo },
            crop = combo.crop ?: layer.crop,
            locals = locals,
            ownLocals = locals.isEmpty() && above.locals.isNotEmpty(),
            fromCombo = own || combo.legStart != null,
        )
    }
}
