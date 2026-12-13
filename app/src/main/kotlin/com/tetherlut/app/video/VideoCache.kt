package com.tetherlut.app.video

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.tetherlut.edit.video.VideoSpec
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Thư mục tạm của video: `jobs/<uuid>` cho mỗi lần dựng, `music/` cho nhạc đã chọn. */
class VideoCache(private val root: File) {
    private val jobsDir get() = File(root, "jobs")
    val musicDir: File get() = File(root, "music")

    fun newJobDir(): File = File(jobsDir, UUID.randomUUID().toString()).also { it.mkdirs() }

    /** Xóa mọi thư mục job trừ [keep]; không đụng tới nhạc. */
    fun sweep(keep: File? = null) {
        val dirs = jobsDir.listFiles() ?: return
        for (d in dirs) if (keep == null || d.canonicalPath != keep.canonicalPath) d.deleteRecursively()
    }

    /** Sao chép nhạc đã chọn vào cache (URI của GetContent có thể hết hạn khi dịch vụ đang dựng). */
    suspend fun importMusic(resolver: ContentResolver, uri: Uri): File = withContext(Dispatchers.IO) {
        val name = displayName(resolver, uri)
        val ext = name?.substringAfterLast('.', "")?.lowercase()?.filter { it.isLetterOrDigit() }?.take(5)
            ?.takeIf { it.isNotEmpty() } ?: "audio"
        musicDir.mkdirs()
        musicDir.listFiles()?.forEach { it.delete() }
        val tmp = File(musicDir, "current.part")
        val dest = File(musicDir, "current.$ext")
        try {
            val input = resolver.openInputStream(uri) ?: throw VideoError("Không đọc được file nhạc")
            input.use { ins ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > VideoSpec.MAX_MUSIC_BYTES) throw VideoError("File nhạc quá lớn (tối đa 100 MB)")
                        out.write(buf, 0, n)
                    }
                }
            }
            if (!tmp.renameTo(dest)) throw VideoError("Không đọc được file nhạc")
            dest
        } finally {
            tmp.delete()
        }
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }
}
