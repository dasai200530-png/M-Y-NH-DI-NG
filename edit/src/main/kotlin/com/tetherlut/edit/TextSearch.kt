package com.tetherlut.edit

import java.text.Normalizer

object TextSearch {
    private val combining = Regex("\\p{Mn}+")
    private val spaces = Regex("\\s+")

    /** Bỏ dấu tiếng Việt (kể cả đ/Đ), chữ thường, gộp khoảng trắng, cắt hai đầu. */
    fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(combining, "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
            .lowercase()
            .replace(spaces, " ")
            .trim()

    fun matches(query: String, text: String): Boolean = normalize(text).contains(normalize(query))
}
