package com.tetherlut.edit.film

import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.EditJson
import java.io.File

/** Phim đang dựng của một Buổi: `film/project.json` và tệp nhạc đã nạp, nằm trong thư mục Buổi nên xóa Buổi là xóa theo. */
class FilmStore(sessionDir: File) {
    val dir = File(sessionDir, "film")
    private val file = File(dir, "project.json")

    fun load(): FilmProject =
        runCatching { EditJson.decodeFromString(FilmProject.serializer(), file.readText()) }.getOrDefault(FilmProject())

    fun save(p: FilmProject) = AtomicFiles.writeText(file, EditJson.encodeToString(FilmProject.serializer(), p))

    fun musicFile(m: FilmMusic?): File? = m?.file?.let { File(dir, File(it).name) }?.takeIf { it.isFile }

    /** Xóa các tệp nhạc [p] không dùng. Chỉ gọi khi mới mở phim: đang dựng thì hoàn tác còn cần tới bài cũ. */
    fun sweep(p: FilmProject) {
        dir.listFiles { f -> f.name.startsWith("music-") && f.name != p.music?.file }?.forEach { it.delete() }
    }

    /** Chép nhạc vào thư mục phim; trả tên tệp. [stamp] để bài mới không trùng tên bài đang dùng. */
    fun adoptMusic(from: File, stamp: Long): String {
        dir.mkdirs()
        val target = File(dir, "music-$stamp.${from.extension.ifEmpty { "audio" }}")
        try {
            from.copyTo(target, overwrite = true)
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        return target.name
    }
}
