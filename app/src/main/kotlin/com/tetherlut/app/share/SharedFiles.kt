package com.tetherlut.app.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.tetherlut.app.TetherApp
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.lut.LutFormatException
import com.tetherlut.edit.lut.LutLibrary
import com.tetherlut.edit.store.Recipe
import com.tetherlut.edit.store.SharedFile
import com.tetherlut.edit.store.SharedFileException
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Tệp đã đọc, chờ người dùng đồng ý thêm vào app. [name] = tên hiện ra: tên combo hoặc tên tệp LUT. */
class IncomingFile(val file: SharedFile, val name: String)

/** Combo và LUT đi ra, đi vào app bằng tệp. */
object SharedFiles {
    private const val COMBO_GROUP = "Từ combo"
    private const val DOWNLOAD_GROUP = "LUT tải về"

    /** Tên tệp an toàn cho mọi app nhận: giữ chữ có dấu, bỏ ký tự hệ thống tệp không cho. */
    fun fileName(combo: String): String =
        "Combo-" + combo.map { if (it.isLetterOrDigit() || it in " -_()") it else '_' }.joinToString("").trim().take(50) +
            ".${SharedFile.EXTENSION}"

    /** Ghi combo [name] ra tệp để gửi. null khi combo vừa bị xóa. */
    suspend fun exportCombo(app: TetherApp, name: String): File? = withContext(Dispatchers.IO) {
        val recipe = app.recipes.list().firstOrNull { it.name == name } ?: return@withContext null
        val id = (recipe.layer.lutId as? LutRef.Use)?.id
        val lut = id?.let { i -> app.withLuts { l -> l.entries.firstOrNull { it.id == i }?.name to l.bytes(i) } }
        val dir = File(app.cacheDir, "share").apply { mkdirs() }
        dir.listFiles { f -> f.extension == SharedFile.EXTENSION }?.forEach { it.delete() } // tệp của lần gửi trước
        File(dir, fileName(name)).apply { writeBytes(SharedFile.writeCombo(recipe, lut?.first, lut?.second)) }
    }

    fun send(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "com.tetherlut.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Gửi combo").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    /** Đọc tệp [uri]; lỗi thì ném [SharedFileException] có câu để hiện cho người dùng. */
    suspend fun open(context: Context, uri: Uri): IncomingFile = withContext(Dispatchers.IO) {
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { SharedFile.readBytes(it) }
                ?: throw SharedFileException("Không đọc được tệp.")
            val file = SharedFile.read(bytes)
            IncomingFile(file, if (file is SharedFile.Combo) file.recipe.name else displayName(context, uri))
        } catch (e: SharedFileException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SharedFileException("Không đọc được tệp.")
        }
    }

    /** Thêm tệp vào app, trả câu báo kết quả. */
    suspend fun add(app: TetherApp, incoming: IncomingFile): String = withContext(Dispatchers.IO) {
        try {
            when (val f = incoming.file) {
                is SharedFile.Combo -> {
                    val lut = f.lut?.let { bytes -> app.withLuts { it.importShared(f.lutName ?: f.recipe.name, bytes, COMBO_GROUP) } }
                    val layer = f.recipe.layer.copy(lutId = lut?.let { LutRef.Use(it.id) } ?: f.recipe.layer.lutId)
                    val name = app.recipes.add(Recipe(f.recipe.name, layer))
                    "Đã thêm combo \"$name\". Mở thẻ Combo để dùng."
                }
                is SharedFile.Cube -> {
                    val e = app.withLuts { l -> l.importCube(incoming.name, f.bytes, group(l)) }
                    "Đã thêm LUT \"${e.name}\" vào nhóm $DOWNLOAD_GROUP."
                }
                is SharedFile.CubeZip -> {
                    val r = app.withLuts { l -> l.importZip(f.bytes.inputStream(), group(l)) }
                    if (r.added.isEmpty()) "Không thêm được LUT nào: ${r.errors.firstOrNull() ?: "tệp không có LUT"}"
                    else "Đã thêm ${r.added.size} LUT vào nhóm $DOWNLOAD_GROUP." + if (r.errors.isEmpty()) "" else " ${r.errors.size} tệp lỗi."
                }
            }
        } catch (e: LutFormatException) {
            "LUT trong tệp không dùng được: ${e.messageVi}"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            app.log("Thêm tệp nhận được lỗi: ${e.javaClass.simpleName}")
            "Chưa thêm được, thử lại."
        }
    }

    private fun group(l: LutLibrary): String = (l.groupByName(DOWNLOAD_GROUP) ?: l.createGroup(DOWNLOAD_GROUP)).id

    private fun displayName(context: Context, uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "LUT"
    }
}
