package com.tetherlut.app.video

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.tetherlut.edit.video.template.AssetKind
import com.tetherlut.edit.video.template.BuiltInTemplates
import com.tetherlut.edit.video.template.TemplateRules
import com.tetherlut.edit.video.template.TemplateZip
import com.tetherlut.edit.video.template.TemplateZipError
import com.tetherlut.edit.video.template.VideoTemplate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.util.UUID

/**
 * Kho mẫu video: mẫu dựng sẵn (trong code) + mẫu của người dùng ở `files/video_templates/<id>/`
 * (template.json + PNG/MP3/MP4 của mẫu). Mọi thao tác đĩa chạy trên IO.
 */
class VideoTemplateStore(filesDir: File, private val log: (String) -> Unit) {
    private val root = File(filesDir, "video_templates")
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun dirOf(id: String): File {
        require(TemplateRules.idOk(id))
        return File(root, id)
    }

    fun newId(): String = "u" + UUID.randomUUID().toString().replace("-", "").take(15)

    suspend fun list(): List<VideoTemplate> = withContext(Dispatchers.IO) {
        val own = root.listFiles()?.filter { it.isDirectory && TemplateRules.idOk(it.name) }?.mapNotNull { d ->
            readDir(d)
        }.orEmpty().sortedBy { it.name.lowercase() }
        BuiltInTemplates.all + own
    }

    suspend fun get(id: String): VideoTemplate? = withContext(Dispatchers.IO) {
        BuiltInTemplates.byId(id) ?: if (TemplateRules.idOk(id)) readDir(dirOf(id)) else null
    }

    private fun readDir(d: File): VideoTemplate? {
        val f = File(d, VideoTemplate.FILE_NAME)
        if (!f.isFile) return null
        return TemplateRules.decode(f.readText())?.takeIf { it.id == d.name }
    }

    /** File của một mẫu (null nếu không có hoặc tên không hợp lệ). */
    fun asset(t: VideoTemplate, name: String?): File? {
        if (name == null || t.builtIn || !TemplateRules.assetNameOk(name)) return null
        return File(dirOf(t.id), name).takeIf { it.isFile }
    }

    /** Ghi template.json (ghi file tạm rồi đổi tên) và xoá file không còn dùng. */
    suspend fun save(t: VideoTemplate): VideoTemplate = withContext(Dispatchers.IO) {
        require(!t.builtIn)
        val clean = TemplateRules.normalize(t)
        val dir = dirOf(clean.id).apply { mkdirs() }
        val tmp = File(dir, "template.part")
        tmp.writeText(TemplateRules.encode(clean))
        val dest = File(dir, VideoTemplate.FILE_NAME)
        if (!tmp.renameTo(dest)) {
            dest.delete()
            check(tmp.renameTo(dest)) { "không ghi được mẫu" }
        }
        val used = clean.assets.toSet() + VideoTemplate.FILE_NAME
        dir.listFiles()?.forEach { if (it.name !in used) it.delete() }
        bump()
        clean
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        if (BuiltInTemplates.byId(id) != null) return@withContext
        dirOf(id).deleteRecursively()
        bump()
    }

    /** Sao chép mẫu (cả file) thành mẫu mới của người dùng, chưa lưu tên mới vào đĩa nào khác. */
    suspend fun duplicate(t: VideoTemplate): VideoTemplate = withContext(Dispatchers.IO) {
        val copy = TemplateRules.copyOf(t, newId())
        if (!t.builtIn) {
            val from = dirOf(t.id)
            val to = dirOf(copy.id).apply { mkdirs() }
            for (n in t.assets.distinct()) File(from, n).takeIf { it.isFile }?.copyTo(File(to, n), overwrite = true)
        }
        save(copy)
    }

    /**
     * Chép một file người dùng chọn vào thư mục mẫu [id]; trả tên file mới.
     * Ảnh phải là PNG (cần nền trong suốt), video phải là MP4.
     */
    suspend fun importAsset(resolver: ContentResolver, uri: Uri, id: String, kind: AssetKind): String =
        withContext(Dispatchers.IO) {
            val ext = extensionFor(resolver, uri, kind)
                ?: throw VideoError(
                    when (kind) {
                        AssetKind.IMAGE -> "Chỉ nhận ảnh PNG (nền trong suốt)"
                        AssetKind.AUDIO -> "Chỉ nhận nhạc MP3, M4A, AAC, WAV hoặc OGG"
                        AssetKind.VIDEO -> "Chỉ nhận video MP4"
                    },
                )
            val prefix = when (kind) {
                AssetKind.IMAGE -> "anh"
                AssetKind.AUDIO -> "nhac"
                AssetKind.VIDEO -> "clip"
            }
            val dir = dirOf(id).apply { mkdirs() }
            val name = "$prefix-${UUID.randomUUID().toString().take(8)}.$ext"
            val dest = File(dir, name)
            val input = resolver.openInputStream(uri) ?: throw VideoError("Không đọc được file")
            try {
                input.use { ins -> dest.outputStream().use { out -> copyLimited(ins, out) } }
            } catch (e: Exception) {
                dest.delete()
                throw e
            }
            log("Mẫu video: đã thêm file ${kind.name.lowercase()} (${dest.length() / 1024} KB)")
            name
        }

    private fun copyLimited(ins: java.io.InputStream, out: OutputStream) {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = ins.read(buf)
            if (n < 0) break
            total += n
            if (total > TemplateRules.MAX_ASSET_BYTES) throw VideoError("File quá lớn (tối đa 60 MB)")
            out.write(buf, 0, n)
        }
    }

    private fun extensionFor(resolver: ContentResolver, uri: Uri, kind: AssetKind): String? {
        val type = resolver.getType(uri)?.lowercase()
        val fromType = when (type) {
            "image/png" -> "png"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a"
            "audio/aac", "audio/aac-adts" -> "aac"
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/ogg", "application/ogg" -> "ogg"
            "video/mp4" -> "mp4"
            else -> null
        }
        val fromName = displayName(resolver, uri)?.let { TemplateRules.extensionOf(it) }
        return listOfNotNull(fromType, fromName).firstOrNull { it in kind.extensions }
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    /** Tên hiển thị của file đã chọn (cho tên bài nhạc). */
    suspend fun displayNameOf(resolver: ContentResolver, uri: Uri): String? = withContext(Dispatchers.IO) {
        displayName(resolver, uri)?.substringBeforeLast('.')
    }

    /** Nhập gói mẫu .zip; trả mẫu mới đã lưu. */
    suspend fun importZip(resolver: ContentResolver, uri: Uri): VideoTemplate = withContext(Dispatchers.IO) {
        val id = newId()
        val dir = dirOf(id).apply { mkdirs() }
        try {
            val input = resolver.openInputStream(uri) ?: throw VideoError("Không đọc được gói mẫu")
            val t = input.use { TemplateZip.read(it, dir, id) }
            val saved = save(t)
            log("Mẫu video: đã nhập gói, ${saved.slots.size} ô")
            saved
        } catch (e: TemplateZipError) {
            dir.deleteRecursively()
            throw VideoError(e.message ?: "Gói mẫu bị lỗi")
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    /** Xuất gói mẫu .zip ra nơi người dùng chọn. */
    suspend fun exportZip(resolver: ContentResolver, t: VideoTemplate, uri: Uri) = withContext(Dispatchers.IO) {
        val out = resolver.openOutputStream(uri) ?: throw VideoError("Không ghi được file")
        out.use { TemplateZip.write(if (t.builtIn) root else dirOf(t.id), t, it) }
        log("Mẫu video: đã xuất gói")
    }

    private fun bump() = _revision.update { it + 1 }
}
