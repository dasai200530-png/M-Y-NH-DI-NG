package com.tetherlut.edit.render

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.AdjustGroup
import com.tetherlut.edit.EditParams

object RenderKey {
    /**
     * Phiên bản thuật toán làm đẹp, tăng khi cùng thông số cho ra ảnh khác: ảnh đã Lưu bằng bản cũ hiện "Lưu lại", ảnh thu
     * nhỏ được dựng lại. 2 = nội suy Catmull-Rom, mặt nạ kéo riêng, giữ vân da (12/2026).
     */
    const val BEAUTY_ALGORITHM = 2

    /**
     * Stable key: entries sorted by [Adjust] name, entries equal to their default omitted.
     * Per-face overrides are appended sorted by face then name. [analysisKey] only counts when
     * at least one BEAUTY value (or BG_BLUR) is non-default, so color-only keys never change.
     */
    fun of(p: EditParams, lutHash: String?, analysisKey: String? = null): String {
        val sb = StringBuilder("lut=").append(lutHash ?: "-")
        for (a in Adjust.entries.sortedBy { it.name }) {
            val v = p[a]
            if (v != a.default) sb.append(';').append(a.name).append('=').append(v)
        }
        // BG_BLUR needs the person mask (analysis) just like the beauty items; the other effects do not.
        var beauty = Adjust.beauty.any { p[it] != it.default } || p[Adjust.BG_BLUR] != Adjust.BG_BLUR.default
        for (face in p.faces.keys.sorted()) {
            val m = p.faces.getValue(face)
            for (a in m.keys.sortedBy { it.name }) {
                val v = m.getValue(a)
                if (v == a.default && v == p[a]) continue
                if (a.group == AdjustGroup.BEAUTY && v != a.default) beauty = true
                sb.append(";face").append(face).append('.').append(a.name).append('=').append(v)
            }
        }
        for (person in p.people.keys.sorted()) {
            val m = p.people.getValue(person)
            for (a in m.keys.sortedBy { it.name }) {
                val v = m.getValue(a)
                if (v == a.default && v == p[a]) continue
                if (v != a.default) beauty = true
                sb.append(";person").append(person).append('.').append(a.name).append('=').append(v)
            }
        }
        if (p.pushes.isNotEmpty() || p.restores.isNotEmpty()) beauty = true
        p.legStart?.let { sb.append(";legStart=").append(it) }
        val locals = p.locals.map { it.clamped() }.filter { it.active }
        if (locals.isNotEmpty()) sb.append(";local=").append(locals.joinToString("|") { it.key })
        p.activeCrop?.let { sb.append(';').append(it.key) }
        if (p.pushes.isNotEmpty()) {
            sb.append(";push=").append(p.pushes.joinToString("|") { "${it.cx},${it.cy},${it.r},${it.vx},${it.vy}" })
        }
        if (p.restores.isNotEmpty()) {
            sb.append(";restore=").append(p.restores.joinToString("|") { "${it.cx},${it.cy},${it.r}" })
        }
        if (p.patches.isNotEmpty()) {
            sb.append(";patch=").append(p.patches.joinToString("|") { "${it.id},${it.x},${it.y},${it.w},${it.h}" })
        }
        if (beauty && analysisKey != null) sb.append(";algo=").append(BEAUTY_ALGORITHM).append(";analysis=").append(analysisKey)
        return sb.toString()
    }
}
