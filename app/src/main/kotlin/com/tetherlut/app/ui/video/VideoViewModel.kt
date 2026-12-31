package com.tetherlut.app.ui.video

import com.tetherlut.app.video.BeatProbe
import com.tetherlut.edit.music.Song
import com.tetherlut.edit.video.template.TemplateRules
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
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

    private val _texts = MutableStateFlow<Map<String, Map<Int, String>>>(emptyMap())

    /** Chữ người dùng đổi, theo từng mẫu; chỉ giữ trong màn này. */
    val texts: StateFlow<Map<String, Map<Int, String>>> = _texts.asStateFlow()

    fun setText(templateId: String, slot: Int, text: String) = _texts.update { all ->
        all + (templateId to (all[templateId].orEmpty() + (slot to text.replace('\n', ' ').take(TemplateRules.MAX_TEXT))))
    }

    private val _pick = MutableStateFlow<MusicPick>(MusicPick.FromTemplate)
    val pick: StateFlow<MusicPick> = _pick.asStateFlow()

    private val _onBeat = MutableStateFlow(true)
    val onBeat: StateFlow<Boolean> = _onBeat.asStateFlow()

    fun setOnBeat(on: Boolean) {
        _onBeat.value = on
    }

    private val _ownBeat = MutableStateFlow<BeatState>(BeatState.Idle)
    val ownBeat: StateFlow<BeatState> = _ownBeat.asStateFlow()

    val player = MusicPlayer(application, app::log)

    private val _listening = MutableStateFlow<String?>(null)

    /** id bài có sẵn đang nghe thử. */
    val listening: StateFlow<String?> = _listening.asStateFlow()

    /** Bấm lần nữa vào bài đang phát là dừng. */
    fun listen(song: Song) {
        if (_listening.value == song.id) return stopListening()
        _listening.value = song.id
        viewModelScope.launch(safe) {
            val file = app.videoCache.song(song, LISTEN_MS)
            if (_listening.value != song.id) return@launch
            val ok = player.play(file, 0) { if (_listening.value == song.id) _listening.value = null }
            if (!ok && _listening.value == song.id) _listening.value = null
        }
    }

    fun stopListening() {
        _listening.value = null
        player.stop()
    }

    override fun onCleared() {
        player.stop()
    }

    /** File nhạc và chỗ bắt đầu (ms) để phát cùng bản xem trước của [template] (mẫu đã chuẩn bị xong). */
    suspend fun previewSound(template: VideoTemplate, totalMs: Int): Pair<File, Long>? {
        val pick = _pick.value
        VideoUiLogic.song(pick, template)?.let { return app.videoCache.song(it, totalMs + 500) to 0L }
        return when (pick) {
            MusicPick.Own -> _music.value?.let { m -> m.file to (currentBeat(template)?.beatFrom(_musicStartMs.value.toDouble())?.toLong() ?: _musicStartMs.value) }
            MusicPick.FromTemplate -> app.videoTemplates.asset(template, template.music)?.let { it to 0L }
            else -> null
        }
    }

    private fun currentBeat(template: VideoTemplate?) = VideoUiLogic.beat(_onBeat.value, _pick.value, template, _ownBeat.value)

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
        // Dò phách của bài người dùng nạp; kéo chỗ bắt đầu thì chờ dừng tay rồi dò lại đúng đoạn đó.
        viewModelScope.launch(safe) {
            combine(_music, _musicStartMs) { m, start -> m to start }.collectLatest { (m, start) ->
                _ownBeat.value = if (m == null) BeatState.Idle else BeatState.Listening
                if (m == null) return@collectLatest
                delay(400)
                val grid = BeatProbe.find(m.file, start * 1000, app::log)
                _ownBeat.value = if (grid == null) BeatState.Unclear else BeatState.Found(grid)
            }
        }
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

    fun setPick(pick: MusicPick) {
        stopListening()
        _musicError.value = null
        _pick.value = pick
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
                        if (_music.value?.file?.exists() != true) forgetOwn()
                    }
                    _musicError.value = problem ?: "Không đọc được file nhạc"
                } else {
                    _musicStartMs.value = 0
                    _music.value = MusicUi(f, name, us / 1000)
                    setPick(MusicPick.Own)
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
        if (_music.value?.file?.exists() != true) forgetOwn()
    }

    private fun forgetOwn() {
        _music.value = null
        if (_pick.value == MusicPick.Own) _pick.value = MusicPick.FromTemplate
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
        val base = selectedTemplate()
        val beat = currentBeat(base)
        val texts = base?.let { _texts.value[it.id] }.orEmpty()
        val template = base?.let { VideoUiLogic.prepare(it, texts, beat) }
        val picked = _selection.value.filter { it in pickable }
        val keys = if (template != null) picked.take(template.slots.size) else picked
        if (VideoUiLogic.createDisabledReason(keys.size, false, false, false, template) != null) return false
        val style = _style.value
        val totalMs = if (template != null) {
            VideoUiLogic.templateEstimateMs(template, keys.size)
        } else {
            _userLengthMs.value ?: VideoDuration.defaultMs(keys.size, style)
        }
        val pick = _pick.value
        val song = VideoUiLogic.song(pick, base)
        val choice = _music.value?.takeIf { pick == MusicPick.Own }?.let {
            val plan = MusicPlan.of(it.durationMs * 1000, _musicStartMs.value * 1000, totalMs * 1000L)
            MusicChoice(it.file, it.displayName, it.durationMs * 1000, plan.startUs)
        }
        val ok = app.video.start(
            VideoRequest(
                sessionId, keys, style, totalMs, choice, _withLogo.value && currentLogoSwitch().first, template?.id,
                texts = texts, track = song?.id, silent = pick == MusicPick.Silent, beat = beat,
            ),
        )
        val kind = template?.let { "mẫu ${it.id}" } ?: style.name
        if (ok) app.log("UI: dựng video ${keys.size} ảnh, ${totalMs / 1000}s, $kind, nhạc=${song?.id ?: if (choice != null) "nạp" else "không / theo mẫu"}, theo nhịp=${beat != null}")
        if (ok) stopListening()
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

    private companion object {
        const val LISTEN_MS = 20_000
    }
}
