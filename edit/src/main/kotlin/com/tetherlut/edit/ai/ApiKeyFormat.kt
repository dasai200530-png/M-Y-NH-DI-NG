package com.tetherlut.edit.ai

/**
 * Format check for a pasted API key. Only printable ASCII without spaces (0x21..0x7E) is accepted: anything else
 * (zero-width chars, control chars, inner spaces) would make the HTTP header invalid.
 */
object ApiKeyFormat {
    /** Trims [raw] and returns it if valid, else null. */
    fun normalize(raw: String): String? {
        val key = raw.trim()
        return if (key.isNotEmpty() && key.all { it.code in 0x21..0x7E }) key else null
    }
}
