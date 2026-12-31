package com.tetherlut.app.ui.collage

import android.graphics.Bitmap
import android.util.LruCache
import com.tetherlut.app.TetherApp
import com.tetherlut.app.template.CollageRenderer
import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.template.Template
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Ảnh nhỏ (rộng 240) của mẫu (ô trống) và của ảnh ghép (ô trống vẫn hiện xám), dựng ngoài main thread, giữ trong bộ
 * nhớ theo (mã mẫu, dấu vân tay mẫu) hoặc (mã ảnh ghép, khóa hiện tại). Hủy khi coroutine của màn hình bị hủy.
 */
class CollageThumbnails(private val app: TetherApp) {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun forTemplate(t: Template): Bitmap? = withContext(Dispatchers.Default) {
        val key = "t|${t.id}|${app.templates.fingerprint(t)}"
        cache.get(key) ?: build(key, t, CollageViewModelLogic.newCollage(t, "thumb", 0L), null)
    }

    /** [key] là `CollageExporter.currentKey` hiện tại: khóa đổi thì dựng lại. */
    suspend fun forCollage(session: Session, collage: Collage, key: String): Bitmap? = withContext(Dispatchers.Default) {
        val t = app.templates.all().firstOrNull { it.template.id == collage.templateId }?.template ?: return@withContext null
        build("c|${collage.id}|$key", t, collage, session)
    }

    private suspend fun build(cacheKey: String, t: Template, c: Collage, session: Session?): Bitmap? {
        cache.get(cacheKey)?.let { return it }
        return try {
            val bmp = CollageRenderer.render(
                t, c, WIDTH, session?.name.orEmpty(), System.currentTimeMillis(),
                photo = { photoId, _ ->
                    // Ảnh thu nhỏ đã chỉnh có sẵn trong bộ nhớ đệm chung; bộ dựng thu hồi bản trả về nên đưa bản sao.
                    session?.let { app.thumbnails.get(it, photoId) }?.copy(Bitmap.Config.ARGB_8888, false)
                },
                image = { name -> app.templates.image(t.id, name) },
                logo = null,
                placeholders = true,
            )
            cache.put(cacheKey, bmp)
            bmp
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            app.log("Ảnh nhỏ ghép mẫu ${t.id} lỗi: $e")
            null
        }
    }

    private companion object {
        const val WIDTH = 240
    }
}
