package com.tetherlut.app.ui.film

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import android.view.TextureView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.beauty.MediaPipeSkinModels
import com.tetherlut.app.beauty.SkinModels
import com.tetherlut.edit.drive.DriveError
import com.tetherlut.app.film.FilmEffect
import com.tetherlut.app.film.FilmErrors
import com.tetherlut.app.film.FilmLogo
import com.tetherlut.app.film.FilmPaint
import com.tetherlut.app.film.FilmPlayer
import com.tetherlut.app.film.FilmProbe
import com.tetherlut.app.film.FilmStills
import com.tetherlut.app.ui.editor.EditSliders
import com.tetherlut.app.ui.editor.EditorUi
import com.tetherlut.app.ui.editor.LutSnapshot
import com.tetherlut.app.ui.editor.PreviewImage
import com.tetherlut.app.ui.editor.SliderEdits
import com.tetherlut.app.ui.video.MusicPick
import com.tetherlut.app.ui.video.MusicPlayer
import com.tetherlut.app.ui.video.MusicUi
import com.tetherlut.app.ui.video.VideoUiLogic
import com.tetherlut.app.video.MusicProbe
import com.tetherlut.app.video.VideoError
import com.tetherlut.app.video.VideoProgress
import com.tetherlut.app.video.VideoSelfCheck
import com.tetherlut.app.video.VideoState
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.beauty.CropRect
import com.tetherlut.edit.beauty.LiveSkin
import com.tetherlut.edit.film.FilmClip
import com.tetherlut.edit.film.FilmFit
import com.tetherlut.edit.film.FilmFrame
import com.tetherlut.edit.film.FilmLook
import com.tetherlut.edit.film.FilmMusic
import com.tetherlut.edit.film.FilmOps
import com.tetherlut.edit.film.FilmProject
import com.tetherlut.edit.film.FilmRules
import com.tetherlut.edit.film.FilmSound
import com.tetherlut.edit.film.FilmStore
import com.tetherlut.edit.film.MusicPass
import com.tetherlut.edit.lut.CubeLut
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.music.Song
import com.tetherlut.edit.music.Songs
import com.tetherlut.edit.store.Recipe
import com.tetherlut.edit.video.MusicPlan
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Màn dựng phim từ clip của một Buổi. Mọi thay đổi đi qua [change] (một bước hoàn tác, tự ghi xuống đĩa); lúc đang kéo
 * thanh thì chỉ [draft] đổi, thả tay mới ghi. Clip đang chọn luôn là clip nằm ở [head].
 */
class FilmViewModel(
    application: Application,
    savedState: SavedStateHandle,
    /** Test thay bằng nguồn hình giả; null = đọc tệp thật. */
    source: FilmProbe?,
    /** Test thay bằng bộ nhận dạng giả; null = MediaPipe. */
    models: SkinModels? = null,
) : AndroidViewModel(application), EditSliders {
    /** Hàm tạo mà `viewModel()` của Android tìm. */
    constructor(application: Application, savedState: SavedStateHandle) : this(application, savedState, null)

    private val app = application as TetherApp
    val sessionId: String = checkNotNull(savedState["sessionId"])
    private val safe = CoroutineExceptionHandler { _, e -> app.log("Phim: lỗi ${e.javaClass.simpleName}") }
    private val store = FilmStore(app.store.sessionDir(sessionId))
    private val probe = source ?: FilmProbe(app, app::log)
    private val stills = FilmStills(app, probe)
    private val models = models ?: MediaPipeSkinModels(app, app::log)

    // --- Phim và hoàn tác ---

    private val _project = MutableStateFlow(FilmProject())
    private val _draft = MutableStateFlow<FilmProject?>(null)
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** Phim đang hiện: bản đã ghi, hoặc bản nháp khi tay đang kéo. */
    val film: StateFlow<FilmProject> = combine(_project, _draft) { p, d -> d ?: p }
        .stateIn(viewModelScope, SharingStarted.Eagerly, FilmProject())

    private val undo = ArrayDeque<FilmProject>()
    private val redo = ArrayDeque<FilmProject>()
    private val _history = MutableStateFlow(EditorUi.History(canUndo = false, canRedo = false))
    val history: StateFlow<EditorUi.History> = _history.asStateFlow()

    // Ghi đĩa lần lượt, chỉ giữ bản mới nhất; chạy ở app.scope để lần ghi cuối không mất khi rời màn.
    private val writes = Channel<FilmProject>(Channel.CONFLATED)

    private val _head = MutableStateFlow(0L)

    /** Chỗ đang xem, mili giây của phim. */
    val head: StateFlow<Long> = _head.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private fun change(what: String, keepPlaying: Boolean = false, f: (FilmProject) -> FilmProject) {
        if (!_loaded.value) return
        commitNow(edits.flush())
        val old = _project.value
        val next = f(old)
        _draft.value = null
        if (next == old) return
        app.log("UI: phim: $what")
        if (!keepPlaying) stopPlaying()
        undo.addLast(old)
        while (undo.size > MAX_UNDO) undo.removeFirst()
        redo.clear()
        put(next)
    }

    private fun put(next: FilmProject) {
        _project.value = next
        _head.update { it.coerceIn(0, next.totalMs) }
        _history.value = EditorUi.History(undo.isNotEmpty(), redo.isNotEmpty())
        writes.trySend(next)
    }

    fun undo() {
        commitNow(edits.flush())
        step(undo, redo)
    }

    fun redo() {
        commitNow(edits.flush())
        step(redo, undo)
    }

    private fun step(from: ArrayDeque<FilmProject>, to: ArrayDeque<FilmProject>) {
        val next = from.removeLastOrNull() ?: return
        stopPlaying()
        _draft.value = null
        to.addLast(_project.value)
        put(next)
    }

    // --- Clip ---

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    fun import(uris: List<Uri>) {
        if (uris.isEmpty() || _importing.value) return
        _importing.value = true
        viewModelScope.launch(safe) {
            try {
                val read = uris.map { probe.open(it) }
                val good = read.filterNotNull()
                val room = FilmRules.MAX_CLIPS - _project.value.clips.size
                val at = _project.value.totalMs
                if (good.isNotEmpty()) change("thêm ${good.size} clip") { FilmOps.add(it, good) }
                if (good.isNotEmpty() && room > 0) seek(at)
                val bad = read.size - good.size
                when {
                    bad > 0 -> _messages.tryEmit("Không đọc được $bad clip. Nên quay ở dạng XAVC S hoặc MP4.")
                    good.size > room -> _messages.tryEmit("Mỗi phim tối đa ${FilmRules.MAX_CLIPS} đoạn")
                }
            } finally {
                _importing.value = false
            }
        }
    }

    private fun current(p: FilmProject = film.value): Pair<Int, FilmClip>? =
        FilmOps.at(p, _head.value)?.let { it.index to p.clips[it.index] }

    fun select(index: Int) = seek(FilmOps.startOf(_project.value, index))

    /** Đang kéo một đầu của clip [id]: xem trước đúng khung ở đầu đó. */
    fun dragTrim(id: String, inMs: Long, outMs: Long) {
        stopPlaying()
        val base = _project.value
        val now = film.value.clips.firstOrNull { it.id == id } ?: return
        val next = FilmOps.trim(_draft.value ?: base, id, inMs, outMs)
        _draft.value = next
        val i = next.clips.indexOfFirst { it.id == id }
        val start = FilmOps.startOf(next, i)
        _head.value = if (inMs != now.inMs) start else (start + next.clips[i].playMs - LAST_FRAME_MS).coerceAtLeast(start)
    }

    fun commitDraft(what: String, keepPlaying: Boolean = false) {
        val d = _draft.value ?: return
        change(what, keepPlaying) { d }
    }

    /** Bỏ phần trước ([before]) hoặc sau chỗ đang xem của clip này. */
    fun cutHere(before: Boolean) {
        val spot = FilmOps.at(_project.value, _head.value) ?: return
        val c = _project.value.clips[spot.index]
        change(if (before) "bỏ đoạn đầu" else "bỏ đoạn cuối") {
            FilmOps.trim(it, c.id, if (before) spot.sourceMs else c.inMs, if (before) c.outMs else spot.sourceMs)
        }
        if (before) seek(FilmOps.startOf(_project.value, spot.index))
    }

    fun split() {
        val next = FilmOps.split(_project.value, _head.value, UUID.randomUUID().toString())
        if (next == null) {
            _messages.tryEmit("Chỗ này sát mép clip quá. Kéo tới giữa clip rồi tách.")
        } else {
            change("tách clip") { next }
        }
    }

    fun remove() {
        val (i, c) = current() ?: return
        change("xóa clip") { FilmOps.remove(it, c.id) }
        seek(FilmOps.startOf(_project.value, i.coerceAtMost(_project.value.clips.lastIndex.coerceAtLeast(0))))
    }

    fun move(by: Int) {
        val (_, c) = current() ?: return
        change("dời clip") { FilmOps.move(it, c.id, by) }
        select(_project.value.clips.indexOfFirst { it.id == c.id })
    }

    fun setSpeed(speed: Float) {
        val (i, c) = current() ?: return
        change("tốc độ $speed") { FilmOps.setSpeed(it, c.id, speed) }
        select(i)
    }

    fun toggleMute() {
        val (_, c) = current() ?: return
        change("tiếng clip") { p -> FilmOps.edit(p, c.id) { it.copy(muted = !it.muted) } }
    }

    fun dragFocus(value: Float, sideways: Boolean) {
        val (_, c) = current() ?: return
        _draft.value = FilmOps.edit(film.value, c.id) { if (sideways) it.copy(focusX = value) else it.copy(focusY = value) }
    }

    // --- Màu ---

    private val edits = SliderEdits()

    override fun sliderPressed() = edits.pressed()
    override fun sliderTapped() = edits.tapReleased()

    override fun drag(a: Adjust, v: Float) {
        if (edits.change(a, v)) _draft.value = film.value.let { it.copy(look = it.look.with(a, v)) }
    }

    override fun commitDrag() = commitNow(edits.finish())
    override fun reset(a: Adjust) = commitNow(edits.reset(a))

    private fun commitNow(actions: List<SliderEdits.Action>) {
        for (a in actions) {
            when (a) {
                is SliderEdits.Action.Commit -> look("${a.adjust} = ${a.value}") { it.with(a.adjust, a.value) }
                is SliderEdits.Action.Reset -> look("bỏ ${a.adjust}") { it.without(a.adjust) }
                is SliderEdits.Action.CommitLater -> viewModelScope.launch(safe) {
                    delay(TAP_DELAY_MS)
                    commitNow(edits.fire(a.token))
                }
            }
        }
    }

    private fun look(what: String, f: (EditLayer) -> EditLayer) = change(what, keepPlaying = true) { it.copy(look = f(it.look)) }

    fun resetHsl() = look("bỏ chỉnh từng màu") { l -> l.copy(values = l.values - Adjust.hsl.toSet()) }

    fun pickLut(ref: LutRef?) = look("LUT") { it.withLut(ref) }

    private val _library = MutableStateFlow<LutSnapshot?>(null)
    val library: StateFlow<LutSnapshot?> = _library.asStateFlow()

    fun refreshLuts() {
        viewModelScope.launch(safe + Dispatchers.IO) { _library.value = app.withLuts { LutSnapshot(it.groups, it.entries) } }
    }

    private val _combos = MutableStateFlow<List<Recipe>>(emptyList())
    val combos: StateFlow<List<Recipe>> = _combos.asStateFlow()

    private fun refreshCombos(first: () -> Unit = {}) {
        viewModelScope.launch(safe + Dispatchers.IO) {
            first()
            _combos.value = app.recipes.list()
        }
    }

    fun reloadCombos() = refreshCombos()

    fun applyCombo(name: String) {
        val r = _combos.value.firstOrNull { it.name == name } ?: return
        look("combo") { r.layer }
    }

    fun saveCombo(name: String) {
        val layer = _project.value.look
        refreshCombos { app.recipes.save(Recipe(name, layer)) }
    }

    fun deleteCombo(name: String) = refreshCombos { app.recipes.delete(name) }

    val params: StateFlow<EditParams> = film.map { FilmLook.params(it.look) }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, FilmLook.params(EditLayer()))

    @OptIn(ExperimentalCoroutinesApi::class)
    private val lut: StateFlow<Pair<String, CubeLut?>?> = params.map { it.lutId }.distinctUntilChanged()
        .mapLatest { id -> id?.let { it to loadLut(it) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** LUT đang chọn đã bị xóa khỏi thư viện. */
    val lutMissing: StateFlow<Boolean> = lut.map { it != null && it.second == null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private suspend fun loadLut(id: String): CubeLut? = try {
        withContext(Dispatchers.IO) { app.withLuts { it.get(id) } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        app.log("Phim: không nạp được LUT: ${e.javaClass.simpleName}")
        null
    }

    // --- Khung ---

    fun setFrame(f: FilmFrame) = change("khung ${f.labelVi}") { it.copy(frame = f) }
    fun setFit(f: FilmFit) = change("đặt clip ${f.labelVi}") { it.copy(fit = f) }

    /** (có file logo, bật). */
    val hasLogo: StateFlow<Boolean> = app.logoRevision.map { hasLogoFile() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, hasLogoFile())

    private fun hasLogoFile() = app.settings.get().logo.fileHash != null

    fun setLogo(on: Boolean) = change("logo $on") { it.copy(withLogo = on && hasLogoFile()) }

    // --- Nhạc ---

    private val music = MusicPlayer(application, app::log)
    private val _own = MutableStateFlow<FilmMusic?>(null)
    private val _musicLoading = MutableStateFlow(false)
    val musicLoading: StateFlow<Boolean> = _musicLoading.asStateFlow()
    private val _musicError = MutableStateFlow<String?>(null)
    val musicError: StateFlow<String?> = _musicError.asStateFlow()
    private val _listening = MutableStateFlow<String?>(null)
    val listening: StateFlow<String?> = _listening.asStateFlow()

    /** Bài người dùng đã nạp gần nhất, kể cả khi đang chọn bài khác. */
    val own: StateFlow<MusicUi?> = _own.map { m -> store.musicFile(m)?.let { MusicUi(it, m?.name ?: it.name, m?.fileMs ?: 0) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setPick(pick: MusicPick) {
        stopListening()
        _musicError.value = null
        val volume = _project.value.music?.volume ?: FilmMusic().volume
        val next = when (pick) {
            is MusicPick.Track -> FilmMusic(track = pick.id, name = Songs.byId(pick.id)?.nameVi, volume = volume)
            MusicPick.Own -> _own.value?.copy(volume = volume)
            else -> null
        }
        change("nhạc") { it.copy(music = next) }
    }

    fun dragMusic(f: (FilmMusic) -> FilmMusic) {
        val p = film.value
        val next = f(p.music ?: return)
        _draft.value = p.copy(music = next)
        if (_playing.value != null) music.setVolume(next.volume)
    }

    fun dragClipVolume(v: Float) {
        _draft.value = film.value.copy(clipVolume = v)
        player.setClipVolume(v)
    }

    fun pickMusic(uri: Uri) {
        if (_musicLoading.value) return
        _musicLoading.value = true
        _musicError.value = null
        viewModelScope.launch(safe) {
            try {
                val file = app.filmMusicCache.importMusic(app.contentResolver, uri)
                val us = withContext(Dispatchers.IO) { MusicProbe.durationUs(file) } ?: throw VideoError("Không đọc được file nhạc")
                MusicPlan.problem(us)?.let { throw VideoError(it) }
                val name = withContext(Dispatchers.IO) { nameOf(uri) } ?: "Nhạc của bạn"
                val stored = withContext(Dispatchers.IO) { store.adoptMusic(file, System.currentTimeMillis()) }
                _own.value = FilmMusic(file = stored, name = name, fileMs = us / 1000)
                setPick(MusicPick.Own)
            } catch (e: CancellationException) {
                throw e
            } catch (e: VideoError) {
                _musicError.value = e.messageVi
            } catch (e: Exception) {
                app.log("Phim: nhạc lỗi ${e.javaClass.simpleName}")
                _musicError.value = "Không đọc được file nhạc"
            } finally {
                _musicLoading.value = false
            }
        }
    }

    private fun nameOf(uri: Uri): String? = try {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    fun listen(song: Song) {
        val same = _listening.value == song.id
        stopPlaying()
        stopListening()
        if (same) return
        _listening.value = song.id
        viewModelScope.launch(safe) {
            val file = app.filmMusicCache.song(song, LISTEN_MS)
            if (_listening.value != song.id) return@launch
            val ended = { if (_listening.value == song.id) _listening.value = null }
            if (!music.play(file, 0, onEnd = ended)) ended()
        }
    }

    private fun stopListening() {
        if (_listening.value == null) return
        _listening.value = null
        music.stop()
    }

    // --- Hình đang xem ---

    /** Một khung gốc của clip và chỗ của nó; [bitmap] = null khi không đọc được. */
    private class Shot(val clipId: String, val uri: String, val ms: Long, val bitmap: Bitmap?)

    private val _shot = MutableStateFlow<Shot?>(null)
    private val _placed = MutableStateFlow<PreviewImage?>(null)

    /** Khung đang xem đã đặt vào khung phim, chưa có màu: để làm ảnh nhỏ của dải LUT. */
    val placed: StateFlow<PreviewImage?> = _placed.asStateFlow()

    private val _still = MutableStateFlow<Bitmap?>(null)
    val still: StateFlow<Bitmap?> = _still.asStateFlow()

    private val _clipError = MutableStateFlow<String?>(null)
    val clipError: StateFlow<String?> = _clipError.asStateFlow()

    private val _comparing = MutableStateFlow(false)
    val comparing: StateFlow<Boolean> = _comparing.asStateFlow()

    fun compare(on: Boolean) {
        _comparing.value = on
    }

    fun seek(ms: Long) {
        stopPlaying()
        _head.value = ms.coerceIn(0, _project.value.totalMs)
    }

    /** Nhích [by] khung hình. */
    fun nudge(by: Int) = seek(_head.value + by * 1000L / FilmRules.FPS)

    suspend fun thumb(clip: FilmClip): Bitmap? = stills.thumb(clip)

    private val thumbCache = LruCache<String, Bitmap>(80)
    private val thumbGate = Mutex()

    /** Khung đang xem qua LUT [entry], cho dải LUT. */
    suspend fun lutThumb(image: PreviewImage, entry: LutEntry?): Bitmap? {
        if (entry == null) return image.small
        val key = "${image.photoId}|${entry.id}|${entry.contentHash}"
        return thumbCache.get(key) ?: thumbGate.withLock {
            thumbCache.get(key) ?: loadLut(entry.id)?.let { l ->
                stills.paint(image.small, EditParams(entry.id, emptyMap()), l, null).also { thumbCache.put(key, it) }
            }
        }
    }

    private suspend fun trackHead() {
        combine(film, _head, _playing) { p, ms, playing ->
            if (playing != null) null else FilmOps.at(p, ms)?.let { p.clips[it.index] to it.sourceMs }
        }.distinctUntilChanged { a, b -> a?.first?.id == b?.first?.id && a?.second == b?.second }.collectLatest { want ->
            if (want == null) {
                if (film.value.clips.isEmpty()) {
                    _shot.value = null
                    _clipError.value = null
                }
                return@collectLatest
            }
            val (c, ms) = want
            val had = _shot.value
            if (had != null && had.uri == c.uri && had.ms == ms && had.bitmap != null) {
                _shot.value = Shot(c.id, c.uri, ms, had.bitmap)
                return@collectLatest
            }
            // Đang kéo: hiện khung gần nhất cho nhanh, dừng tay mới lấy đúng khung.
            stills.raw(c, ms, exact = false)?.let { _shot.value = Shot(c.id, c.uri, ms, it) }
            delay(SETTLE_MS)
            val exact = stills.raw(c, ms, exact = true)
            _shot.value = Shot(c.id, c.uri, ms, exact)
            _clipError.value = if (exact == null) "Không mở được ${c.name}. Clip đã bị xóa, thẻ nhớ đã rút hoặc điện thoại không đọc được." else null
        }
    }

    private suspend fun placeShots() {
        var last: List<Any?>? = null
        combine(_shot, film) { s, p -> s to p }.conflate().collect { (s, p) ->
            val c = p.clips.firstOrNull { it.id == s?.clipId }
            val raw = s?.bitmap
            if (c == null || raw == null) {
                last = null
                _placed.value = null
                return@collect
            }
            val key = listOf(System.identityHashCode(raw), p.frame, p.fit, c.focusX, c.focusY)
            if (key == last) return@collect
            last = key
            val full = stills.place(raw, c, p)
            placedArea = stills.area(raw, full, c, p)
            val k = SMALL_EDGE.toFloat() / maxOf(full.width, full.height)
            val small = Bitmap.createScaledBitmap(full, (full.width * k).toInt(), (full.height * k).toInt(), true)
            _placed.value = PreviewImage(key.joinToString("|"), full, small)
        }
    }

    // --- Làm đẹp trên hình đứng ---

    private var placedArea = CropRect(0, 0, 1, 1)

    /** Mặt nạ da của khung đang xem: khóa của khung và kết quả. */
    private val _skin = MutableStateFlow<Pair<String, LiveSkin?>?>(null)

    /** Đang bật làm đẹp mà khung đang xem không có da hay mặt người nào. */
    val noSkin: StateFlow<Boolean> = combine(_skin, _placed) { s, img ->
        img != null && s?.first == img.photoId && s.second?.masks?.skin?.all { it.toInt() == 0 } == true
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Dừng ở một khung thì mới đo da của khung đó; lúc đang kéo hình lên ngay, chưa làm đẹp. */
    private suspend fun findSkin() {
        combine(_placed, params) { img, prm -> img?.takeIf { LiveSkin.wanted(prm) } }
            .distinctUntilChanged { a, b -> a?.photoId == b?.photoId }
            .collectLatest { img ->
                if (img == null || _skin.value?.first == img.photoId) return@collectLatest
                val area = placedArea
                delay(SKIN_SETTLE_MS)
                val found = try {
                    stills.skin(models, img.full, area)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    app.log("Phim: không đo được da: ${(e.cause ?: e).javaClass.simpleName}")
                    _messages.tryEmit(FilmErrors.BEAUTY)
                    null
                }
                _skin.value = img.photoId to found
            }
    }

    private suspend fun paintStills() {
        combine(
            _placed, combine(params, _skin, ::Pair), lut, _comparing,
            combine(film.map { it.withLogo }, app.logoRevision) { on, rev -> on to rev },
        ) { img, (prm, skin), l, raw, logo ->
            Look(img, prm, l, raw, logo.first, skin?.takeIf { it.first == img?.photoId }?.second)
        }.conflate().collect { k ->
            val img = k.image
            _still.value = when {
                img == null -> null
                k.raw -> img.full
                // LUT vừa đổi mà chưa nạp xong: chờ, đừng nháy sang hình không LUT.
                k.params.lutId != k.lut?.first -> return@collect
                else -> stills.paint(img.full, k.params, k.lut?.second, if (k.logo) FilmLogo.file(app) else null, k.skin)
            }
        }
    }

    private class Look(
        val image: PreviewImage?,
        val params: EditParams,
        val lut: Pair<String, CubeLut?>?,
        val raw: Boolean,
        val logo: Boolean,
        val skin: LiveSkin?,
    )

    // --- Phát thử ---

    /** Đang phát: [shown] = hình đã lên, [index] = clip đang phát. */
    data class Playing(val shown: Boolean, val index: Int)

    private val player = FilmPlayer(application, app::log)
    private val _playing = MutableStateFlow<Playing?>(null)
    val playing: StateFlow<Playing?> = _playing.asStateFlow()
    private var ticker: Job? = null
    @Volatile private var live: FilmPaint? = null

    fun attach(view: TextureView?) = player.attach(view)

    fun togglePlay() {
        if (_playing.value != null) return stopPlaying()
        commitNow(edits.flush())
        val p = _project.value
        if (p.clips.isEmpty()) return
        if (p.clips.any { it.hdr }) {
            _messages.tryEmit("Phim có clip HDR nên không phát thử được, vẫn xem từng khung và tạo video được.")
            return
        }
        stopListening()
        // Đang ở cuối phim thì phát lại từ đầu.
        if (_head.value >= p.totalMs - LAST_FRAME_MS) _head.value = 0
        val from = FilmOps.at(p, _head.value) ?: return
        _playing.value = Playing(shown = false, index = from.index)
        refreshLive()
        val events = object : FilmPlayer.Events {
            override fun onShown() = _playing.update { it?.copy(shown = true) }
            override fun onClip(index: Int) {
                _playing.update { it?.copy(index = index) }
                refreshLive()
            }

            override fun onEnd() = stopPlaying()
            override fun onError(code: Int) {
                stopPlaying()
                _messages.tryEmit(FilmErrors.previewVi(code))
            }
        }
        val start = live ?: return stopPlaying()
        val beauty = FilmEffect.Beauty(models, live = true, log = app::log) { _messages.tryEmit("Phát thử không làm đẹp được trên máy này") }
        player.start(p, from, alone = p.music == null, beauty = beauty, paint = { live ?: start }, events = events)
        ticker = viewModelScope.launch(safe) {
            launch { playMusic(p) }
            while (true) {
                delay(TICK_MS)
                player.spot()?.let { _head.value = FilmOps.timeOf(p, it.index, it.sourceMs) }
            }
        }
    }

    /** Nhạc nền lúc phát thử: vào đúng chỗ tương ứng của bài, hết bài thì phát lại. */
    private suspend fun playMusic(p: FilmProject) {
        val m = p.music ?: return
        val song = Songs.byId(m.track)
        val file: File
        val passes: List<MusicPass>
        if (song != null) {
            val ms = p.totalMs.coerceAtMost(SONG_MS)
            file = app.filmMusicCache.song(song, ms.toInt())
            passes = FilmSound.passes(ms, 0, p.totalMs)
        } else {
            file = store.musicFile(m) ?: return
            passes = FilmSound.passes(m.fileMs, m.startMs, p.totalMs)
        }
        if (_playing.value == null) return
        val at = _head.value
        val pass = passes.lastOrNull { it.offsetMs <= at } ?: return
        fun loop(from: Long) {
            viewModelScope.launch(safe) {
                if (_playing.value == null) return@launch
                music.play(file, from, film.value.music?.volume ?: m.volume) {
                    if (music.interrupted) stopPlaying() else loop(0)
                }
            }
        }
        loop(pass.startMs + (at - pass.offsetMs))
    }

    fun stopPlaying() {
        if (_playing.value == null) return
        player.spot()?.let { _head.value = FilmOps.timeOf(_project.value, it.index, it.sourceMs) }
        if (_playing.value?.shown == true) player.grab()?.let { _still.value = it }
        ticker?.cancel()
        ticker = null
        player.stop()
        music.stop()
        _playing.value = null
    }

    /** Rời màn hình: im lặng hết. */
    fun quiet() {
        stopPlaying()
        stopListening()
    }

    private var liveLogo: Bitmap? = null

    private fun refreshLive() {
        val p = film.value
        val c = p.clips.getOrNull(_playing.value?.index ?: 0) ?: return
        val prm = if (_comparing.value) FilmLook.params(EditLayer()) else params.value
        val l = lut.value?.takeIf { it.first == prm.lutId }?.second
        if (prm.lutId != null && l == null && live != null && !lutMissing.value) return // LUT đang nạp, giữ màu cũ
        val (w, h) = FilmStills.size(p, PLAY_EDGE)
        live = FilmPaint(w, h, prm, l, p.fit, c.focusX, c.focusY, liveLogo.takeIf { p.withLogo }, c.id)
    }

    // --- Tạo video ---

    val state: StateFlow<VideoState> = app.video.state
    private val _creatingShare = MutableStateFlow(false)
    val creatingShare: StateFlow<Boolean> = _creatingShare.asStateFlow()
    private val _shareCreated = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val shareCreated: SharedFlow<String> = _shareCreated.asSharedFlow()

    /** Lý do chưa tạo được, null = được. */
    fun problem(p: FilmProject, state: VideoState, selfChecking: Boolean): String? = when {
        selfChecking -> "Đang kiểm tra dựng video"
        state is VideoState.Running -> "Đang dựng một video khác"
        _importing.value -> "Đang đọc clip…"
        else -> FilmRules.problem(p)
    }

    /** false khi đang dựng một video khác. */
    fun create(): Boolean {
        quiet()
        commitNow(edits.flush())
        val p = _project.value
        if (problem(p, state.value, VideoSelfCheck.active.value) != null) return false
        freeModels() // nhường bộ nhớ cho việc dựng
        return app.video.startWork(VideoProgress.Encoding(0f, wholeJob = true)) { dir, progress -> app.film.run(sessionId, p, dir, progress) }
    }

    fun cancel() = app.video.cancel()
    fun acknowledge() = app.video.acknowledge()

    fun createShare(clipId: String) {
        if (_creatingShare.value) return
        _creatingShare.value = true
        viewModelScope.launch(safe) {
            try {
                _shareCreated.emit(app.driveSync.createShare(sessionId, listOf("v:$clipId")).id)
                app.log("UI: tạo QR 1 phim")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.log("Phim: tạo share lỗi ${e.javaClass.simpleName}")
                _messages.tryEmit(app.getString(if (e is DriveError.NeedsSignIn) R.string.share_need_sign_in else R.string.share_create_failed))
            } finally {
                _creatingShare.value = false
            }
        }
    }

    init {
        app.scope.launch(Dispatchers.IO + safe) {
            for (p in writes) {
                try {
                    store.save(p)
                } catch (e: Exception) {
                    app.log("Phim: không ghi được: ${e.javaClass.simpleName}")
                }
            }
        }
        viewModelScope.launch(safe) {
            val p = withContext(Dispatchers.IO) { store.load().also { store.sweep(it) } }
            _own.value = p.music?.takeIf { it.file != null }
            _project.value = if (p == FilmProject()) p.copy(withLogo = VideoUiLogic.logoSwitch(hasLogoFile(), app.settings.get().logo.onSave).second) else p
            _loaded.value = true
        }
        refreshLuts()
        refreshCombos()
        viewModelScope.launch(safe) { trackHead() }
        viewModelScope.launch(safe) { placeShots() }
        viewModelScope.launch(safe) { findSkin() }
        viewModelScope.launch(safe) { paintStills() }
        viewModelScope.launch(safe) {
            combine(film.map { FilmStills.size(it, PLAY_EDGE) }.distinctUntilChanged(), app.logoRevision) { size, _ -> size }.collectLatest { (w, h) ->
                liveLogo = FilmLogo.layer(app, w, h)
                refreshLive()
            }
        }
        viewModelScope.launch(safe) { combine(film, params, lut, _comparing) { _, _, _, _ -> }.collect { refreshLive() } }
    }

    override fun onCleared() {
        commitNow(edits.flush())
        quiet()
        writes.close()
        freeModels()
    }

    private fun freeModels() {
        app.scope.launch(Dispatchers.Default + safe) { models.release() }
    }

    private companion object {
        const val MAX_UNDO = 30
        const val TAP_DELAY_MS = 350L
        const val SETTLE_MS = 120L

        /** Dài hơn lúc giải mã khung chính xác, để không đo da hai lần cho một chỗ dừng. */
        const val SKIN_SETTLE_MS = 350L
        const val LAST_FRAME_MS = 40L
        const val TICK_MS = 80L
        const val LISTEN_MS = 20_000
        const val SONG_MS = 180_000L
        const val SMALL_EDGE = 200
        const val PLAY_EDGE = 1280
    }
}
