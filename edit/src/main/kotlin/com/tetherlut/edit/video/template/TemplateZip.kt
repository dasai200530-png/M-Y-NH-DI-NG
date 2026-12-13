package com.tetherlut.edit.video.template

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class TemplateZipError(message: String) : IOException(message)

/**
 * Đóng gói / mở gói mẫu: template.json + các file nó nhắc tới, nằm phẳng ở gốc zip.
 * Mở gói chỉ nhận đúng các tên file an toàn, giới hạn dung lượng, không bao giờ ghi ra ngoài [dest].
 */
object TemplateZip {
    fun write(dir: File, template: VideoTemplate, out: OutputStream) {
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(VideoTemplate.FILE_NAME))
            zip.write(TemplateRules.encode(template).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            for (name in template.assets.distinct()) {
                val f = File(dir, name)
                if (!TemplateRules.assetNameOk(name) || !f.isFile) continue
                zip.putNextEntry(ZipEntry(name))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /**
     * Giải nén vào [dest] (thư mục trống, đã tạo) và trả mẫu với id [newId].
     * File không được mẫu nhắc tới thì bỏ qua; file mẫu nhắc mà thiếu thì gỡ tham chiếu.
     */
    fun read(input: InputStream, dest: File, newId: String): VideoTemplate {
        var jsonText: String? = null
        var total = 0L
        val written = HashSet<String>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                val name = e.name.substringAfterLast('/')
                if (e.name.contains("..") || e.name.startsWith("/") || e.name.contains('\\')) continue
                if (name == VideoTemplate.FILE_NAME) {
                    val bytes = readLimited(zip, 256 * 1024L)
                    jsonText = bytes.toString(Charsets.UTF_8)
                    continue
                }
                if (!TemplateRules.assetNameOk(name) || name in written) continue
                val target = File(dest, name)
                if (target.canonicalFile.parentFile != dest.canonicalFile) continue
                val n = target.outputStream().use { out -> copyLimited(zip, out, TemplateRules.MAX_ASSET_BYTES) }
                total += n
                if (total > TemplateRules.MAX_ZIP_BYTES) throw TemplateZipError("Gói mẫu quá lớn")
                written.add(name)
            }
        }
        val text = jsonText ?: throw TemplateZipError("Gói không có template.json")
        val raw = try {
            TemplateRules.json.decodeFromString(VideoTemplate.serializer(), text)
        } catch (e: Exception) {
            throw TemplateZipError("template.json bị lỗi")
        }
        val t = TemplateRules.normalize(raw.copy(id = newId))
        fun keep(n: String?) = n?.takeIf { it in written }
        val fixed = t.copy(
            music = keep(t.music),
            musicName = t.musicName.takeIf { keep(t.music) != null },
            frame = keep(t.frame),
            intro = keep(t.intro),
            outro = keep(t.outro),
            slots = t.slots.map { it.copy(overlay = keep(it.overlay)) },
        )
        // Xoá file thừa (không được mẫu dùng).
        val used = fixed.assets.toSet()
        for (n in written) if (n !in used) File(dest, n).delete()
        return fixed
    }

    private fun readLimited(input: InputStream, max: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        copyLimited(input, out, max)
        return out.toByteArray()
    }

    private fun copyLimited(input: InputStream, out: OutputStream, max: Long): Long {
        val buf = ByteArray(64 * 1024)
        var n = 0L
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            n += r
            if (n > max) throw TemplateZipError("Có file trong gói mẫu quá lớn")
            out.write(buf, 0, r)
        }
        return n
    }
}
