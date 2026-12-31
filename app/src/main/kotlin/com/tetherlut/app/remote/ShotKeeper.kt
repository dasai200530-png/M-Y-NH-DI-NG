package com.tetherlut.app.remote

import android.content.ContentResolver
import android.net.Uri
import com.tetherlut.app.data.SessionRepository
import com.tetherlut.app.media.ExportNaming
import com.tetherlut.app.media.MediaStoreWriter
import com.tetherlut.app.storage.AppImageSink
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.store.SessionStore
import com.tetherlut.ptp.CapturedImage
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object ShotNames {
    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)

    fun stamp(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String = STAMP.format(Instant.ofEpochMilli(ms).atZone(zone))

    /** Tên tệp nhận từ máy khác: bỏ đường dẫn và ký tự lạ, ép đúng đuôi. */
    fun safe(name: String, ext: String): String {
        val base = name.replace('\\', '/').substringAfterLast('/').substringBeforeLast('.')
            .filter { it.isLetterOrDigit() || it in "_-" }.take(60)
        return "${base.ifEmpty { "TetherLUT" }}.$ext"
    }
}

/** Cất ảnh và clip vừa chụp bằng điện thoại vào máy này. */
class ShotKeeper(
    private val repository: SessionRepository,
    private val store: SessionStore,
    private val resolver: ContentResolver,
    private val log: (String) -> Unit,
) {
    private val turn = Mutex()

    /** [inGallery] = false: ảnh đã ở trong buổi nhưng chưa có bản gốc trong Thư viện. */
    class Kept(val file: File, val inGallery: Boolean)

    /**
     * Đưa JPEG tạm [tmp] vào Buổi đang mở (như ảnh từ máy ảnh: tự gắn combo, hiện ở màn Chụp) và chép bản gốc vào Thư viện.
     * Phải có bản ở Thư viện vì app tự dọn ảnh chưa Lưu sau vài ngày, mà ảnh chụp bằng điện thoại không còn bản nào khác.
     */
    suspend fun photo(tmp: File, name: String, takenAtMs: Long): Kept = turn.withLock {
        val sessionId = repository.activeSessionId()
        val file = AppImageSink(store.originalsDir(sessionId))
            .save(CapturedImage(name, null, tmp.readBytes(), 0, 0, ShotNames.stamp(takenAtMs).take(8)))
        val inGallery = try {
            MediaStoreWriter.write(resolver, file, name, GALLERY, takenAtMs, null, log)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Ảnh điện thoại: không chép được bản gốc vào Thư viện: ${e.javaClass.simpleName}")
            false
        }
        val photo = Photo(
            id = UUID.randomUUID().toString(),
            file = file.absoluteFile.relativeTo(store.sessionDir(sessionId).absoluteFile).invariantSeparatorsPath,
            displayName = name,
            source = PhotoSource.CAMERA,
            captureTimeMs = takenAtMs,
            addedAtMs = System.currentTimeMillis(),
            rawFileName = null,
        )
        repository.addPhotos(sessionId, listOf(photo))
        Kept(file, inGallery)
    }

    /** Clip nhận từ máy kia vào Thư viện của máy này. */
    fun clip(tmp: File, name: String, takenAtMs: Long, durationMs: Long): Uri = MediaStoreWriter.write(
        resolver, tmp, name, ExportNaming.videoRelativePath(""), takenAtMs, null, log, "video/mp4", durationMs,
    )

    private companion object {
        const val GALLERY = "Pictures/TetherLUT/Ảnh gốc"
    }
}
