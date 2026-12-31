package com.tetherlut.edit.store

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditJson
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.crop.PhotoCrop
import com.tetherlut.edit.effects.LocalMath
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Tệp nhận được không dùng được; [messageVi] nói vì sao. */
class SharedFileException(val messageVi: String) : Exception(messageVi)

/** Thứ có trong một tệp người dùng mở bằng app. */
sealed interface SharedFile {
    /** Một combo kèm LUT của nó ([lut] = nội dung .cube, null khi combo không dùng LUT). */
    class Combo(val recipe: Recipe, val lutName: String?, val lut: ByteArray?) : SharedFile

    /** Một tệp .cube. */
    class Cube(val bytes: ByteArray) : SharedFile

    /** Tệp .zip có LUT .cube bên trong. */
    class CubeZip(val bytes: ByteArray) : SharedFile

    companion object {
        const val EXTENSION = "tetherlut"
        const val MAX_BYTES = 64 * 1024 * 1024
        private const val FORMAT = 1
        private const val COMBO = "combo.json"
        private const val LUT = "lut.cube"
        private const val MAX_JSON = 4 * 1024 * 1024

        /** Tệp combo để gửi cho người khác. Nét đẩy, vết vá gắn với đúng một tấm ảnh nên không bao giờ gửi kèm. */
        fun writeCombo(recipe: Recipe, lutName: String?, lut: ByteArray?): ByteArray {
            val layer = recipe.layer.copy(
                lutId = if (lut != null) LutRef.Use(LUT) else recipe.layer.lutId?.let { LutRef.None },
                pushes = emptyList(), restores = emptyList(), patches = emptyList(), fromCombo = false,
            )
            val json = EditJson.encodeToString(ComboDoc.serializer(), ComboDoc(FORMAT, recipe.name, lutName.takeIf { lut != null }, layer))
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry(COMBO))
                zip.write(json.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                if (lut != null) {
                    zip.putNextEntry(ZipEntry(LUT))
                    zip.write(lut)
                    zip.closeEntry()
                }
            }
            return out.toByteArray()
        }

        /** Đọc hết [input], quá [max] byte thì báo lỗi. */
        fun readBytes(input: InputStream, max: Int = MAX_BYTES): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) return out.toByteArray()
                out.write(buf, 0, n)
                if (out.size() > max) throw SharedFileException("Tệp quá lớn.")
            }
        }

        /** Nhận ra tệp theo nội dung, không theo đuôi: Zalo, Messenger hay đổi hoặc bỏ đuôi tệp. */
        fun read(bytes: ByteArray): SharedFile {
            if (bytes.size > 3 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) return readZip(bytes)
            val head = String(bytes, 0, minOf(bytes.size, 64 * 1024), Charsets.UTF_8)
            if (Regex("(?m)^\\s*LUT_[13]D_SIZE\\s").containsMatchIn(head)) return Cube(bytes)
            throw SharedFileException("Đây không phải tệp combo hay LUT (.cube).")
        }

        private fun readZip(bytes: ByteArray): SharedFile {
            var json: ByteArray? = null
            var lut: ByteArray? = null
            var cubes = false
            try {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        when {
                            e.name == COMBO -> json = readBytes(zip, MAX_JSON)
                            e.name == LUT -> lut = readBytes(zip)
                            e.name.endsWith(".cube", ignoreCase = true) -> cubes = true
                        }
                        if (cubes && json == null) break
                    }
                }
            } catch (e: java.io.IOException) {
                throw SharedFileException("Tệp bị hỏng hoặc tải chưa xong.")
            }
            val doc = json ?: if (cubes || lut != null) return CubeZip(bytes) else throw SharedFileException("Tệp nén này không có combo hay LUT.")
            return combo(String(doc, Charsets.UTF_8), lut)
        }

        private fun combo(json: String, lut: ByteArray?): Combo {
            val doc = try {
                val format = EditJson.parseToJsonElement(json).jsonObject["format"]?.jsonPrimitive?.int ?: 0
                if (format > FORMAT) throw SharedFileException("Combo này tạo từ bản app mới hơn. Cập nhật app rồi mở lại.")
                EditJson.decodeFromString(ComboDoc.serializer(), json)
            } catch (e: IllegalArgumentException) {
                throw SharedFileException("Tệp combo bị hỏng, hoặc tạo từ bản app mới hơn.")
            }
            val layer = clean(doc.layer).copy(lutId = if (lut != null) LutRef.Use(LUT) else doc.layer.lutId?.let { LutRef.None })
            return Combo(Recipe(doc.name.trim().take(60).ifEmpty { "Combo" }, layer), doc.lutName?.trim()?.take(80), lut)
        }

        /** Tệp từ máy khác không đáng tin: kẹp mọi số, bỏ thứ chỉ có nghĩa với ảnh của máy kia. */
        private fun clean(l: EditLayer): EditLayer {
            fun values(m: Map<Adjust, Float>) =
                m.filterValues { !it.isNaN() }.mapValues { (a, v) -> v.coerceIn(a.min, a.max) }
            fun subjects(m: Map<Int, Map<Adjust, Float>>) =
                m.filterKeys { it in 0..63 }.mapValues { values(it.value) }.filterValues { it.isNotEmpty() }
            return EditLayer(
                values = values(l.values), faces = subjects(l.faces), people = subjects(l.people),
                legStart = l.legStart?.takeIf { it.isFinite() }?.coerceIn(0f, 1f), crop = l.crop?.let(::clean),
                locals = l.locals.take(LocalMath.MAX_LOCALS).map { it.clamped().copy(fromCombo = false) },
            )
        }

        private fun clean(c: PhotoCrop): PhotoCrop? {
            if (listOf(c.angle, c.x, c.y, c.w, c.h).any { !it.isFinite() }) return null
            val w = c.w.coerceIn(PhotoCrop.MIN_SIZE, 1f)
            val h = c.h.coerceIn(PhotoCrop.MIN_SIZE, 1f)
            return PhotoCrop(
                c.angle.coerceIn(-PhotoCrop.MAX_ANGLE, PhotoCrop.MAX_ANGLE), c.x.coerceIn(0f, 1f - w), c.y.coerceIn(0f, 1f - h), w, h,
            )
        }
    }
}

@Serializable
private data class ComboDoc(val format: Int, val name: String, val lutName: String? = null, val layer: EditLayer)
