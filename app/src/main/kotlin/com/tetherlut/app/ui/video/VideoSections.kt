package com.tetherlut.app.ui.video

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tetherlut.app.ui.editor.Pill
import com.tetherlut.app.ui.editor.PillRow
import com.tetherlut.app.ui.editor.SectionPills
import com.tetherlut.app.ui.editor.ThinSlider
import com.tetherlut.app.video.PreviewPainter
import com.tetherlut.edit.music.Song
import com.tetherlut.edit.music.Songs
import com.tetherlut.edit.video.FitMode
import com.tetherlut.edit.video.MusicPlan
import com.tetherlut.edit.video.template.TemplateGroup
import com.tetherlut.edit.video.template.TemplateRules
import com.tetherlut.edit.video.template.VideoTemplate
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 12.dp))
}

@Composable
internal fun Note(text: String, error: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}

/** Ảnh bìa của mẫu, vẽ bằng chính ảnh [photo] của khách khi đã có. */
@Composable
internal fun TemplateCover(template: VideoTemplate, photo: Bitmap?, asset: (VideoTemplate, String?) -> File?, modifier: Modifier = Modifier) {
    val cover by produceState<Bitmap?>(null, template, photo) {
        value = try {
            withContext(Dispatchers.Default) {
                val mode = if (photo == null) FitMode.COVER else FitMode.of(photo.width, photo.height, false)
                PreviewPainter.cover(template, photo to mode, COVER_W, COVER_H) { asset(template, it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        cover?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** Hàng thẻ mẫu có hình, lọc theo nhóm. Thẻ đầu là kiểu tự động, thẻ cuối mở màn quản lý mẫu. */
@Composable
internal fun TemplatePicker(
    templates: List<VideoTemplate>,
    selectedId: String?,
    photo: Bitmap?,
    enabled: Boolean,
    asset: (VideoTemplate, String?) -> File?,
    onSelect: (String?) -> Unit,
    onManage: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val own = templates.any { !it.builtIn }
    val labels = listOf("Tất cả") + TemplateGroup.entries.map { it.labelVi } + if (own) listOf("Của tôi") else emptyList()
    val current = tab.coerceIn(labels.indices)
    val shown = when (current) {
        0 -> templates
        in 1..TemplateGroup.entries.size -> templates.filter { it.builtIn && it.group == TemplateGroup.entries[current - 1] }
        else -> templates.filter { !it.builtIn }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionPills(labels, current) { tab = it }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (current == 0) item(key = "auto") {
                Card("Tự động", selectedId == null, enabled, { onSelect(null) }) { IconFace(Icons.Filled.AutoAwesome) }
            }
            items(shown, key = { it.id }) { t ->
                Card(t.name, t.id == selectedId, enabled, { onSelect(t.id) }) { TemplateCover(t, photo, asset, Modifier.fillMaxSize()) }
            }
            item(key = "manage") {
                Card("Quản lý mẫu", false, enabled, onManage, role = Role.Button) { IconFace(Icons.Filled.Dashboard) }
            }
        }
    }
}

@Composable
private fun IconFace(icon: ImageVector) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
    }
}

@Composable
private fun Card(name: String, on: Boolean, enabled: Boolean, onClick: () -> Unit, role: Role = Role.RadioButton, face: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .width(96.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, role = role, onClick = onClick)
            .semantics { selected = on },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(9f / 16f)
                .clip(MaterialTheme.shapes.medium)
                .then(if (on) Modifier.border(3.dp, colors.primary, MaterialTheme.shapes.medium) else Modifier),
        ) { face() }
        Text(
            name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
            color = if (on) colors.primary else colors.onSurface,
            textAlign = TextAlign.Center,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Ô sửa chữ cho những chỗ mẫu có chữ, chỉ áp cho video đang làm. */
@Composable
internal fun TextsSection(template: VideoTemplate, used: Int, texts: Map<Int, String>, onText: (Int, String) -> Unit) {
    val slots = template.slots.take(used).withIndex().filter { it.value.text.isNotBlank() }
    if (slots.isEmpty()) return
    SectionTitle("Chữ trong video")
    for ((i, s) in slots) {
        OutlinedTextField(
            value = texts[i] ?: s.text,
            onValueChange = { onText(i, it) },
            label = { Text("Chữ trên ảnh ${i + 1}") },
            placeholder = { Text("Để trống là không có chữ") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        )
    }
}

internal class MusicUiState(
    val pick: MusicPick,
    val own: MusicUi?,
    val startMs: Long,
    val beat: BeatState,
    val onBeat: Boolean,
    val loading: Boolean,
    val error: String?,
    val listening: String?,
    val locked: Boolean,
    /** Nhạc ngắn hơn video thì phát lại từ đầu (phim từ clip); false = phần cuối im lặng. */
    val loops: Boolean = false,
)

internal class MusicActions(
    val pick: (MusicPick) -> Unit = {},
    val load: () -> Unit = {},
    val start: (Long) -> Unit = {},
    /** Đã thả tay khỏi thanh chọn chỗ bắt đầu. */
    val startDone: () -> Unit = {},
    val onBeat: (Boolean) -> Unit = {},
    val listen: (Song) -> Unit = {},
)

private fun bpm(v: Double) = String.format(Locale.ROOT, "%.0f BPM", v)

@Composable
internal fun MusicSection(ui: MusicUiState, template: VideoTemplate?, totalMs: Int, actions: MusicActions) {
    val song = VideoUiLogic.song(ui.pick, template)
    val fromTemplate = template != null && (template.music != null || template.track != null)
    val silent = ui.pick == MusicPick.Silent || (ui.pick == MusicPick.FromTemplate && !fromTemplate)
    val free = !ui.locked && !ui.loading
    SectionTitle("Nhạc")
    PillRow {
        if (template?.music != null) {
            Pill(template.musicName ?: "Nhạc của mẫu", selected = ui.pick == MusicPick.FromTemplate, enabled = free) { actions.pick(MusicPick.FromTemplate) }
        }
        val own = ui.own
        Pill(
            own?.displayName?.let { if (it.length > 24) it.take(23) + "…" else it } ?: "Nhạc của bạn",
            selected = ui.pick == MusicPick.Own, enabled = free, icon = Icons.Filled.LibraryMusic,
        ) { if (own == null || ui.pick == MusicPick.Own) actions.load() else actions.pick(MusicPick.Own) }
        Songs.all.forEach { s ->
            Pill(s.nameVi, selected = s == song, enabled = free) {
                // Bài đúng là bài của mẫu thì coi như theo mẫu, để đổi mẫu là đổi nhạc theo.
                val same = template != null && template.music == null && template.track == s.id
                actions.pick(if (same) MusicPick.FromTemplate else MusicPick.Track(s.id))
            }
        }
        Pill("Không nhạc", selected = silent, enabled = free, icon = Icons.Filled.MusicOff) { actions.pick(MusicPick.Silent) }
    }
    if (ui.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 12.dp))
    ui.error?.let { Note(it, error = true) }

    if (song != null) {
        val playing = ui.listening == song.id
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${song.nameVi} · ${song.moodVi} · ${song.bpm} BPM", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Nhạc do app tự tạo, không vướng bản quyền",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Pill(
                if (playing) "Dừng" else "Nghe thử",
                icon = if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                enabled = !ui.locked,
            ) { actions.listen(song) }
        }
    }
    val own = ui.own
    if (ui.pick == MusicPick.Own && own != null) {
        val max = VideoUiLogic.maxMusicStartMs(own.durationMs)
        Text(
            "Bắt đầu từ ${VideoUiLogic.timeLabel(ui.startMs)} / ${VideoUiLogic.timeLabel(own.durationMs)}. Bấm lại vào tên bài để đổi file.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        if (max > 0) {
            ThinSlider(
                ui.startMs.coerceIn(0, max).toFloat(), 0f..max.toFloat(), { actions.start(it.toLong() / 1000 * 1000) },
                Modifier.padding(horizontal = 12.dp).semantics { contentDescription = "Chỗ bắt đầu của nhạc" },
                onDone = actions.startDone,
                enabled = !ui.locked,
            )
        }
        if (MusicPlan.of(own.durationMs * 1000, ui.startMs * 1000, totalMs * 1000L).shorterThanVideo) {
            Note(if (ui.loops) "Nhạc ngắn hơn phim nên sẽ phát lại từ đầu bài." else "Nhạc ngắn hơn video, phần cuối sẽ im lặng.")
        }
        Note("Nhạc có bản quyền có thể bị TikTok/Reels tắt tiếng. Muốn dùng nhạc hot thì an toàn nhất là chọn Không nhạc rồi thêm nhạc ngay trong TikTok.")
    }
    if (template != null && (song != null || ui.pick == MusicPick.Own)) {
        val b = ui.beat
        val state = when {
            song != null -> bpm(song.grid.bpm)
            b is BeatState.Found -> "Đã dò được ${bpm(b.grid.bpm)}"
            b == BeatState.Unclear -> "Không dò được nhịp đều trong bài này, giữ độ dài ô của mẫu"
            else -> "Đang dò nhịp của bài…"
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Đổi ảnh đúng nhịp", style = MaterialTheme.typography.bodyMedium)
                Text(state, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = ui.onBeat, onCheckedChange = actions.onBeat, enabled = !ui.locked,
                modifier = Modifier.semantics { contentDescription = "Đổi ảnh đúng nhịp" },
            )
        }
    }
}

/** "Tết sum vầy · 6/10 ảnh · 10 giây" và câu báo khi số ảnh khác số ô. */
@Composable
internal fun TemplateInfo(template: VideoTemplate, count: Int) {
    val plan = TemplateRules.plan(template, count)
    Text(
        "${template.name} · ${plan.slots.size}/${template.slots.size} ảnh · ${VideoUiLogic.seconds(plan.photoMs)} giây",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 12.dp),
    )
    plan.notice?.let { Note(it) }
    if (template.intro != null || template.outro != null) Note("Mẫu có intro/outro: video dài thêm tối đa 5 giây mỗi đoạn.")
}

private const val COVER_W = 216
private const val COVER_H = 384
