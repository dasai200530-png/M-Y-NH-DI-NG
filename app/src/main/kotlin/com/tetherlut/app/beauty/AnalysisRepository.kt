package com.tetherlut.app.beauty

import com.tetherlut.edit.beauty.AnalysisStore
import com.tetherlut.edit.beauty.CategoryMask
import com.tetherlut.edit.beauty.PhotoAnalysis
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Phân tích một ảnh gốc (khuôn mặt + mặt nạ lớp). Không có kiểu Android trong chữ ký để test JVM dùng bản giả. */
interface Analyzer {
    suspend fun analyze(original: File): Pair<PhotoAnalysis, CategoryMask>
}

enum class AnalysisStatus { RUNNING, DONE, FAILED }

/**
 * Kết quả phân tích theo ảnh, cache trên đĩa qua [AnalysisStore] (`<buổi>/analysis/<photoId>.*`).
 * Mỗi ảnh chỉ phân tích một lần dù nhiều nơi gọi cùng lúc; lỗi (kể cả OutOfMemoryError, lỗi nạp mô hình)
 * chỉ ghi log và trả null, không bao giờ ném ra ngoài (trừ khi chính người gọi bị hủy).
 */
class AnalysisRepository(
    private val analyzer: () -> Analyzer,
    private val storeFor: (sessionId: String) -> AnalysisStore,
    private val log: (String) -> Unit,
) {
    private val _status = MutableStateFlow<Map<String, AnalysisStatus>>(emptyMap())

    /** Trạng thái phân tích theo `photoId`. */
    val status: StateFlow<Map<String, AnalysisStatus>> = _status.asStateFlow()

    // Công việc chạy trong scope riêng: một người gọi bị hủy không hủy kết quả mà người gọi khác đang chờ.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val inFlight = HashMap<String, Deferred<Pair<PhotoAnalysis, CategoryMask>?>>()

    // Kết quả phân tích của một ảnh không đổi sau khi có, nên khóa của nó được nhớ (không đọc lại mặt nạ).
    private val keys = ConcurrentHashMap<String, String>()
    private val versions = ConcurrentHashMap<String, Int>()

    // Ảnh đã chạy analyzer trong tiến trình này: bản v1 (pose lỗi) chỉ được phân tích lại để lấy dáng ở tiến trình sau.
    private val analyzed = ConcurrentHashMap.newKeySet<String>()

    /**
     * Đọc cache trên đĩa; chưa có thì phân tích, lưu và trả về. Lỗi → null (đã ghi log).
     * [needBodies]: phân tích trên đĩa cũ hơn [PhotoAnalysis.CURRENT_VERSION] (chưa có dáng người, hoặc viền mặt nạ
     * còn thô) thì phân tích lại; không cần dáng thì dùng bản cũ nếu nó đã thấy mặt ([PhotoAnalysis.outdated]). Phân tích mới có `bodies` rỗng là kết quả hợp lệ, không bao giờ phân tích lại vì nó.
     */
    suspend fun get(
        sessionId: String,
        photoId: String,
        original: File,
        needBodies: Boolean = false,
    ): Pair<PhotoAnalysis, CategoryMask>? {
        val key = "$sessionId/$photoId"
        var created = false
        val job = synchronized(lock) {
            inFlight.getOrPut(key) {
                created = true
                scope.async {
                    try {
                        compute(sessionId, photoId, original, needBodies)
                    } finally {
                        synchronized(lock) { inFlight.remove(key) }
                    }
                }
            }
        }
        val result = job.await()
        // Đã nhập vào một công việc đang chạy do người gọi không cần dáng khởi động và nó trả v1: hỏi lại một lần.
        if (!created && needBodies && result != null && result.first.version < PhotoAnalysis.CURRENT_VERSION) {
            return get(sessionId, photoId, original, needBodies = true)
        }
        return result
    }

    /** Chỉ đọc đĩa, không phân tích. */
    fun cached(sessionId: String, photoId: String): Pair<PhotoAnalysis, CategoryMask>? =
        try {
            storeFor(sessionId).load(photoId)?.also { remember(sessionId, photoId, it.first) }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            log("Không đọc được kết quả phân tích ảnh $photoId: $t")
            null
        }

    private suspend fun compute(
        sessionId: String,
        photoId: String,
        original: File,
        needBodies: Boolean,
    ): Pair<PhotoAnalysis, CategoryMask>? {
        val store = try {
            storeFor(sessionId)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            return fail(photoId, original, t)
        }
        val onDisk = cached(sessionId, photoId)
        if (onDisk != null && !(onDisk.first.outdated(needBodies) && "$sessionId/$photoId" !in analyzed)) {
            setStatus(photoId, AnalysisStatus.DONE)
            return onDisk
        }
        // Phân tích lại chỉ để lấy dáng người trong khi bản v1 cũ còn dùng được: giữ DONE, không nháy "đang phân tích".
        if (onDisk == null) setStatus(photoId, AnalysisStatus.RUNNING)
        analyzed += "$sessionId/$photoId"   // I4: tối đa một lần phân tích (kể cả thử lại lấy dáng) mỗi ảnh mỗi tiến trình
        val result = try {
            val started = System.nanoTime()
            analyzer().analyze(original).also { (a, m) ->
                val ms = (System.nanoTime() - started) / 1_000_000
                log("Phân tích ảnh $photoId (${original.name}): ${a.faces.size} khuôn mặt, ${a.bodies.size} dáng người, mặt nạ ${m.w}x${m.h}, ${ms} ms")
            }
        } catch (e: CancellationException) {
            setStatus(photoId, if (onDisk != null) AnalysisStatus.DONE else null)
            throw e
        } catch (t: Throwable) {
            if (onDisk != null) {
                // Phân tích lại để lấy dáng người lỗi: vẫn dùng bản v1 đã có.
                log("Phân tích lại ảnh $photoId (${original.name}) lỗi, giữ bản cũ: $t")
                setStatus(photoId, AnalysisStatus.DONE)
                return onDisk
            }
            return fail(photoId, original, t)
        }
        try {
            store.save(photoId, result.first, result.second)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // Vẫn dùng được kết quả trong lần này; lần sau sẽ phân tích lại.
            log("Không lưu được kết quả phân tích ảnh $photoId: $t")
        }
        remember(sessionId, photoId, result.first)
        setStatus(photoId, AnalysisStatus.DONE)
        return result
    }

    /**
     * Khóa (`PhotoAnalysis.key`) của kết quả đã có của ảnh, null nếu chưa phân tích. Không phân tích; đọc đĩa
     * (qua [cached]) chỉ lần đầu, sau đó nhớ trong bộ nhớ.
     */
    fun cachedKey(sessionId: String, photoId: String): String? =
        keys["$sessionId/$photoId"] ?: cached(sessionId, photoId)?.let { keys["$sessionId/$photoId"] }

    /**
     * Đã có kết quả phân tích trên đĩa nhưng là v1 (chưa có dáng người), nên người gọi cần dáng phải gọi
     * `get(needBodies = true)`. False khi chưa phân tích lần nào (không tự phân tích hàng loạt).
     */
    fun needsBodyUpgrade(sessionId: String, photoId: String): Boolean {
        cachedKey(sessionId, photoId) ?: return false
        return (versions["$sessionId/$photoId"] ?: PhotoAnalysis.CURRENT_VERSION) < PhotoAnalysis.CURRENT_VERSION
    }

    private fun remember(sessionId: String, photoId: String, a: PhotoAnalysis) {
        versions["$sessionId/$photoId"] = a.version
        val key = try {
            a.key
        } catch (t: Throwable) {
            log("Không tính được khóa phân tích ảnh $photoId: $t")
            return
        }
        keys["$sessionId/$photoId"] = key
    }

    private fun fail(photoId: String, original: File, t: Throwable): Nothing? {
        log("Phân tích ảnh $photoId (${original.name}) lỗi: $t")
        setStatus(photoId, AnalysisStatus.FAILED)
        return null
    }

    private fun setStatus(photoId: String, s: AnalysisStatus?) =
        _status.update { if (s == null) it - photoId else it + (photoId to s) }
}
