package com.tetherlut.app.template

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.EditJson
import com.tetherlut.edit.render.ExportSizing
import com.tetherlut.edit.template.BuiltInTemplates
import com.tetherlut.edit.template.Template
import com.tetherlut.edit.template.TemplateError
import com.tetherlut.edit.template.TemplateValidator
import com.tetherlut.edit.template.TemplateZip
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

class TemplateEntry(val template: Template, val builtIn: Boolean)

/**
 * Kho mẫu ghép: 10 mẫu dựng sẵn + mẫu thợ nhập từ gói `.zip`, lưu ở `templates/<id>/` (`template.json` + ảnh).
 * [openUri] mở luồng đọc cho một Uri (null = không mở được).
 */
class TemplateStore(
    filesDir: File,
    private val log: (String) -> Unit,
    private val openUri: (Uri) -> InputStream?,
) {
    private val root = File(filesDir, "templates")
    private val lock = Any()
    private var importedCache: List<Template>? = null
    /** Ảnh mẫu đã giải mã, LRU theo thứ tự truy cập, giới hạn theo số byte ([imageBudget]); chỉ dùng trong `synchronized(lock)`. */
    private val images = LinkedHashMap<String, Bitmap>(8, 0.75f, true)
    private var imageBytes = 0L
    private val imageBudget = Runtime.getRuntime().maxMemory() / 16

    /** Tăng mỗi khi nhập / xóa mẫu: màn hình tính khóa ảnh ghép theo mẫu theo dõi để đánh dấu lại "đã đổi". */
    val revision = MutableStateFlow(0)

    private fun putImage(key: String, bmp: Bitmap) {
        images.remove(key)?.let { imageBytes -= it.byteCount }
        images[key] = bmp
        imageBytes += bmp.byteCount
        // Giữ ít nhất ảnh vừa nạp, dù một mình nó vượt ngân sách.
        val it = images.entries.iterator()
        while (imageBytes > imageBudget && images.size > 1 && it.hasNext()) {
            val e = it.next()
            imageBytes -= e.value.byteCount
            it.remove()
        }
    }

    private fun dropImages(prefix: String) {
        val it = images.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.key.startsWith(prefix)) {
                imageBytes -= e.value.byteCount
                it.remove()
            }
        }
    }

    init {
        // Thư mục tạm của lần nhập bị gián đoạn (app chết giữa chừng): dọn khi khởi động.
        root.listFiles()?.filter { it.name.startsWith(TMP) || it.name.startsWith(OLD) }?.forEach { it.deleteRecursively() }
    }

    /** Mẫu dựng sẵn trước, rồi mẫu đã nhập theo tên. */
    fun all(): List<TemplateEntry> =
        BuiltInTemplates.all().map { TemplateEntry(it, true) } + imported().map { TemplateEntry(it, false) }

    /** Đọc gói ở [uri]; hỏng thì ném [TemplateError] và không ghi gì. Trả mẫu đã nhập. */
    suspend fun import(uri: Uri): Template = withContext(Dispatchers.IO) {
        val input = openUri(uri) ?: throw TemplateError("Không mở được gói mẫu.")
        input.use { importFrom(it) }
    }

    /** Như [import] nhưng đọc từ luồng. Đọc xong và kiểm tra xong mới ghi: vào thư mục tạm rồi đổi tên. */
    fun importFrom(input: InputStream): Template {
        val pkg = TemplateZip.read(input)
        val t = pkg.template
        if (BuiltInTemplates.byId(t.id) != null) throw TemplateError("Trùng mã với mẫu có sẵn: ${t.id}")
        synchronized(lock) {
            root.mkdirs()
            val tmp = File(root, TMP + UUID.randomUUID())
            val target = File(root, t.id)
            var old: File? = null
            try {
                if (!tmp.mkdirs()) throw IOException("mkdir ${tmp.path}")
                AtomicFiles.write(File(tmp, "template.json"), EditJson.encodeToString(Template.serializer(), t).toByteArray())
                for ((name, bytes) in pkg.images) AtomicFiles.write(File(tmp, name), bytes)
                if (target.exists()) {
                    old = File(root, OLD + UUID.randomUUID())
                    if (!target.renameTo(old)) throw IOException("rename ${target.path}")
                }
                if (!tmp.renameTo(target)) {
                    old?.renameTo(target)
                    throw IOException("rename ${tmp.path}")
                }
            } catch (e: IOException) {
                tmp.deleteRecursively()
                log("Nhập mẫu ${t.id} thất bại: $e")
                throw TemplateError("Không lưu được mẫu.")
            }
            old?.deleteRecursively()
            importedCache = null
            dropImages("${t.id}/")
            revision.value++
        }
        log("Đã nhập mẫu ${t.id} (${pkg.images.size} ảnh)")
        return t
    }

    /**
     * Dấu vân tay nội dung mẫu: băm JSON của mẫu, thêm tên/cỡ/giờ sửa của các ảnh đi kèm nếu là mẫu nhập. Mẫu nhập lại
     * cùng mã nhưng khác nội dung cho dấu vân tay khác.
     */
    fun fingerprint(t: Template): String {
        val sb = StringBuilder(EditJson.encodeToString(Template.serializer(), t))
        if (BuiltInTemplates.byId(t.id) == null && ID.matches(t.id)) {
            File(root, t.id).listFiles()?.sortedBy { it.name }?.forEach { sb.append('|').append(it.name).append(':').append(it.length()).append(':').append(it.lastModified()) }
        }
        return java.security.MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray())
            .joinToString("") { "%02x".format(it) }.take(16)
    }

    /** Xóa mẫu đã nhập; mẫu dựng sẵn và mã lạ bị bỏ qua. */
    fun delete(id: String) {
        if (BuiltInTemplates.byId(id) != null || !ID.matches(id)) return
        synchronized(lock) {
            File(root, id).deleteRecursively()
            importedCache = null
            dropImages("$id/")
            revision.value++
        }
        log("Đã xóa mẫu $id")
    }

    /** Ảnh [name] (nền / lớp phủ) của mẫu nhập [templateId]; null khi không có hoặc không đọc được. Giữ trong bộ nhớ đệm LRU. */
    fun image(templateId: String, name: String): Bitmap? {
        if (!ID.matches(templateId) || '/' in name || '\\' in name || ".." in name) return null
        val key = "$templateId/$name"
        synchronized(lock) {
            images[key]?.let { if (!it.isRecycled) return it else dropImages(key) }
            val file = File(File(root, templateId), name)
            if (!file.isFile) return null
            val bmp = decode(file) ?: run {
                log("Mẫu $templateId: không đọc được ảnh $name")
                return null
            }
            putImage(key, bmp)
            return bmp
        }
    }

    private fun decode(file: File): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        // Gói nhỏ vẫn có thể chứa ảnh khổng lồ: giải mã thu nhỏ để cạnh dài ≤ 4096.
        val sample = ExportSizing.sampleForMaxEdge(bounds.outWidth, bounds.outHeight, MAX_IMAGE_EDGE)
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    private fun imported(): List<Template> = synchronized(lock) {
        importedCache ?: readImported().also { importedCache = it }
    }

    private fun readImported(): List<Template> {
        val dirs = root.listFiles { f -> f.isDirectory && !f.name.startsWith(".") } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            try {
                val t = EditJson.decodeFromString(Template.serializer(), File(dir, "template.json").readText())
                val names = dir.list()!!.toSet() - "template.json"
                val errors = TemplateValidator.validate(t, names)
                when {
                    t.id != dir.name -> null.also { log("Mẫu ${dir.name}: mã không khớp thư mục, bỏ qua") }
                    BuiltInTemplates.byId(t.id) != null -> null
                    errors.isNotEmpty() -> null.also { log("Mẫu ${dir.name} hỏng, bỏ qua: ${errors.first()}") }
                    else -> t
                }
            } catch (e: Exception) {
                log("Mẫu ${dir.name} không đọc được, bỏ qua: $e")
                null
            }
        }.sortedWith(compareBy<Template, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.id })
    }

    private companion object {
        const val TMP = ".tmp-"
        const val OLD = ".old-"
        const val MAX_IMAGE_EDGE = 4096
        val ID = Regex("[A-Za-z0-9_-]{1,64}")
    }
}
