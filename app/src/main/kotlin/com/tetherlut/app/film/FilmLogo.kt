package com.tetherlut.app.film

import android.graphics.Bitmap
import com.tetherlut.app.TetherApp
import com.tetherlut.app.logo.LogoPainter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Logo của người dùng cho phim. Không có hoặc không đọc được thì phim vẫn dựng, chỉ thiếu logo. */
object FilmLogo {
    suspend fun file(app: TetherApp): Bitmap? = try {
        withContext(Dispatchers.IO) { app.logos.load() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        app.log("Phim: không đọc được logo: ${e.javaClass.simpleName}")
        null
    }

    /** Lớp trong suốt cỡ [w]×[h] đã đặt logo đúng góc theo cài đặt. */
    suspend fun layer(app: TetherApp, w: Int, h: Int): Bitmap? {
        val logo = file(app) ?: return null
        return withContext(Dispatchers.Default) {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { LogoPainter.draw(it, logo, app.settings.get().logo) }
        }
    }
}
