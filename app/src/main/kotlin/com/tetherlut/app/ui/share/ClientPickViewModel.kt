package com.tetherlut.app.ui.share

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.edit.drive.DriveError
import com.tetherlut.edit.session.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ClientPickViewModel(application: Application, savedState: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as TetherApp
    val sessionId: String = checkNotNull(savedState["sessionId"])

    val session: StateFlow<Session?> = app.repository.observe(sessionId)

    /** Khóa hiện tại của từng ảnh ghép (để dựng ảnh nhỏ); null = mẫu không còn. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val collageKeys: StateFlow<Map<String, String?>> =
        combine(session, app.analysis.status, app.logoRevision, app.templates.revision) { s, _, _, _ -> s }
            .mapLatest { s ->
                if (s == null) return@mapLatest emptyMap()
                app.withLuts { }
                s.collages.associate { c -> c.id to runCatching { app.collageExporter.currentKey(s, c) }.getOrNull() }
            }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val online: StateFlow<Boolean> = app.network.online
    val signedIn: StateFlow<Boolean> = app.driveAuth.signedIn

    private val _selected = MutableStateFlow<Set<String>>(emptySet())
    val selected: StateFlow<Set<String>> = _selected.asStateFlow()

    private val _creating = MutableStateFlow(false)
    val creating: StateFlow<Boolean> = _creating.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _created = MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** Mã share vừa tạo xong (để mở màn QR). */
    val created: SharedFlow<String> = _created.asSharedFlow()

    private val safe = CoroutineExceptionHandler { _, e -> app.log("Khách chọn ảnh: lỗi ${e.javaClass.simpleName}") }

    /** Thợ đã tự chọn/bỏ chọn chưa; chưa thì mặc định chọn hết ảnh đã Lưu (gửi một chạm). */
    private var touched = false

    fun selectAllIfUntouched(keys: List<String>) {
        if (!touched) _selected.value = keys.toSet()
    }

    fun toggle(key: String) {
        touched = true
        _selected.value = _selected.value.let { if (key in it) it - key else it + key }
    }

    fun selectAll(keys: List<String>) {
        touched = true
        _selected.value = keys.toSet()
    }

    fun clear() {
        touched = true
        _selected.value = emptySet()
    }

    fun create(pickable: List<String>) {
        if (_creating.value) return
        // Chỉ giữ khóa còn hợp lệ (ảnh có thể đã bị xóa khi đang ở màn này), theo thứ tự hiển thị.
        val keys = pickable.filter { it in _selected.value }
        if (keys.isEmpty()) return
        _creating.value = true
        viewModelScope.launch(safe) {
            try {
                val share = app.driveSync.createShare(sessionId, keys)
                app.log("UI: tạo QR ${keys.size} ảnh")
                _created.emit(share.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Chỉ tên lớp: thông báo lỗi có thể chứa dữ liệu nhạy cảm.
                app.log("Khách chọn ảnh: tạo share lỗi ${e.javaClass.simpleName}")
                val res = if (e is DriveError.NeedsSignIn) R.string.share_need_sign_in else R.string.share_create_failed
                _messages.tryEmit(getApplication<Application>().getString(res))
            } finally {
                _creating.value = false
            }
        }
    }
}
