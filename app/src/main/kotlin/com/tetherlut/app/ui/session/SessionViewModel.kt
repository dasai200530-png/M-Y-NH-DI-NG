package com.tetherlut.app.ui.session

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.media.PhotoImporter
import com.tetherlut.app.media.RawListExporter
import com.tetherlut.app.quality.QualityProgress
import com.tetherlut.app.render.RenderKeys
import com.tetherlut.app.ui.photos.PhotosLogic
import com.tetherlut.edit.quality.QualityFlag
import kotlinx.coroutines.flow.map
import com.tetherlut.edit.logo.LogoLayout
import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.session.Cull
import com.tetherlut.edit.session.NextPhoto
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import com.tetherlut.edit.store.Recipe
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.lut.LutEntry
import java.io.File
import java.time.ZoneId
import java.util.UUID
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
import kotlinx.coroutines.withContext

class SessionViewModel(application: Application, savedState: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as TetherApp
    private val repo = app.repository
    val sessionId: String = checkNotNull(savedState["sessionId"])

    private val safe = CoroutineExceptionHandler { _, e -> app.log("Màn buổi: lỗi $e") }

    val session: StateFlow<Session?> = repo.observe(sessionId)

    /** Ảnh đã Lưu mà có chỉnh mới chưa Lưu (`saved.renderKey` ≠ khóa hiện tại). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val unsaved: StateFlow<Set<String>> = combine(session, app.analysis.status, app.logoRevision) { s, _, _ -> s }
        .mapLatest { s ->
            if (s == null) return@mapLatest emptySet()
            val entries = app.withLuts { it.entries }
            val logoKey = LogoLayout.photoKey(app.settings.get().logo)
            s.photos.values.filter { p ->
                val saved = p.saved ?: return@filter false
                runCatching {
                    RenderKeys.current(s, p.id, entries, logoKey) { app.analysis.cachedKey(s.id, p.id) } != saved.renderKey
                }.getOrDefault(false)
            }.map { it.id }.toSet()
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /**
     * Khóa hiện tại của từng ảnh ghép (null = mẫu không còn); so với `saved.renderKey` bằng
     * `CollageViewModelLogic.changedSinceSaved` để biết "đã đổi sau khi lưu".
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val collageKeys: StateFlow<Map<String, String?>> =
        combine(session, app.analysis.status, app.logoRevision, app.templates.revision) { s, _, _, _ -> s }
            .mapLatest { s ->
                if (s == null) return@mapLatest emptyMap()
                // Chờ thư viện LUT nạp xong: `currentKey` đọc `luts.entries` (không bắt đợi thì khóa tính theo danh sách rỗng).
                app.withLuts { }
                s.collages.associate { c -> c.id to runCatching { app.collageExporter.currentKey(s, c) }.getOrNull() }
            }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Cờ lọc ảnh hỏng của buổi này (photoId → lý do); ảnh đã bỏ đánh dấu có tập rỗng. */
    val qualityFlags: StateFlow<Map<String, Set<QualityFlag>>> = app.quality.flags(sessionId)

    /** Tiến độ lọc, chỉ khi đang lọc chính buổi này. */
    val qualityProgress: StateFlow<QualityProgress?> = app.quality.progress
        .map { if (it?.sessionId == sessionId) it else null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun startQuality() {
        val s = session.value ?: return
        app.log("UI: lọc ảnh hỏng buổi $sessionId")
        app.quality.start(s)
    }

    fun cancelQuality() = app.quality.cancel()

    fun dismissFlag(photoId: String) = app.quality.dismiss(sessionId, photoId)

    fun removeVideo(clipId: String) = change { SessionOps.removeVideo(it, clipId) }

    fun deleteCollage(collageId: String) = change { SessionOps.removeCollage(it, collageId) }

    private val _recipes = MutableStateFlow<List<Recipe>>(emptyList())
    val recipes: StateFlow<List<Recipe>> = _recipes.asStateFlow()

    private val _selected = MutableStateFlow<String?>(null)
    val selectedPhotoId: StateFlow<String?> = _selected.asStateFlow()

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _luts = MutableStateFlow<List<LutEntry>>(emptyList())

    /** LUT trong thư viện, cho dải màu một chạm ở màn Chụp. */
    val luts: StateFlow<List<LutEntry>> = _luts.asStateFlow()

    init {
        viewModelScope.launch(safe) { repo.setActive(sessionId) }
        refreshRecipes()
        refreshLuts()
    }

    fun refreshLuts() {
        viewModelScope.launch(safe) { _luts.value = app.withLuts { it.entries.toList() } }
    }

    /** Đổi màu của ảnh đang xem (null = Gốc). */
    fun chooseLut(photoId: String, id: String?) = change { s ->
        NextPhoto.chooseLut(s, photoId, id?.let { LutRef.Use(it) } ?: LutRef.None)
    }

    /** Màu của ảnh đang xem cho mọi ảnh của buổi. */
    fun lutForAll(photoId: String) = change { NextPhoto.lutForAll(it, photoId) }

    fun toggleCull(photoId: String, c: Cull) = change { PhotosLogic.toggleCull(it, photoId, c) }

    // --- Ảnh sau: ảnh mới về nhận chỉnh gì (ảnh đã chụp không đổi) ---

    fun nextLike(photoId: String, number: Int) {
        change { NextPhoto.like(it, photoId) }
        _messages.tryEmit(app.getString(R.string.next_like, number))
    }

    fun nextCombo(combo: Recipe) {
        change { NextPhoto.combo(it, combo.name, combo.layer) }
        _messages.tryEmit(app.getString(R.string.next_combo, combo.name))
    }

    fun nextOriginal() {
        change(NextPhoto::original)
        _messages.tryEmit(app.getString(R.string.next_original))
    }

    fun toggleNextLock() = change(NextPhoto::toggleLock)

    fun refreshRecipes() {
        viewModelScope.launch(safe + Dispatchers.IO) { _recipes.value = app.recipes.list() }
    }

    /** `null` = "Không dùng công thức". */
    fun applyRecipe(recipe: Recipe?) = change { SessionOps.applyRecipe(it, recipe?.name, recipe?.layer ?: EditLayer()) }

    fun saveCurrentRecipe(name: String) {
        val s = session.value ?: return
        app.scope.launch(Dispatchers.IO) {
            try {
                app.recipes.save(Recipe(name, s.recipeLayer))
                repo.update(sessionId) { it.copy(recipeName = name) }
                _messages.tryEmit(app.getString(R.string.recipe_saved, name))
            } catch (e: Exception) {
                app.log("Lưu công thức lỗi: $e")
                _messages.tryEmit(app.getString(R.string.action_failed))
            }
            refreshRecipes()
        }
    }

    fun renameScene(sceneId: String, name: String) = change { SessionOps.renameScene(it, sceneId, name) }

    fun mergeWithPrevious(sceneId: String) = change { s ->
        val i = s.scenes.indexOfFirst { it.id == sceneId }
        if (i <= 0) s else SessionOps.mergeScenes(s, keepId = s.scenes[i - 1].id, mergeId = sceneId)
    }

    fun splitAtSelected(sceneId: String) {
        val photoId = _selected.value ?: return
        change { SessionOps.splitScene(it, sceneId, photoId) { UUID.randomUUID().toString() } }
        _selected.value = null
    }

    fun toggleSelect(photoId: String) {
        _selected.value = if (_selected.value == photoId) null else photoId
    }

    /** Sao chép ảnh vào Buổi; chạy ở scope của app để không dừng giữa chừng khi rời màn hình. */
    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _importing.value = true
        app.log("UI: nhập ${uris.size} ảnh vào buổi $sessionId")
        app.scope.launch {
            try {
                val outcome = PhotoImporter(app, app.store, app::log).import(sessionId, uris, System.currentTimeMillis())
                repo.addPhotos(sessionId, outcome.photos)
                app.log("Nhập xong: ${outcome.photos.size} ảnh, lỗi ${outcome.failed.size}: ${outcome.failed}")
                _messages.tryEmit(app.getString(R.string.import_done, outcome.photos.size))
                if (outcome.failed.isNotEmpty()) {
                    _messages.tryEmit(app.getString(R.string.import_failed, outcome.failed.joinToString(", ")))
                }
            } catch (e: Exception) {
                app.log("Nhập ảnh lỗi: $e")
                _messages.tryEmit(app.getString(R.string.action_failed))
            } finally {
                _importing.value = false
            }
        }
    }

    /** Ghi CSV danh sách RAW ra `cache/share/` để chia sẻ; null nếu lỗi (đã ghi log). */
    suspend fun writeRawList(): File? = withContext(Dispatchers.IO) {
        val s = session.value ?: return@withContext null
        try {
            val csv = app.withLuts { l ->
                RawListExporter.csv(s, { id -> l.entries.firstOrNull { it.id == id }?.name }, ZoneId.systemDefault())
            }
            val name = s.name.replace(Regex("[/\\\\:*?\"<>|]"), "").trim().ifEmpty { "buoi" }
            File(File(app.cacheDir, "share"), "RAW - $name.csv").also { AtomicFiles.writeText(it, csv) }
        } catch (e: Exception) {
            app.log("Tạo danh sách RAW lỗi: $e")
            null
        }
    }

    private fun change(f: (Session) -> Session) {
        viewModelScope.launch(safe) { repo.update(sessionId, f) }
    }
}
