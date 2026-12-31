package com.tetherlut.app.ui.video

import android.app.Application
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.common.ButtonIcon
import com.tetherlut.app.video.ClipFrames
import com.tetherlut.app.video.VideoError
import com.tetherlut.edit.music.Song
import com.tetherlut.edit.music.Songs
import com.tetherlut.edit.video.Transition
import com.tetherlut.edit.video.template.AssetKind
import com.tetherlut.edit.video.template.FrameStyle
import com.tetherlut.edit.video.template.SlotMotion
import com.tetherlut.edit.video.template.TemplateRules
import com.tetherlut.edit.video.template.TemplateSlot
import com.tetherlut.edit.video.template.TextAnim
import com.tetherlut.edit.video.template.TextFont
import com.tetherlut.edit.video.template.TextPos
import com.tetherlut.edit.video.template.TextSize
import com.tetherlut.edit.video.template.VideoTemplate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Chỗ gắn một file vào mẫu. */
sealed interface AssetTarget {
    val kind: AssetKind

    data object Music : AssetTarget { override val kind = AssetKind.AUDIO }
    data object Frame : AssetTarget { override val kind = AssetKind.IMAGE }
    data object Intro : AssetTarget { override val kind = AssetKind.VIDEO }
    data object Outro : AssetTarget { override val kind = AssetKind.VIDEO }
    data class SlotOverlay(val index: Int) : AssetTarget { override val kind = AssetKind.IMAGE }
}

class TemplateEditorViewModel(application: Application, savedState: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as TetherApp
    private val store = app.videoTemplates
    private val id: String = checkNotNull(savedState["templateId"])

    private val _draft = MutableStateFlow<VideoTemplate?>(null)
    val draft: StateFlow<VideoTemplate?> = _draft.asStateFlow()

    private val _dirty = MutableStateFlow(false)
    val dirty: StateFlow<Boolean> = _dirty.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _missing = MutableStateFlow(false)
    val missing: StateFlow<Boolean> = _missing.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _saved = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val saved: SharedFlow<Unit> = _saved.asSharedFlow()

    init {
        viewModelScope.launch {
            val t = runCatching { store.get(id) }.getOrNull()
            if (t == null || t.builtIn) _missing.value = true else _draft.value = t
        }
    }

    private fun change(f: (VideoTemplate) -> VideoTemplate) {
        _draft.update { it?.let(f) }
        _dirty.value = true
    }

    fun setName(name: String) = change { it.copy(name = name.take(TemplateRules.MAX_NAME)) }

    fun setFont(f: TextFont) = change { it.copy(font = f) }

    fun setFrameStyle(f: FrameStyle) = change { it.copy(frameStyle = f) }

    fun setTrack(id: String?) = change { it.copy(track = id) }

    fun asset(t: VideoTemplate, name: String?) = store.asset(t, name)

    fun setTransition(t: Transition) = change { it.copy(transition = t) }

    fun setTransitionMs(ms: Int) = change { it.copy(transitionMs = ms.coerceIn(0, TemplateRules.MAX_TRANSITION_MS)) }

    fun updateSlot(i: Int, f: (TemplateSlot) -> TemplateSlot) = change { t ->
        t.copy(slots = t.slots.mapIndexed { k, s -> if (k == i) f(s) else s })
    }

    fun addSlot() = change { t ->
        if (t.slots.size >= TemplateRules.MAX_SLOTS) {
            _messages.tryEmit("Mẫu có tối đa ${TemplateRules.MAX_SLOTS} ô")
            t
        } else {
            val last = t.slots.lastOrNull()
            t.copy(slots = t.slots + TemplateSlot(durationMs = last?.durationMs ?: 2500, motion = last?.motion ?: SlotMotion.ZOOM_IN))
        }
    }

    fun duplicateSlot(i: Int) = change { t ->
        if (t.slots.size >= TemplateRules.MAX_SLOTS) t
        else t.copy(slots = t.slots.toMutableList().apply { add(i + 1, t.slots[i]) })
    }

    fun removeSlot(i: Int) = change { t ->
        if (t.slots.size <= 1) t else t.copy(slots = t.slots.filterIndexed { k, _ -> k != i })
    }

    fun moveSlot(i: Int, delta: Int) = change { t ->
        val j = i + delta
        if (j !in t.slots.indices) t
        else t.copy(slots = t.slots.toMutableList().apply { add(j, removeAt(i)) })
    }

    fun clearAsset(target: AssetTarget) = change { t ->
        when (target) {
            AssetTarget.Music -> t.copy(music = null, musicName = null)
            AssetTarget.Frame -> t.copy(frame = null)
            AssetTarget.Intro -> t.copy(intro = null)
            AssetTarget.Outro -> t.copy(outro = null)
            is AssetTarget.SlotOverlay -> t.copy(slots = t.slots.mapIndexed { k, s -> if (k == target.index) s.copy(overlay = null) else s })
        }
    }

    fun pickAsset(target: AssetTarget, uri: Uri) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            try {
                val resolver = getApplication<Application>().contentResolver
                val name = store.importAsset(resolver, uri, id, target.kind)
                if (target.kind == AssetKind.VIDEO) {
                    val ms = ClipFrames.durationMs(store.dirOf(id).resolve(name))
                    if (ms == null) throw VideoError("Không đọc được video này")
                    if (ms > TemplateRules.MAX_CLIP_MS) {
                        _messages.tryEmit("Video dài hơn ${TemplateRules.MAX_CLIP_MS / 1000} giây: chỉ dùng ${TemplateRules.MAX_CLIP_MS / 1000} giây đầu")
                    }
                }
                val label = if (target == AssetTarget.Music) store.displayNameOf(resolver, uri) else null
                change { t ->
                    when (target) {
                        AssetTarget.Music -> t.copy(music = name, musicName = label ?: "Nhạc của mẫu")
                        AssetTarget.Frame -> t.copy(frame = name)
                        AssetTarget.Intro -> t.copy(intro = name)
                        AssetTarget.Outro -> t.copy(outro = name)
                        is AssetTarget.SlotOverlay ->
                            t.copy(slots = t.slots.mapIndexed { k, s -> if (k == target.index) s.copy(overlay = name) else s })
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: VideoError) {
                _messages.tryEmit(e.messageVi)
            } catch (e: Exception) {
                app.log("Mẫu video: thêm file lỗi ${e.javaClass.simpleName}")
                _messages.tryEmit("Không thêm được file này")
            } finally {
                _busy.value = false
            }
        }
    }

    fun save(thenClose: Boolean) {
        val t = _draft.value ?: return
        viewModelScope.launch {
            try {
                _draft.value = store.save(t)
                _dirty.value = false
                _messages.tryEmit("Đã lưu mẫu")
                if (thenClose) _saved.tryEmit(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.log("Mẫu video: lưu lỗi ${e.javaClass.simpleName}")
                _messages.tryEmit("Không lưu được mẫu")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplateEditorScreen(onBack: () -> Unit, vm: TemplateEditorViewModel = viewModel()) {
    val draft by vm.draft.collectAsState()
    val dirty by vm.dirty.collectAsState()
    val busy by vm.busy.collectAsState()
    val missing by vm.missing.collectAsState()
    val context = LocalContext.current
    var pending by remember { mutableStateOf<AssetTarget?>(null) }
    var askDiscard by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    LaunchedEffect(Unit) { vm.saved.collect { onBack() } }
    LaunchedEffect(missing) { if (missing) onBack() }

    val onPicked: (Uri?) -> Unit = { uri ->
        val target = pending
        pending = null
        if (uri != null && target != null) vm.pickAsset(target, uri)
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent(), onPicked)
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent(), onPicked)
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent(), onPicked)
    val pick: (AssetTarget) -> Unit = { target ->
        pending = target
        when (target.kind) {
            AssetKind.IMAGE -> imagePicker.launch("image/png")
            AssetKind.AUDIO -> audioPicker.launch("audio/*")
            AssetKind.VIDEO -> videoPicker.launch("video/mp4")
        }
    }
    val back: () -> Unit = {
        if (dirty) {
            askDiscard = true
        } else {
            onBack()
        }
    }
    BackHandler(enabled = dirty) { askDiscard = true }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.vt_editor_title)) },
                navigationIcon = {
                    IconButton(onClick = back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(onClick = { vm.save(thenClose = false) }, enabled = draft != null && !busy) {
                        ButtonIcon(Icons.Filled.Save)
                        Text(stringResource(R.string.vt_save))
                    }
                },
            )
        },
    ) { padding ->
        val t = draft
        if (t == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TemplateCover(
                            t, null, vm::asset,
                            Modifier.width(108.dp).aspectRatio(9f / 16f).clip(MaterialTheme.shapes.medium),
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = t.name,
                                onValueChange = vm::setName,
                                label = { Text(stringResource(R.string.vt_name)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(stringResource(R.string.vt_font), style = MaterialTheme.typography.titleSmall)
                            ChipRow(TextFont.entries, t.font, { it.labelVi }, vm::setFont)
                        }
                    }
                    Text(stringResource(R.string.vt_frame_style), style = MaterialTheme.typography.titleSmall)
                    ChipRow(FrameStyle.entries, t.frameStyle, { it.labelVi }, vm::setFrameStyle)
                    Text(stringResource(R.string.vt_transition), style = MaterialTheme.typography.titleSmall)
                    ChipRow(Transition.entries, t.transition, { it.labelVi }, vm::setTransition)
                    if (t.transition != Transition.CUT) {
                        Text(
                            stringResource(R.string.vt_transition_ms, VideoUiLogic.seconds(t.transitionMs)),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Slider(
                            value = t.transitionMs.toFloat(),
                            onValueChange = { vm.setTransitionMs((it / 50f).roundToInt() * 50) },
                            valueRange = 0f..TemplateRules.MAX_TRANSITION_MS.toFloat(),
                        )
                    }
                    if (t.music == null) {
                        Text(stringResource(R.string.vt_track), style = MaterialTheme.typography.titleSmall)
                        ChipRow(listOf<Song?>(null) + Songs.all, Songs.byId(t.track), { it?.nameVi ?: "Không nhạc" }) { vm.setTrack(it?.id) }
                    }
                    AssetRow(Icons.Filled.MusicNote, stringResource(R.string.vt_music), t.musicName, busy, { pick(AssetTarget.Music) }) {
                        vm.clearAsset(AssetTarget.Music)
                    }
                    AssetRow(Icons.Filled.Image, stringResource(R.string.vt_frame), t.frame, busy, { pick(AssetTarget.Frame) }) {
                        vm.clearAsset(AssetTarget.Frame)
                    }
                    AssetRow(Icons.Filled.Videocam, stringResource(R.string.vt_intro), t.intro, busy, { pick(AssetTarget.Intro) }) {
                        vm.clearAsset(AssetTarget.Intro)
                    }
                    AssetRow(Icons.Filled.Videocam, stringResource(R.string.vt_outro), t.outro, busy, { pick(AssetTarget.Outro) }) {
                        vm.clearAsset(AssetTarget.Outro)
                    }
                    Text(stringResource(R.string.vt_asset_hint), style = MaterialTheme.typography.bodySmall)
                    Text(
                        stringResource(R.string.vt_slots_title, t.slots.size, VideoUiLogic.seconds(t.slots.sumOf { it.durationMs })),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
            itemsIndexed(t.slots) { i, slot ->
                SlotCard(
                    index = i,
                    count = t.slots.size,
                    slot = slot,
                    busy = busy,
                    onChange = { f -> vm.updateSlot(i, f) },
                    onPickOverlay = { pick(AssetTarget.SlotOverlay(i)) },
                    onClearOverlay = { vm.clearAsset(AssetTarget.SlotOverlay(i)) },
                    onMove = { d -> vm.moveSlot(i, d) },
                    onDuplicate = { vm.duplicateSlot(i) },
                    onRemove = { vm.removeSlot(i) },
                )
            }
            item {
                OutlinedButton(onClick = vm::addSlot, enabled = t.slots.size < TemplateRules.MAX_SLOTS, modifier = Modifier.fillMaxWidth()) {
                    ButtonIcon(Icons.Filled.Add)
                    Text(stringResource(R.string.vt_add_slot))
                }
            }
        }
    }

    if (askDiscard) {
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text(stringResource(R.string.vt_unsaved_title)) },
            text = { Text(stringResource(R.string.vt_unsaved_body)) },
            confirmButton = {
                TextButton(onClick = {
                    askDiscard = false
                    vm.save(thenClose = true)
                }) { Text(stringResource(R.string.vt_save)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    askDiscard = false
                    onBack()
                }) { Text(stringResource(R.string.vt_discard)) }
            },
        )
    }
}

@Composable
private fun <T> ChipRow(values: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        values.forEach { v -> FilterChip(selected = v == selected, onClick = { onSelect(v) }, label = { Text(label(v)) }) }
    }
}

@Composable
private fun AssetRow(
    icon: ImageVector,
    title: String,
    current: String?,
    busy: Boolean,
    onPick: () -> Unit,
    onClear: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null)
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                current ?: stringResource(R.string.vt_none),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
            )
        }
        TextButton(onClick = onPick, enabled = !busy) {
            Text(stringResource(if (current == null) R.string.vt_pick else R.string.vt_replace))
        }
        if (current != null) {
            IconButton(onClick = onClear, enabled = !busy) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.vt_remove))
            }
        }
    }
}

@Composable
private fun SlotCard(
    index: Int,
    count: Int,
    slot: TemplateSlot,
    busy: Boolean,
    onChange: ((TemplateSlot) -> TemplateSlot) -> Unit,
    onPickOverlay: () -> Unit,
    onClearOverlay: () -> Unit,
    onMove: (Int) -> Unit,
    onDuplicate: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.vt_slot, index + 1, VideoUiLogic.seconds(slot.durationMs)),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onMove(-1) }, enabled = index > 0) {
                    Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.vt_move_up))
                }
                IconButton(onClick = { onMove(1) }, enabled = index < count - 1) {
                    Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.vt_move_down))
                }
                IconButton(onClick = onDuplicate, enabled = count < TemplateRules.MAX_SLOTS) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.vt_copy))
                }
                IconButton(onClick = onRemove, enabled = count > 1) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.vt_delete))
                }
            }
            Slider(
                value = slot.durationMs.toFloat(),
                onValueChange = { v -> onChange { it.copy(durationMs = (v / 100f).roundToInt() * 100) } },
                valueRange = TemplateRules.MIN_SLOT_MS.toFloat()..TemplateRules.MAX_SLOT_MS.toFloat(),
            )
            Text(stringResource(R.string.vt_motion), style = MaterialTheme.typography.labelMedium)
            ChipRow(SlotMotion.entries, slot.motion, { it.labelVi }) { m -> onChange { it.copy(motion = m) } }
            if (index > 0) {
                Text(stringResource(R.string.vt_slot_transition), style = MaterialTheme.typography.labelMedium)
                val auto = stringResource(R.string.vt_follow_template)
                ChipRow(listOf<Transition?>(null) + Transition.entries, slot.transition, { it?.labelVi ?: auto }) { tr ->
                    onChange { it.copy(transition = tr) }
                }
            }
            OutlinedTextField(
                value = slot.text,
                onValueChange = { v -> onChange { it.copy(text = v.replace('\n', ' ').take(TemplateRules.MAX_TEXT)) } },
                label = { Text(stringResource(R.string.vt_text)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (slot.text.isNotBlank()) {
                ChipRow(TextPos.entries, slot.textPos, { it.labelVi }) { p -> onChange { it.copy(textPos = p) } }
                ChipRow(TextSize.entries, slot.textSize, { it.labelVi }) { s -> onChange { it.copy(textSize = s) } }
                Text(stringResource(R.string.vt_text_anim), style = MaterialTheme.typography.labelMedium)
                ChipRow(TextAnim.entries, slot.textAnim, { it.labelVi }) { a -> onChange { it.copy(textAnim = a) } }
            }
            AssetRow(Icons.Filled.Image, stringResource(R.string.vt_slot_overlay), slot.overlay, busy, onPickOverlay, onClearOverlay)
        }
    }
}
