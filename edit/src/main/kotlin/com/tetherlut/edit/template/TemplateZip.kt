package com.tetherlut.edit.template

import com.tetherlut.edit.EditJson
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

class TemplateError(message: String) : Exception(message)

class TemplatePackage(val template: Template, val images: Map<String, ByteArray>)

/** Đọc gói mẫu `.zip` của thợ vào bộ nhớ. Không ghi gì ra đĩa; mọi giới hạn được đếm theo byte thật khi đọc. */
object TemplateZip {
    const val MAX_ZIP_BYTES = 20L * 1024 * 1024
    const val MAX_ENTRIES = 40
    const val MAX_ENTRY_BYTES = 8 * 1024 * 1024
    const val MAX_TOTAL_BYTES = 40L * 1024 * 1024
    private val IMAGE_EXT = setOf("png", "jpg", "jpeg", "webp")

    /** Đếm byte nén đã đọc; vượt giới hạn thì ném [TemplateError]. */
    private class LimitedInput(input: InputStream) : FilterInputStream(input) {
        private var count = 0L
        private fun add(n: Int) {
            if (n > 0) {
                count += n
                if (count > MAX_ZIP_BYTES) throw TemplateError("Gói mẫu lớn quá 20 MB.")
            }
        }
        override fun read(): Int = super.read().also { if (it >= 0) add(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { add(it) }
        override fun skip(n: Long): Long = super.skip(n).also { add(it.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) }
    }

    fun read(input: InputStream): TemplatePackage {
        try {
            return readChecked(input)
        } catch (e: TemplateError) {
            throw e
        } catch (e: ZipException) {
            throw TemplateError("Tệp không phải gói .zip hợp lệ.")
        } catch (e: IOException) {
            throw TemplateError("Không đọc được gói mẫu.")
        } catch (e: OutOfMemoryError) {
            throw TemplateError("Gói mẫu quá lớn để đọc.")
        }
    }

    private fun readChecked(input: InputStream): TemplatePackage {
        val files = LinkedHashMap<String, ByteArray>()
        var total = 0L
        var entries = 0
        ZipInputStream(LimitedInput(input)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++entries > MAX_ENTRIES) throw TemplateError("Gói mẫu có quá $MAX_ENTRIES mục.")
                val name = entry.name
                if (name.isEmpty() || '/' in name || '\\' in name || ".." in name) {
                    throw TemplateError("Tên mục '$name' trong gói không hợp lệ.")
                }
                val ext = name.substringAfterLast('.', "").lowercase()
                if (name != "template.json" && ext !in IMAGE_EXT) {
                    throw TemplateError("Mục '$name' không được phép: chỉ nhận template.json và ảnh png/jpg/webp.")
                }
                if (name in files) throw TemplateError("Mục '$name' bị trùng trong gói.")
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var size = 0
                while (true) {
                    val n = zip.read(buf)
                    if (n < 0) break
                    size += n
                    total += n
                    if (size > MAX_ENTRY_BYTES) throw TemplateError("Mục '$name' giải nén lớn quá 8 MB.")
                    if (total > MAX_TOTAL_BYTES) throw TemplateError("Gói mẫu giải nén lớn quá 40 MB.")
                    out.write(buf, 0, n)
                }
                files[name] = out.toByteArray()
            }
        }
        val json = files.remove("template.json") ?: throw TemplateError("Gói thiếu tệp template.json.")
        val template = try {
            EditJson.decodeFromString(Template.serializer(), json.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            throw TemplateError("template.json sai định dạng.")
        }
        val errors = TemplateValidator.validate(template, files.keys)
        if (errors.isNotEmpty()) throw TemplateError(errors.first())
        return TemplatePackage(template, files)
    }
}
