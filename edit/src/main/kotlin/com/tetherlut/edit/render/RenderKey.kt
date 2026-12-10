package com.tetherlut.edit.render

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.AdjustGroup
import com.tetherlut.edit.EditParams

object RenderKey {
    /**
     * Stable key: entries sorted by [Adjust] name, entries equal to their default omitted.
     * Per-face overrides are appended sorted by face then name. [analysisKey] only counts when
     * at least one BEAUTY value is non-default, so color-only keys never change.
     */
    fun of(p: EditParams, lutHash: String?, analysisKey: String? = null): String {
        val sb = StringBuilder("lut=").append(lutHash ?: "-")
        for (a in Adjust.entries.sortedBy { it.name }) {
            val v = p[a]
            if (v != a.default) sb.append(';').append(a.name).append('=').append(v)
        }
        var beauty = Adjust.beauty.any { p[it] != it.default }
        for (face in p.faces.keys.sorted()) {
            val m = p.faces.getValue(face)
            for (a in m.keys.sortedBy { it.name }) {
                val v = m.getValue(a)
                if (v == a.default && v == p[a]) continue
                if (a.group == AdjustGroup.BEAUTY && v != a.default) beauty = true
                sb.append(";face").append(face).append('.').append(a.name).append('=').append(v)
            }
        }
        if (beauty && analysisKey != null) sb.append(";analysis=").append(analysisKey)
        return sb.toString()
    }
}
