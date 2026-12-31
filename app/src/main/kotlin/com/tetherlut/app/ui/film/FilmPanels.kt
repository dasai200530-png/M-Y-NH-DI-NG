package com.tetherlut.app.ui.film

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FirstPage
import androidx.compose.material.icons.filled.LastPage
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tetherlut.app.ui.editor.AdjustPicker
import com.tetherlut.app.ui.editor.ColorPanel
import com.tetherlut.app.ui.editor.ColorUi
import com.tetherlut.app.ui.editor.ComboActions
import com.tetherlut.app.ui.editor.ComboPanel
import com.tetherlut.app.ui.editor.ComboUi
import com.tetherlut.app.ui.editor.rememberComboFiles
import com.tetherlut.edit.session.Combos
import com.tetherlut.app.ui.editor.EditorPanel
import com.tetherlut.app.ui.editor.HslSection
import com.tetherlut.app.ui.editor.LabeledSlider
import com.tetherlut.app.ui.editor.NoteText
import com.tetherlut.app.ui.editor.PanelPicks
import com.tetherlut.app.ui.editor.Pill
import com.tetherlut.app.ui.editor.PillRow
import com.tetherlut.app.ui.editor.SectionPills
import com.tetherlut.app.ui.editor.SliderScope
import com.tetherlut.app.ui.editor.ThinSlider
import com.tetherlut.app.ui.editor.ToolItem
import com.tetherlut.app.ui.editor.ToolStrip
import com.tetherlut.app.ui.video.BeatState
import com.tetherlut.app.ui.video.MusicActions
import com.tetherlut.app.ui.video.MusicPick
import com.tetherlut.app.ui.video.MusicSection
import com.tetherlut.app.ui.video.MusicUiState
import com.tetherlut.edit.film.FilmClip
import com.tetherlut.edit.film.FilmFit
import com.tetherlut.edit.film.FilmFrame
import com.tetherlut.edit.film.FilmLook
import com.tetherlut.edit.film.FilmOps
import com.tetherlut.edit.film.FilmPlacement
import com.tetherlut.edit.film.FilmProject
import com.tetherlut.edit.film.FilmRules
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** "0:07,4": đủ mịn để cắt đúng chỗ. */
internal fun fine(ms: Long): String {
    val t = (ms.coerceAtLeast(0) + 50) / 100
    return "${t / 600}:${(t / 10 % 60).toString().padStart(2, '0')},${t % 10}"
}

internal fun speedLabel(v: Float): String = String.format(Locale.ROOT, "%.2f", v).trimEnd('0').trimEnd('.').replace('.', ',') + "x"

/** Thanh tua cả phim và các nút phát, nhích từng khung hình. */
@Composable
internal fun Transport(head: Long, total: Long, playing: Boolean, onSeek: (Long) -> Unit, onNudge: (Int) -> Unit, onPlay: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPlay) {
            Icon(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Dừng" else "Phát thử",
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp),
            )
        }
        Text(
            "${fine(head)} / ${FilmRules.clock(total)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        ThinSlider(
            head.toFloat(), 0f..total.coerceAtLeast(1).toFloat(), { onSeek(it.toLong()) },
            Modifier.weight(1f).padding(horizontal = 8.dp).semantics { contentDescription = "Tua phim" },
        )
        IconButton(onClick = { onNudge(-1) }, Modifier.size(40.dp)) { Icon(Icons.Filled.SkipPrevious, "Lùi một khung hình") }
        IconButton(onClick = { onNudge(1) }, Modifier.size(40.dp)) { Icon(Icons.Filled.SkipNext, "Tới một khung hình") }
    }
}

/** Dải clip theo thứ tự phim; ô cuối để thêm clip. */
@Composable
internal fun ClipStrip(
    film: FilmProject,
    selected: Int,
    importing: Boolean,
    thumb: suspend (FilmClip) -> Bitmap?,
    onSelect: (Int) -> Unit,
    add: AddActions,
) {
    val list = rememberLazyListState()
    LaunchedEffect(selected, film.clips.size) {
        val seen = list.layoutInfo.visibleItemsInfo
        if (seen.isNotEmpty() && seen.none { it.index == selected }) list.animateScrollToItem(selected)
    }
    LazyRow(
        state = list,
        contentPadding = PaddingValues(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
    ) {
        itemsIndexed(film.clips, key = { _, c -> c.id }) { i, c -> ClipCell(i, c, i == selected, thumb) { onSelect(i) } }
        item(key = "add") { AddCell(importing, add) }
    }
}

@Composable
private fun ClipCell(index: Int, c: FilmClip, on: Boolean, thumb: suspend (FilmClip) -> Bitmap?, onClick: () -> Unit) {
    val image by produceState<Bitmap?>(null, c.uri, c.inMs / 500) { value = thumb(c) }
    Box(
        Modifier
            .width(76.dp)
            .height(56.dp)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (on) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "Clip ${index + 1}"
                selected = on
            },
    ) {
        image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        val badge = Modifier.background(Color(0xB3000000), CircleShape).padding(horizontal = 6.dp, vertical = 1.dp)
        Text(
            "${index + 1}", color = Color.White, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.align(Alignment.TopStart).padding(4.dp).then(badge),
        )
        if (c.speed != 1f) {
            Text(
                speedLabel(c.speed), color = Color.White, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).then(badge),
            )
        }
        Row(
            Modifier.align(Alignment.BottomEnd).padding(4.dp).then(badge),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (!c.audible) Icon(Icons.AutoMirrored.Filled.VolumeOff, "Không tiếng", Modifier.size(11.dp), tint = Color.White)
            Text(FilmRules.clock(c.playMs), color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun AddCell(importing: Boolean, add: AddActions) {
    var open by remember { mutableStateOf(false) }
    Box(
        Modifier
            .width(56.dp)
            .height(56.dp)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(enabled = !importing, role = Role.Button) { open = true },
        contentAlignment = Alignment.Center,
    ) {
        if (importing) {
            CircularProgressIndicator(Modifier.size(24.dp))
        } else {
            Icon(Icons.Filled.Add, "Thêm clip", tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Thư viện") }, leadingIcon = { Icon(Icons.Filled.PhotoLibrary, null) }, onClick = {
                open = false
                add.gallery()
            })
            DropdownMenuItem(text = { Text("Thẻ nhớ") }, leadingIcon = { Icon(Icons.Filled.SdCard, null) }, onClick = {
                open = false
                add.files()
            })
        }
    }
}

@Composable
internal fun FilmPanel(
    vm: FilmViewModel,
    film: FilmProject,
    index: Int,
    tab: FilmTab,
    picks: PanelPicks,
    onOpenLuts: () -> Unit,
    problem: String?,
) {
    val params by vm.params.collectAsState()
    val scope = SliderScope(params, vm, overridden = { a, _ -> a in film.look.values })
    when (tab) {
        FilmTab.CLIP -> ClipPanel(vm, film, film.clips[index], index, picks, problem)
        FilmTab.COLOR -> {
            val library by vm.library.collectAsState()
            val missing by vm.lutMissing.collectAsState()
            val image by vm.placed.collectAsState()
            val ui = ColorUi(library, missing, overridden = film.look.lutId != null, inherited = null, image = image, matching = false)
            ColorPanel(scope, ui, vm::lutThumb, vm::pickLut, onOpenLuts, onMatch = null, inheritable = false)
        }
        FilmTab.ADJUST -> FilmAdjustPanel(vm, scope, picks)
        FilmTab.COMBO -> {
            val combos by vm.combos.collectAsState()
            Column {
                val files = rememberComboFiles(vm::reloadCombos)
                ComboPanel(
                    ComboUi(combos.map { it.name }, forPhoto = false, extras = combos.associate { it.name to Combos.extras(it.layer) }),
                    ComboActions(vm::applyCombo, vm::deleteCombo, { name, _ -> vm.saveCombo(name) }, share = files.share, import = files.import),
                )
                FilmLook.note(film.look)?.let { NoteText(it) }
            }
        }
        FilmTab.MUSIC -> MusicPanel(vm, film)
        FilmTab.FRAME -> FramePanel(vm, film)
    }
}

/** Thẻ Cắt ghép: đầu và cuối của clip đang chọn, tốc độ, và phần hình giữ lại khi khung cắt bớt. */
@Composable
private fun ClipPanel(vm: FilmViewModel, film: FilmProject, c: FilmClip, index: Int, picks: PanelPicks, problem: String?) {
    val section = picks[CLIP_SECTION].coerceIn(0, 2)
    EditorPanel(sections = { SectionPills(listOf("Cắt", "Tốc độ", "Vị trí hình"), section) { picks[CLIP_SECTION] = it } }) {
        problem?.let { NoteText(it, error = true) }
        when (section) {
            0 -> CutSection(vm, film, c, index)
            1 -> {
                PillRow { FilmOps.SPEEDS.forEach { s -> Pill(speedLabel(s), selected = s == c.speed) { vm.setSpeed(s) } } }
                FilmRules.slowNote(c)?.let { NoteText(it, error = true) }
                if (c.hasAudio) {
                    NoteText(
                        if (c.speed < 0.5f) "Chậm tới mức này thì tiếng nghe kéo dài, nên tắt tiếng clip và để nhạc nền."
                        else "Tiếng nhanh chậm theo hình, giọng vẫn giữ cao độ. Không muốn nghe thì tắt tiếng ở mục Cắt.",
                    )
                }
            }
            else -> {
                val sideways = FilmPlacement.slidesSideways(c.width, c.height, film.frame)
                when {
                    sideways == null -> NoteText("Clip này vừa khít khung ${film.frame.labelVi}, không bị cắt.")
                    film.fit == FilmFit.BLUR -> NoteText("Đang để nền mờ nên thấy trọn clip. Muốn đầy khung thì đổi ở thẻ Khung.")
                    else -> {
                        val v = if (sideways) c.focusX else c.focusY
                        LabeledSlider(
                            if (sideways) "Trái / phải" else "Trên / dưới", v, 0f..1f, "${(v * 100).roundToInt()}",
                            { vm.dragFocus(it, sideways) }, { vm.commitDraft("vị trí hình", keepPlaying = true) }, origin = 0.5f,
                        )
                        NoteText("Khung ${film.frame.labelVi} chỉ lấy một phần của clip: kéo để giữ người trong khung.")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CutSection(vm: FilmViewModel, film: FilmProject, c: FilmClip, index: Int) {
    Text(
        "${fine(c.inMs)} đến ${fine(c.outMs)} · dùng ${fine(c.cutMs)} trong ${fine(c.durationMs)}",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 14.dp),
    )
    val thumb: @Composable (String) -> Unit = { label ->
        Box(Modifier.size(width = 14.dp, height = 30.dp).background(Color.White, MaterialTheme.shapes.extraSmall).semantics { contentDescription = label })
    }
    val colors = MaterialTheme.colorScheme
    RangeSlider(
        value = c.inMs.toFloat()..c.outMs.toFloat(),
        onValueChange = { r -> vm.dragTrim(c.id, r.start.roundToLong(), r.endInclusive.roundToLong()) },
        onValueChangeFinished = { vm.commitDraft("cắt clip") },
        valueRange = 0f..c.durationMs.toFloat(),
        startThumb = { thumb("Đầu clip") },
        endThumb = { thumb("Cuối clip") },
        track = { s ->
            val total = c.durationMs.toFloat()
            Box(Modifier.fillMaxWidth().height(22.dp).background(colors.surfaceContainerHighest, MaterialTheme.shapes.extraSmall)) {
                Row(Modifier.fillMaxSize()) {
                    val a = (s.activeRangeStart / total).coerceIn(0f, 1f)
                    val b = (s.activeRangeEnd / total).coerceIn(a, 1f)
                    if (a > 0f) Box(Modifier.weight(a))
                    if (b > a) Box(Modifier.weight(b - a).fillMaxSize().background(colors.primary))
                    if (b < 1f) Box(Modifier.weight(1f - b))
                }
            }
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
    )
    ToolStrip(
        listOf(
            ToolItem(Icons.AutoMirrored.Filled.CallSplit, "Tách đôi", onClick = vm::split),
            ToolItem(Icons.Filled.FirstPage, "Bỏ trước") { vm.cutHere(before = true) },
            ToolItem(Icons.Filled.LastPage, "Bỏ sau") { vm.cutHere(before = false) },
            ToolItem(
                if (c.audible) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                if (!c.hasAudio) "Không tiếng" else if (c.audible) "Có tiếng" else "Đã tắt",
                enabled = c.hasAudio, onClick = vm::toggleMute,
            ),
            ToolItem(Icons.AutoMirrored.Filled.ArrowBack, "Lên trước", enabled = index > 0) { vm.move(-1) },
            ToolItem(Icons.AutoMirrored.Filled.ArrowForward, "Ra sau", enabled = index < film.clips.lastIndex) { vm.move(1) },
            ToolItem(Icons.Filled.Delete, "Xóa", tint = colors.error, onClick = vm::remove),
        ),
    )
}

/** Thẻ Chỉnh của phim: chỉ gồm các mục video dùng được. */
@Composable
private fun FilmAdjustPanel(vm: FilmViewModel, scope: SliderScope, picks: PanelPicks) {
    val section = picks[ADJUST].coerceIn(0, 3)
    EditorPanel(sections = { SectionPills(listOf("Cơ bản", "Làm đẹp", "Từng màu", "Hiệu ứng"), section) { picks[ADJUST] = it } }) {
        when (section) {
            0 -> AdjustPicker(scope, FilmLook.basic, picks["film.basic"], { picks["film.basic"] = it })
            1 -> {
                val noSkin by vm.noSkin.collectAsState()
                AdjustPicker(scope, FilmLook.beauty, picks["film.beauty"], { picks["film.beauty"] = it })
                val on = FilmLook.beauty.any { scope.params[it] != 0f }
                NoteText(
                    when {
                        on && noSkin -> "Khung này không thấy da hay mặt người. Kéo tới chỗ có người để xem."
                        on -> "Tạo video sẽ lâu hơn vì phải dò mặt từng khung hình."
                        else -> "Áp cho mọi người trong phim. Thon mặt, thon dáng chỉ có cho ảnh."
                    },
                )
            }
            2 -> HslSection(scope, picks, vm::resetHsl)
            else -> {
                AdjustPicker(scope, FilmLook.effects, picks["film.effect"], { picks["film.effect"] = it })
                NoteText("Xóa phông, bloom và rõ nét chỉ có cho ảnh.")
            }
        }
    }
}

@Composable
private fun MusicPanel(vm: FilmViewModel, film: FilmProject) {
    val own by vm.own.collectAsState()
    val loading by vm.musicLoading.collectAsState()
    val error by vm.musicError.collectAsState()
    val listening by vm.listening.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) vm.pickMusic(uri) }
    val m = film.music
    val track = m?.track
    val pick = when {
        m == null -> MusicPick.Silent
        track != null -> MusicPick.Track(track)
        else -> MusicPick.Own
    }
    EditorPanel {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MusicSection(
                MusicUiState(
                    pick = pick, own = own, startMs = m?.startMs ?: 0, beat = BeatState.Idle, onBeat = false,
                    loading = loading, error = error, listening = listening, locked = false, loops = true,
                ),
                template = null,
                totalMs = film.totalMs.toInt(),
                actions = MusicActions(
                    pick = vm::setPick,
                    load = { picker.launch("audio/*") },
                    start = { ms -> vm.dragMusic { it.copy(startMs = ms) } },
                    startDone = { vm.commitDraft("chỗ bắt đầu nhạc") },
                    listen = vm::listen,
                ),
            )
            if (m != null) {
                LabeledSlider(
                    "Nhạc nền", m.volume, 0f..1f, "${(m.volume * 100).roundToInt()}",
                    { v -> vm.dragMusic { it.copy(volume = v) } }, { vm.commitDraft("độ to nhạc", keepPlaying = true) },
                )
            }
            LabeledSlider(
                "Tiếng clip", film.clipVolume, 0f..1f, "${(film.clipVolume * 100).roundToInt()}",
                vm::dragClipVolume, { vm.commitDraft("độ to tiếng clip", keepPlaying = true) },
            )
        }
    }
}

@Composable
private fun FramePanel(vm: FilmViewModel, film: FilmProject) {
    val hasLogo by vm.hasLogo.collectAsState()
    EditorPanel {
        PillRow { FilmFrame.entries.forEach { f -> Pill(f.labelVi, selected = f == film.frame) { vm.setFrame(f) } } }
        NoteText("${film.frame.labelVi}: ${film.frame.useVi}")
        PillRow { FilmFit.entries.forEach { f -> Pill(f.labelVi, selected = f == film.fit) { vm.setFit(f) } } }
        NoteText(if (film.fit == FilmFit.FILL) "Clip khác tỉ lệ sẽ bị cắt mép cho đầy khung." else "Thấy trọn clip, phần thừa là nền mờ.")
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("In logo lên phim", style = MaterialTheme.typography.bodyMedium)
                if (!hasLogo) {
                    Text("Chưa có logo, thêm ở Cài đặt", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Switch(
                checked = film.withLogo && hasLogo, onCheckedChange = vm::setLogo, enabled = hasLogo,
                modifier = Modifier.semantics { contentDescription = "In logo lên phim" },
            )
        }
        NoteText("Xuất MP4 ${film.frame.w}×${film.frame.h}, ${FilmRules.FPS} hình/giây, khoảng ${(FilmRules.estimatedBytes(film.totalMs) / 1_000_000).coerceAtLeast(1)} MB.")
    }
}

private const val CLIP_SECTION = "film.clip"
private const val ADJUST = "film.adjust"
