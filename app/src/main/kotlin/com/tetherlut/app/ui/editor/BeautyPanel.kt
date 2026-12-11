package com.tetherlut.app.ui.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.app.beauty.AnalysisStatus
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.BeautyScope
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Session
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Câu trạng thái phân tích khuôn mặt của ảnh đang mở (null = không cần báo). */
@Composable
fun faceStatusText(scan: FaceScan?): String? = when {
    scan == null -> null
    scan.status == AnalysisStatus.RUNNING -> stringResource(R.string.face_detecting)
    scan.status == AnalysisStatus.FAILED -> stringResource(R.string.face_failed)
    scan.faceCount == 0 -> stringResource(R.string.face_none)
    else -> null
}

private enum class Section { FACE, BODY, SKIN, TOOLS }

private val FACE_ITEMS = listOf(Adjust.FACE_SLIM, Adjust.CHIN_V, Adjust.EYE_ENLARGE, Adjust.NOSE_SLIM)
private val SKIN_ITEMS = listOf(Adjust.SKIN_SMOOTH, Adjust.SKIN_WHITEN)
private val BODY_ITEMS = listOf(Adjust.BODY_SLIM, Adjust.WAIST_SLIM, Adjust.ARM_SLIM)

/**
 * Tab Làm đẹp: 4 mục con. **Mặt** (Thon mặt, Cằm V, Mắt to, Mũi nhỏ; chọn "Tất cả · Mặt k"), **Dáng** (Thon người, Thon
 * eo, Thon tay theo "Tất cả · Người k"; Kéo chân + "Chỉnh điểm bắt đầu"), **Da & áo** (Mịn da, Trắng da theo mặt; Là
 * phẳng áo toàn ảnh) và **Công cụ** (cọ đẩy, cọ khôi phục, xóa vật thể; chỉ khi sửa từng ảnh).
 * Các thanh kéo/thả/chạm 2 lần như tab Chỉnh. Khi chọn một mặt/người, thanh hiện giá trị hiệu lực của đối tượng đó,
 * nhãn đậm nếu nó đè. Phân tích lỗi → khóa các thanh làm đẹp; không có mặt → khóa thanh dáng mặt; không có người →
 * khóa thanh dáng người (Kéo chân và Là phẳng áo vẫn mở).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BeautyPanel(
    vm: EditorViewModel,
    s: Session,
    photoId: String,
    p: EditParams,
    scan: FaceScan?,
    face: Int?,
    person: Int?,
    tools: ToolState,
    image: PreviewImage?,
) {
    val current = scan?.takeIf { it.photoId == photoId }
    val editingPhoto = vm.target == EditTarget.PHOTO
    var sectionIndex by rememberSaveable { mutableIntStateOf(0) }
    val section = Section.entries[sectionIndex.coerceIn(0, Section.entries.size - 1)]

    // Rời tab / mục: thoát công cụ; "Dáng" mở thì ảnh cần dáng người (R5).
    DisposableEffect(Unit) {
        onDispose {
            tools.exit()
            tools.legEditing = false
            vm.setBodiesSectionOpen(false)
        }
    }
    LaunchedEffect(section) {
        if (section != Section.TOOLS) tools.exit()
        if (section != Section.BODY) tools.legEditing = false
    }
    DisposableEffect(section) {
        if (section == Section.BODY) vm.setBodiesSectionOpen(true)
        onDispose { if (section == Section.BODY) vm.setBodiesSectionOpen(false) }
    }

    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                Section.FACE to R.string.section_face,
                Section.BODY to R.string.section_body,
                Section.SKIN to R.string.section_skin,
                Section.TOOLS to R.string.section_tools,
            ).forEach { (sec, label) ->
                FilterChip(selected = section == sec, onClick = { sectionIndex = sec.ordinal }, label = { Text(stringResource(label)) })
            }
        }
        when (section) {
            Section.FACE -> FaceSection(vm, s, photoId, p, current, face, FACE_ITEMS, editingPhoto)
            Section.SKIN -> {
                FaceSection(vm, s, photoId, p, current, face, SKIN_ITEMS, editingPhoto)
                BeautySlider(vm, s, photoId, p, Adjust.CLOTHES_SMOOTH, null, null, enabled = !editingPhoto || current?.status != AnalysisStatus.FAILED)
            }
            Section.BODY -> BodySection(vm, s, photoId, p, current, person, tools, editingPhoto)
            Section.TOOLS -> ToolsSection(vm, s, photoId, p, tools, image, editingPhoto)
        }
    }
}

@Composable
private fun NoteText(text: String, error: Boolean = false) {
    Text(
        text,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** Thanh [a] với đối tượng đang chọn (mặt cho mục FACE, người cho mục PERSON, null = chung/toàn ảnh). */
@Composable
private fun BeautySlider(
    vm: EditorViewModel,
    s: Session,
    photoId: String,
    p: EditParams,
    a: Adjust,
    face: Int?,
    person: Int?,
    enabled: Boolean,
) {
    val subject = BeautyLogic.subject(a, face, person)
    AdjustSlider(
        adjust = a,
        value = when {
            subject == null -> p[a]
            a.scope == BeautyScope.PERSON -> p.forPerson(subject, a)
            else -> p.forFace(subject, a)
        },
        overridden = runCatching { BeautyLogic.isOverridden(s, vm.target, photoId, subject, a) }.getOrDefault(false),
        onChange = { vm.drag(a, it) },
        onChangeFinished = vm::commitDrag,
        onPress = vm::sliderPressed,
        onTap = vm::sliderTapped,
        onReset = { vm.reset(a) },
        enabled = enabled,
    )
}

/** Mục "Mặt" và nửa mặt của "Da & áo": trạng thái, chọn mặt, các thanh theo mặt. */
@Composable
private fun FaceSection(
    vm: EditorViewModel,
    s: Session,
    photoId: String,
    p: EditParams,
    current: FaceScan?,
    face: Int?,
    items: List<Adjust>,
    editingPhoto: Boolean,
) {
    val faceCount = current?.faceCount ?: 0
    val selected = face?.takeIf { editingPhoto && it < faceCount }
    faceStatusText(current)?.let { NoteText(it, error = current?.status == AnalysisStatus.FAILED) }
    // Mặt nghiêng không bị bóp: 4 thanh dáng mặt vẫn kéo được (giá trị vẫn lưu) nhưng không áp cho mặt đó.
    if (items === FACE_ITEMS && current != null && BeautyLogic.showTurnedNotice(current.turnedFaces, selected)) {
        NoteText(stringResource(R.string.face_turned))
    }
    if (editingPhoto && faceCount > 0) {
        ChipRow {
            FilterChip(selected = selected == null, onClick = { vm.selectFace(null) }, label = { Text(stringResource(R.string.face_all)) })
            for (k in 0 until faceCount) {
                FilterChip(
                    selected = selected == k,
                    onClick = { vm.selectFace(k) },
                    label = { Text(stringResource(R.string.face_n, k + 1)) },
                )
            }
        }
    }
    items.forEach { a ->
        // Bậc cảnh/công thức áp cho cả các ảnh khác nên chỉ khóa theo ảnh đang mở khi sửa chính ảnh đó.
        val enabled = !editingPhoto || (current?.status != AnalysisStatus.FAILED && BeautyLogic.faceEnabled(a, faceCount))
        BeautySlider(vm, s, photoId, p, a, selected, null, enabled)
    }
}

/** Mục "Dáng": chọn người, Thon người/eo/tay theo người, Kéo chân (+ điểm bắt đầu). */
@Composable
private fun BodySection(
    vm: EditorViewModel,
    s: Session,
    photoId: String,
    p: EditParams,
    current: FaceScan?,
    person: Int?,
    tools: ToolState,
    editingPhoto: Boolean,
) {
    val bodyCount = current?.bodyCount ?: 0
    val selected = person?.takeIf { editingPhoto && it < bodyCount }
    val failed = current?.status == AnalysisStatus.FAILED
    val analyzed = current?.bodiesAnalyzed == true
    when {
        current == null -> Unit
        failed -> NoteText(stringResource(R.string.face_failed), error = true)
        current.status == AnalysisStatus.RUNNING || !analyzed -> NoteText(stringResource(R.string.body_detecting))
        bodyCount == 0 -> NoteText(stringResource(R.string.body_none))
        BeautyLogic.showTurnedNotice(current.sidePoses, selected) -> NoteText(stringResource(R.string.body_side))
    }
    if (editingPhoto && bodyCount > 0) {
        ChipRow {
            FilterChip(selected = selected == null, onClick = { vm.selectPerson(null) }, label = { Text(stringResource(R.string.face_all)) })
            for (k in 0 until bodyCount) {
                FilterChip(
                    selected = selected == k,
                    onClick = { vm.selectPerson(k) },
                    label = { Text(stringResource(R.string.person_n, k + 1)) },
                )
            }
        }
    }
    // Chưa phân tích xong dáng người thì vẫn kéo được (giá trị lưu, áp khi có người); đã biết không có ai → khóa.
    val bodyEnabled = !editingPhoto || (!failed && !(analyzed && bodyCount == 0))
    BODY_ITEMS.forEach { a -> BeautySlider(vm, s, photoId, p, a, null, selected, bodyEnabled) }

    // Kéo chân áp cho cả ảnh; không cần thấy người (mặc định 0.55 H / 0.95 H).
    BeautySlider(vm, s, photoId, p, Adjust.LEG_LENGTHEN, null, null, !editingPhoto || !failed)
    val hint by vm.legHint.collectAsState()
    hint?.takeIf { p[Adjust.LEG_LENGTHEN] > 0f }?.let { NoteText(it) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = tools.legEditing,
            onClick = { tools.legEditing = !tools.legEditing },
            label = { Text(stringResource(R.string.leg_start_edit)) },
        )
        if (p.legStart != null) {
            TextButton(onClick = { vm.setLegStart(null) }) { Text(stringResource(R.string.leg_start_auto)) }
        }
    }
}

/** Mục "Công cụ": chọn cọ, cỡ cọ, "Xong"; xóa vật thể: "Xóa" / "Bỏ vùng tô" / tiến độ + "Hủy". */
@Composable
private fun ToolsSection(
    vm: EditorViewModel,
    s: Session,
    photoId: String,
    p: EditParams,
    tools: ToolState,
    image: PreviewImage?,
    editingPhoto: Boolean,
) {
    if (!editingPhoto) {
        NoteText(stringResource(R.string.tools_photo_only))
        return
    }
    val progress by vm.inpaintProgress.collectAsState()
    val tool = tools.tool
    ChipRow {
        listOf(
            BrushTool.PUSH to R.string.tool_push,
            BrushTool.RESTORE to R.string.tool_restore,
            BrushTool.ERASE to R.string.tool_erase,
        ).forEach { (t, label) ->
            FilterChip(selected = tool == t, onClick = { tools.enter(t) }, label = { Text(stringResource(label)) })
        }
    }
    if (tool == null) return

    NoteText(
        stringResource(
            when (tool) {
                BrushTool.PUSH -> R.string.tool_hint_push
                BrushTool.RESTORE -> R.string.tool_hint_restore
                BrushTool.ERASE -> R.string.tool_hint_erase
            },
        ),
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.tool_brush_size), style = MaterialTheme.typography.bodyMedium)
        Slider(value = tools.size, onValueChange = { tools.size = it }, modifier = Modifier.weight(1f).padding(start = 12.dp))
    }
    val running = progress
    if (tool == BrushTool.ERASE) {
        EraseRunWatcher(s, photoId, tools, running != null)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (running != null) {
                Text(stringResource(R.string.tool_erasing, (running * 100f).roundToInt().coerceIn(0, 100)), modifier = Modifier.weight(1f))
                OutlinedButton(onClick = vm::cancelInpaint) { Text(stringResource(R.string.tool_erase_cancel)) }
            } else {
                val hasMask = tools.strokes.isNotEmpty() && image != null
                Button(
                    enabled = hasMask,
                    onClick = {
                        if (image != null) {
                            val mask = BrushLogic.rasterize(tools.strokes.toList(), image.full.width, image.full.height)
                            if (BrushLogic.bounds(mask) != null) {
                                tools.eraseStartCount = s.photos[photoId]?.layer?.patches?.size ?: 0
                                vm.startInpaint(mask)
                            }
                        }
                    },
                ) { Text(stringResource(R.string.tool_erase_run)) }
                OutlinedButton(enabled = hasMask, onClick = tools::clearMask) { Text(stringResource(R.string.tool_erase_clear)) }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
        // Xong: thoát công cụ và phóng/dời về 1 (đang xóa thì chờ xong hoặc Hủy).
        TextButton(enabled = running == null, onClick = tools::exit) { Text(stringResource(R.string.tool_done)) }
    }
}

/** Xóa xong (có thêm mảnh vá) → bỏ vùng tô đỏ; lỗi/hủy → giữ vùng tô để thử lại. */
@Composable
private fun EraseRunWatcher(s: Session, photoId: String, tools: ToolState, running: Boolean) {
    val patchCount by rememberUpdatedState(s.photos[photoId]?.layer?.patches?.size ?: 0)
    LaunchedEffect(running) {
        if (!running && tools.eraseStartCount >= 0) {
            delay(300) // cho phiên đã ghi mảnh vá kịp cập nhật
            if (patchCount > tools.eraseStartCount) tools.clearMask()
            tools.eraseStartCount = -1
        }
    }
}
