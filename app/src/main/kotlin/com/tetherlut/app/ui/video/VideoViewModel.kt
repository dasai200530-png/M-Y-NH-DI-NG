package com.tetherlut.app.ui.video

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.share.ClientPickLogic
import com.tetherlut.app.video.MusicChoice
import com.tetherlut.app.video.MusicProbe
import com.tetherlut.app.video.VideoError
import com.tetherlut.app.video.VideoRequest
import com.tetherlut.app.video.VideoState
import com.tetherlut.edit.drive.DriveError
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.video.MusicPlan
import com.tetherlut.edit.video.VideoDuration
import com.tetherlut.edit.video.VideoPicks
import com.tetherlut.edit.video.VideoSpec
import com.tetherlut.edit.video.VideoStyle
import com.tetherlut.edit.video.template.BuiltInTemplates
import com.tetherlut.edit.video.template.VideoTemplate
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Nhạc đã nhập và đọc được độ dài. */
data class MusicUi(val file: java.io.File, val displayName: String, val durationMs: Long)

class VideoViewModel(application: Application, savedState: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as TetherApp
    val sessionId: String = checkNotNull(savedState["sessionId"])

    val session: StateFlow<Session?> = app.repository.observe(sessionId)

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

    val state: StateFlow<VideoState> = app.video.state
    val online: StateFlow<Boolean> = app.network.online
    val signedIn: StateFlow<Boolean> = app.driveAuth.signedIn

    private val _selection = MutableStateFlow<List<String>>(emptyList())
    val selection: StateFlow<List<String>> = _selection.asStateFlow()

    private val _preselected = MutableStateFlow(0)
    val preselected: StateFlow<Int> = _preselected.asStateFlow()

    private val _preselectTrimmed = MutableStateFlow(false)
    val preselectTrimmed: StateFlow<Boolean> = _preselectTrimmed.asStateFlow()

    /** Danh sách mẫu video (dựng sẵn + của người dùng), cập nhật khi kho mẫu đổi. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val templates: StateFlow<List<VideoTemplate>> = app.videoTemplates.revision
        .mapLatest { runCatching { app.videoTemplates.list() }.getOrDefault(BuiltInTemplates.all) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, BuiltInTemplates.all)

    /** Mẫu đang chọn; null = kiểu tự động. */
    private val _templateId = MutableStateFlow<String?>(null)
    val templateId: StateFlow<String?> = _templateId.asStateFlow()

    fun setTemplate(id: String?) {
        _templateId.value = id
    }

    fun selectedTemplate(): VideoTemplate? = _templateId.value?.let { id -> templates.value.firstOrNull { it.id == id } }

    private val _style = MutableStateFlow(VideoStyle.NHE_NHANG)
    val style: StateFlow<VideoStyle> = _style.asStateFlow()

    /** null = chưa kéo, dùng độ dài mặc định theo số ảnh và kiểu. */
    private val _userLengthMs = MutableStateFlow<Int?>(null)
    val userLengthMs: StateFlow<Int?> = _userLengthMs.asStateFlow()

    private val _music = MutableStateFlow<MusicUi?>(null)
    val music: StateFlow<MusicUi?> = _music.asStateFlow()

    private val _musicStartMs = MutableStateFlow(0L)
    val musicStartMs: StateFlow<Long> = _musicStartMs.asStateFlow()

    private val _musicLoading = MutableStateFlow(false)
    val musicLoading: StateFlow<Boolean> = _musicLoading.asStateFlow()

    private val _musicError = MutableStateFlow<String?>(null)
    val musicError: StateFlow<String?> = _musicError.asStateFlow()

    private val _withLogo = MutableStateFlow(false)
    val withLogo: StateFlow<Boolean> = _withLogo.asStateFlow()

    private val _creatingShare = MutableStateFlow(false)
    val creatingShare: StateFlow<Boolean> = _creatingShare.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _shareCreated = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val shareCreated: SharedFlow<String> = _shareCreated.asSharedFlow()

    private val safe = CoroutineExceptionHandler { _, e -> app.log("Video ngắn: lỗi ${e.javaClass.simpleName}") }

    /** (có file logo, bật "In logo" theo cài đặt Lưu). Chỉ đọc cài đặt trong bộ nhớ. */
    val logoSwitch: StateFlow<Pair<Boolean, Boolean>> = app.logoRevision.map { currentLogoSwitch() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, currentLogoSwitch())

    private var initialised = false

    init {
        _withLogo.value = currentLogoSwitch().second
        viewModelScope.launch(safe) {
            // Chọn sẵn đúng một lần, khi Buổi đã nạp.
            session.collect { s ->
                if (s != null && !initialised) {
                    initialised = true
                    val pickable = ClientPickLogic.pickable(s)
                    val shares = app.driveSync.shares(sessionId)
                    val picked = VideoPicks.initial(pickable, shares)
                    _selection.value = picked
                    _preselected.value = picked.size
                    val pool = pickable.toSet()
                    val newest = shares.filter { sh -> sh.itemKeys.any { it in pool } }.maxByOrNull { it.createdAtMs }
                    _preselectTrimmed.value = newest != null &&
                        pickable.count { it in newest.itemKeys.toSet() } > VideoSpec.MAX_ITEMS
                }
            }
        }
    }

    private fun currentLogoSwitch(): Pair<Boolean, Boolean> {
        val logo = app.settings.get().logo
        return VideoUiLogic.logoSwitch(logo.fileHash != null, logo.onSave)
    }

    fun toggle(key: String) {
        val (next, notice) = VideoUiLogic.toggle(_selection.value, key)
        _selection.value = next
        notice?.let { _messages.tryEmit(it) }
    }

    fun setStyle(style: VideoStyle) {
        _style.value = style
    }

    fun setLengthMs(ms: Int) {
        _userLengthMs.value = VideoDuration.clampMs(ms)
    }

    /** Thanh trượt tính bằng giây: làm tròn về giây nguyên. */
    fun setLengthSeconds(sec: Float) {
        setLengthMs(sec.roundToInt() * 1000)
    }

    fun setMusicStartMs(ms: Long) {
        _musicStartMs.value = ms
    }

    fun setWithLogo(on: Boolean) {
        _withLogo.value = on && currentLogoSwitch().first
    }

    fun clearMusic() {
        _music.value = null
        _musicError.value = null
        _musicStartMs.value = 0
    }

    fun pickMusic(uri: Uri) {
        if (_musicLoading.value) return
        _musicLoading.value = true
        _musicError.value = null
        viewModelScope.launch(safe) {
            try {
                val resolver = getApplication<Application>().contentResolver
                val file = app.videoCache.importMusic(resolver, uri) // chạy trên IO
                val result = withContext(Dispatchers.IO) {
                    val name = queryName(uri) ?: file.name
                    val us = MusicProbe.durationUs(file)
                    Triple(name, us, file)
                }
                val (name, us, f) = result
                val problem = if (us == null) "Không đọc được file nhạc" else MusicPlan.problem(us)
                if (us == null || problem != null) {
                    withContext(Dispatchers.IO) {
                        f.delete()
                        // Cùng đuôi file thì bản cũ đã bị thay: bỏ tham chiếu mồ côi.
                        if (_music.value?.file?.exists() != true) _music.value = null
                    }
                    _musicError.value = problem ?: "Không đọc được file nhạc"
                } else {
                    _music.value = MusicUi(f, name, us / 1000)
                    _musicStartMs.value = 0
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: VideoError) {
                _musicError.value = e.messageVi
                dropMissingMusic()
            } catch (e: Exception) {
                app.log("Video ngắn: nhạc lỗi ${e.javaClass.simpleName}")
                _musicError.value = "Không đọc được file nhạc"
                dropMissingMusic()
            } finally {
                _musicLoading.value = false
            }
        }
    }

    /** Bỏ tham chiếu nhạc mồ côi; kiểm tra file nằm trên IO, không chạm đĩa ở Main. */
    private suspend fun dropMissingMusic() = withContext(Dispatchers.IO) {
        if (_music.value?.file?.exists() != true) _music.value = null
    }

    private fun queryName(uri: Uri): String? = try {
        getApplication<Application>().contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
    } catch (e: Exception) {
        null
    }

    /** Bắt đầu dựng; false khi đang có video khác. */
    fun create(pickable: List<String>): Boolean {
        val template = selectedTemplate()
        val picked = _selection.value.filter { it in pickable }
        val keys = if (template != null) picked.take(template.slots.size) else picked
        if (VideoUiLogic.createDisabledReason(keys.size, false, false, false, template) != null) return false
        val style = _style.value
        val totalMs = if (template != null) {
            VideoUiLogic.templateEstimateMs(template, keys.size)
        } else {
            _userLengthMs.value ?: VideoDuration.defaultMs(keys.size, style)
        }
        val m = _music.value
        val choice = m?.let {
            val plan = MusicPlan.of(it.durationMs * 1000, _musicStartMs.value * 1000, totalMs * 1000L)
            MusicChoice(it.file, it.displayName, it.durationMs * 1000, plan.startUs)
        }
        val ok = app.video.start(
            VideoRequest(sessionId, keys, style, totalMs, choice, _withLogo.value && currentLogoSwitch().first, template?.id),
        )
        val kind = template?.let { "mẫu ${it.id}" } ?: style.name
        if (ok) app.log("UI: dựng video ${keys.size} ảnh, ${totalMs / 1000}s, $kind, nhạc=${choice != null}")
        return ok
    }

    fun cancel() = app.video.cancel()

    fun acknowledge() = app.video.acknowledge()

    fun createShare(clipId: String) {
        if (_creatingShare.value) return
        _creatingShare.value = true
        viewModelScope.launch(safe) {
            try {
                val share = app.driveSync.createShare(sessionId, listOf("v:$clipId"))
                app.log("UI: tạo QR 1 video")
                _shareCreated.emit(share.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.log("Video ngắn: tạo share lỗi ${e.javaClass.simpleName}")
                val res = if (e is DriveError.NeedsSignIn) R.string.share_need_sign_in else R.string.share_create_failed
                _messages.tryEmit(getApplication<Application>().getString(res))
            } finally {
                _creatingShare.update { false }
            }
        }
    }
}
