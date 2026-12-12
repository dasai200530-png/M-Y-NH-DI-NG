package com.tetherlut.edit.quality

import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.EditJson
import java.io.File

/** `quality.json` trong thư mục phiên; hỏng hoặc thiếu → [QualityData] rỗng. */
class QualityStore(private val sessionDir: File) {
    private val file get() = File(sessionDir, "quality.json")

    @Synchronized
    fun load(): QualityData = try {
        EditJson.decodeFromString(QualityData.serializer(), file.readText())
    } catch (_: Exception) {
        QualityData()
    }

    @Synchronized
    fun update(f: (QualityData) -> QualityData) {
        AtomicFiles.writeText(file, EditJson.encodeToString(QualityData.serializer(), f(load())))
    }
}
