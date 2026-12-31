package com.tetherlut.app.ui.share

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.tetherlut.app.TetherApp

/**
 * Gửi ảnh / link cho khách bằng ứng dụng khác trên máy (Zalo, Quick Share, Messenger…).
 * Không gửi gì lên mạng từ app: chỉ mở ứng dụng thợ chọn, thợ vẫn bấm Gửi ở đó.
 */
object SendIntents {

    /**
     * Gửi thẳng file ảnh đã Lưu (bản đầy đủ). [pkg] = gói ứng dụng muốn mở (vd. Zalo);
     * null = để Android hiện bảng chia sẻ (có Quick Share / Chia sẻ lân cận).
     */
    fun sendFiles(context: Context, app: TetherApp, uris: List<String>, pkg: String?) {
        if (uris.isEmpty()) return
        launch(context, app, media(uris, "image/*"), pkg, "Gửi ${uris.size} ảnh")
    }

    /** Intent mang các tệp đã lưu [uris] (ít nhất một), kèm chữ [text] nếu có. */
    internal fun media(uris: List<String>, mime: String, text: String = ""): Intent {
        val list = ArrayList(uris.map(Uri::parse))
        return Intent(if (list.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = mime
            if (list.size == 1) putExtra(Intent.EXTRA_STREAM, list.first())
            else putParcelableArrayListExtra(Intent.EXTRA_STREAM, list)
            if (text.isNotEmpty()) putExtra(Intent.EXTRA_TEXT, text)
            clipData = ClipData.newRawUri(null, list.first()).also { clip ->
                list.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Gửi link thư mục ảnh dạng chữ. */
    fun sendText(context: Context, app: TetherApp, text: String, pkg: String?) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        launch(context, app, send, pkg, "Gửi link ảnh")
    }

    private fun launch(context: Context, app: TetherApp, send: Intent, pkg: String?, title: String) {
        if (pkg != null) {
            try {
                context.startActivity(Intent(send).setPackage(pkg))
                app.log("UI: mở ứng dụng gửi")
                return
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(context, "Máy chưa cài Zalo, chọn ứng dụng khác", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                app.log("UI: mở ứng dụng gửi lỗi ${e.javaClass.simpleName}")
            }
        }
        choose(context, app, send, title)
    }

    /** Bảng chia sẻ của Android. */
    internal fun choose(context: Context, app: TetherApp, send: Intent, title: String) {
        try {
            context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) {
            app.log("UI: bảng chia sẻ lỗi ${e.javaClass.simpleName}")
            Toast.makeText(context, "Không mở được bảng chia sẻ", Toast.LENGTH_LONG).show()
        }
    }
}
