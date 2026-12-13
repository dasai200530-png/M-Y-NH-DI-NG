package com.tetherlut.edit.qr

/** Vẽ [QrMatrix] thành SVG (một path, mỗi ô đen một đoạn). */
object QrSvg {

    fun render(m: QrMatrix): String {
        val n = m.size
        val sb = StringBuilder()
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ").append(n).append(' ').append(n)
            .append("\" shape-rendering=\"crispEdges\">")
        sb.append("<rect width=\"").append(n).append("\" height=\"").append(n).append("\" fill=\"#fff\"/>")
        sb.append("<path fill=\"#000\" d=\"")
        for (y in 0 until n) for (x in 0 until n) {
            if (m[x, y]) sb.append('M').append(x).append(' ').append(y).append("h1v1h-1z")
        }
        sb.append("\"/></svg>")
        return sb.toString()
    }
}
