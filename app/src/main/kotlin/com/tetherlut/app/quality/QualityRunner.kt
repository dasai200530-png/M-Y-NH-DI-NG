package com.tetherlut.app.quality

import com.tetherlut.app.media.LumaImage
import com.tetherlut.edit.beauty.PhotoAnalysis
import com.tetherlut.edit.quality.DHash
import com.tetherlut.edit.quality.EyeOpenness
import com.tetherlut.edit.quality.QualityData
import com.tetherlut.edit.quality.QualityFlag
import com.tetherlut.edit.quality.QualityInfo
import com.tetherlut.edit.quality.QualityRules
import com.tetherlut.edit.quality.QualityStore
import com.tetherlut.edit.quality.Sharpness
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.Session
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class QualityProgress(val sessionId: String, val done: Int, val total: Int)

/**
 * Lọc ảnh hỏng chạy nền: mỗi ảnh một lần, ghi ngay vào `quality.json`; chỉ đánh dấu, không xóa.
 * Giữ đúng một [QualityStore] cho mỗi buổi (khóa của nó chỉ có tác dụng trong một đối tượng).
 */
class QualityRunner(
    private val scope: CoroutineScope,
    private val storeFor: (sessionId: String) -> QualityStore,
    private val analysis: suspend (Session, Photo) -> PhotoAnalysis?,
    private val luma: (File) -> LumaImage?,
    private val fileOf: (Session, Photo) -> File,
    private val photosOf: (sessionId: String) -> Flow<List<Photo>>,
    private val log: (String) -> Unit,
) {
    private val stores = ConcurrentHashMap<String, QualityStore>()
    private val data = ConcurrentHashMap<String, MutableStateFlow<QualityData>>()
    private val flagFlows = ConcurrentHashMap<String, StateFlow<Map<String, Set<QualityFlag>>>>()

    private val _progress = MutableStateFlow<QualityProgress?>(null)
    val progress: StateFlow<QualityProgress?> = _progress.asStateFlow()

    private val lock = Any()
    private var job: Job? = null
    private var generation = 0
    private var jobSession: String? = null

    private fun store(sessionId: String): QualityStore = stores.computeIfAbsent(sessionId) { storeFor(it) }

    private fun dataFlow(sessionId: String): MutableStateFlow<QualityData> =
        data.computeIfAbsent(sessionId) { MutableStateFlow(store(it).load()) }

    /** Cờ hiện tại của buổi, tính lại khi ảnh của buổi hoặc kết quả lọc đổi. */
    fun flags(sessionId: String): StateFlow<Map<String, Set<QualityFlag>>> = flagFlows.computeIfAbsent(sessionId) {
        combine(photosOf(it), dataFlow(it)) { photos, d -> QualityRules.flags(photos, d) }
            .stateIn(scope, SharingStarted.Eagerly, emptyMap())
    }

    /** Bắt đầu lọc; đang chạy cùng buổi thì không làm gì, khác buổi thì hủy lượt cũ. Trả về công việc để chờ. */
    fun start(session: Session): Job = synchronized(lock) {
        val running = job
        if (running != null && running.isActive) {
            if (jobSession == session.id) return running
            running.cancel()
        }
        jobSession = session.id
        val gen = ++generation
        scope.launch(Dispatchers.Default) { run(session, gen, running) }.also { job = it }
    }

    fun cancel() {
        synchronized(lock) { job?.cancel() }
    }

    fun dismiss(sessionId: String, photoId: String) {
        val st = store(sessionId)
        synchronized(st) {
            st.update { it.copy(dismissed = it.dismissed + photoId) }
            dataFlow(sessionId).value = st.load()
        }
    }

    private suspend fun run(session: Session, gen: Int, previous: Job?) {
        val photos = session.photos.values.sortedBy { it.captureTimeMs }
        val st = store(session.id)
        val flow = dataFlow(session.id)
        try {
            // Chờ lượt cũ (đã bị hủy) dừng hẳn rồi mới đo, để không đo trùng ảnh.
            previous?.join()
            _progress.value = QualityProgress(session.id, 0, photos.size)
            var done = 0
            for (p in photos) {
                currentCoroutineContext().ensureActive()
                if (p.id !in flow.value.infos) {
                    val info = measure(session, p)
                    // Hủy giữa chừng: bỏ ảnh đang dở, giữ các ảnh đã ghi.
                    currentCoroutineContext().ensureActive()
                    if (info != null) {
                        synchronized(st) {
                            st.update { it.copy(infos = it.infos + (p.id to info)) }
                            flow.value = st.load()
                        }
                    }
                }
                done++
                _progress.value = QualityProgress(session.id, done, photos.size)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Lọc ảnh hỏng lỗi: $e")
        } finally {
            // Chỉ lượt hiện hành được xóa tiến độ; lượt cũ bị hủy kết thúc muộn không được xóa của lượt mới.
            synchronized(lock) { if (gen == generation) _progress.value = null }
        }
    }

    private suspend fun measure(session: Session, p: Photo): QualityInfo? {
        val a = try {
            analysis(session, p)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Lọc ảnh hỏng: phân tích ${p.id} lỗi: $e")
            null
        }
        val img = withContext(Dispatchers.Default) { luma(fileOf(session, p)) }
        if (img == null) {
            log("Lọc ảnh hỏng: không đọc được ${p.id}")
            return null
        }
        val region = Sharpness.region(a, img.w, img.h)
        return QualityInfo(
            sharpness = Sharpness.laplacianVariance(img.data, img.w, img.h, region),
            eyesClosed = a?.let { EyeOpenness.anyClosed(it) } ?: false,
            faces = a?.faces?.size ?: 0,
            dHash = DHash.of(img.data, img.w, img.h),
        )
    }
}
