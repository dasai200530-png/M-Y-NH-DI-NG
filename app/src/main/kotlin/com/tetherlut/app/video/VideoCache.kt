package com.tetherlut.app.video

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.tetherlut.edit.music.Song
import com.tetherlut.edit.video.VideoSpec
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Thư mục tạm của video: `jobs/<uuid>` cho mỗi lần dựng, `music/` cho nhạc đã chọn. */
class VideoCache(private val root: File) {
    private val songLock = Mutex()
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
        val input = resolver.openInputStream(uri) ?: throw VideoError("Không đọc được file nhạc")
        copyMusic(input, ext)
    }

    /**
     * Chép [input] vào file tạm rồi đổi tên thành `current.<ext>`; chỉ sau khi thành công mới xóa
     * các `current.*` cũ khác tên. Lỗi thì file nhạc cũ còn nguyên.
     */
    internal fun copyMusic(input: java.io.InputStream, ext: String, maxBytes: Long = VideoSpec.MAX_MUSIC_BYTES): File {
        musicDir.mkdirs()
        val tmp = File(musicDir, "import.part")
        val dest = File(musicDir, "current.$ext")
        try {
            input.use { ins ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) throw VideoError("File nhạc quá lớn (tối đa 100 MB)")
                        out.write(buf, 0, n)
                    }
                }
            }
            // Giữ file cũ an toàn đến phút cuối; chỉ khi renameTo không ghi đè được mới xóa rồi đổi tên lại.
            if (!tmp.renameTo(dest)) {
                dest.delete()
                if (!tmp.renameTo(dest)) throw VideoError("Không đọc được file nhạc")
            }
            musicDir.listFiles()?.forEach { if (it.name != dest.name) it.delete() }
            return dest
        } finally {
            tmp.delete()
        }
    }

    /** File WAV của một bài có sẵn, đủ dài [ms], để nghe thử. Chỉ giữ một file. */
    suspend fun song(song: Song, ms: Int): File = songLock.withLock {
        val dir = File(root, "songs")
        val file = File(dir, "${song.id}-$ms.wav")
        if (file.isFile) return@withLock file
        val wav = withContext(Dispatchers.Default) { song.wav(ms) }
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            dir.listFiles()?.forEach { it.delete() }
            val tmp = File(dir, "song.part")
            tmp.writeBytes(wav)
            check(tmp.renameTo(file)) { "không ghi được nhạc" }
        }
        file
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }
}
