package com.tetherlut.edit.render

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams

object RenderKey {
    /** Stable key: entries sorted by [Adjust] name, entries equal to their default omitted. */
    fun of(p: EditParams, lutHash: String?): String {
        val sb = StringBuilder("lut=").append(lutHash ?: "-")
        for (a in Adjust.values().sortedBy { it.name }) {
            val v = p[a]
            if (v != a.default) sb.append(';').append(a.name).append('=').append(v)
        }
        return sb.toString()
    }
}
