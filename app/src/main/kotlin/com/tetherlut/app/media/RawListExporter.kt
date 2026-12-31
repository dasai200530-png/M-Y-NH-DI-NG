package com.tetherlut.app.media

import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object RawListExporter {
    private const val BOM = "\uFEFF"
    private const val EOL = "\r\n"
    private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun csv(session: Session, lutName: (String) -> String?, zone: ZoneId): String {
        val sb = StringBuilder(BOM).append("anh_da_luu,raw,gio_chup,lut,canh").append(EOL)
        val saved = session.photos.values.filter { it.saved != null }.sortedWith(compareBy({ it.captureTimeMs }, { it.id }))
        for (p in saved) {
            val lutId = SessionOps.resolvedParams(session, p.id).lutId
            val lut = when (lutId) {
                null -> ""
                else -> lutName(lutId) ?: "(đã xóa)"
            }
            val scene = SessionOps.sceneOf(session, p.id).name
            val time = TIME.format(Instant.ofEpochMilli(p.captureTimeMs).atZone(zone))
            sb.append(
                listOf(ExportNaming.fileName(p.displayName), p.rawFileName.orEmpty(), time, lut, scene)
                    .joinToString(",") { quote(it) },
            ).append(EOL)
        }
        return sb.toString()
    }

    private fun quote(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}
