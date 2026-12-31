package com.tetherlut.app.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.app.beauty.AnalysisStatus
import com.tetherlut.app.beauty.InpaintMask
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.BeautyScope
import com.tetherlut.edit.EditParams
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

/** Bốn mục con của thẻ Làm đẹp. Mịn da, Đều màu và Trắng da có ở cả Mặt lẫn Da & áo (cùng một giá trị, vì áp cho cả da người). */
enum class BeautySection(val labelRes: Int, val items: List<Adjust>) {
    FACE(
        R.string.section_face,
        listOf(
            Adjust.SKIN_SMOOTH, Adjust.SKIN_EVEN, Adjust.SKIN_WHITEN, Adjust.FACE_SLIM, Adjust.CHIN_V, Adjust.EYE_ENLARGE,
            Adjust.NOSE_SLIM, Adjust.EYE_BRIGHTEN, Adjust.TEETH_WHITEN,
        ),
    ),
    BODY(R.string.section_body, listOf(Adjust.BODY_SLIM, Adjust.WAIST_SLIM, Adjust.ARM_SLIM, Adjust.LEG_LENGTHEN)),
    SKIN(R.string.section_skin, listOf(Adjust.SKIN_SMOOTH, Adjust.SKIN_EVEN, Adjust.SKIN_WHITEN, Adjust.CLOTHES_SMOOTH)),
    TOOLS(R.string.section_tools, emptyList()),
    ;

    /** Mục con này chọn theo khuôn mặt (Mặt, Da & áo) hay theo người (Dáng). */
    val picksFace: Boolean get() = this == FACE || this == SKIN

    companion object {
        fun of(index: Int): BeautySection = entries[index.coerceIn(entries.indices)]
    }
}

/** Thao tác của thẻ Làm đẹp ngoài các thanh kéo. */
class BeautyActions(
    val erase: (InpaintMask) -> Unit = {},
    val cancelErase: () -> Unit = {},
    val legStart: (Float?) -> Unit = {},
)

/** Dữ liệu của thẻ Làm đẹp. [face] / [person] = mặt / người đang chọn (null = tất cả). */
class BeautyUi(
    val scan: FaceScan?,
    val face: Int?,
    val person: Int?,
    val editingPhoto: Boolean,
    val legHint: String? = null,
    /** Tiến độ xóa vật thể / chấm mụn (null = không chạy). */
    val erasing: Float? = null,
    /** Cỡ ảnh xem trước (rộng, cao): vùng tô nằm trên toạ độ này. */
    val imageSize: Pair<Int, Int>? = null,
)

/**
 * Thẻ Làm đẹp: một thanh kéo cho mục đang chọn, hàng icon, và bốn mục con. Mặt / người chọn bằng viên trên góc ảnh; khi đã
 * chọn, thanh hiện giá trị riêng của đối tượng đó. Phân tích lỗi thì khóa các thanh làm đẹp; không có mặt thì khóa thanh
 * dáng mặt; không có người thì khóa thanh dáng người (Kéo chân và Là phẳng áo vẫn mở).
 */
@Composable
fun BeautyPanel(scope: SliderScope, ui: BeautyUi, tools: ToolState, picks: PanelPicks, actions: BeautyActions) {
    val section = BeautySection.of(picks[SECTION])
    val key = "beauty.${section.name}"
    val item = section.items.getOrNull(picks[key].coerceIn(0, maxOf(0, section.items.size - 1)))
    // Đổi mục con là thoát công cụ. Hiệu ứng này cũng chạy lúc mở thẻ, khi đó chưa có công cụ nào.
    LaunchedEffect(section) { tools.exit() }
    LaunchedEffect(section, item) { if (item != Adjust.LEG_LENGTHEN) tools.legEditing = false }

    EditorPanel(
        sections = { SectionPills(BeautySection.entries.map { stringResource(it.labelRes) }, section.ordinal) { picks[SECTION] = it } },
    ) {
        // Đang xóa vật thể: luôn hiện tiến độ và "Hủy", dù đang ở mục nào.
        ui.erasing?.let { EraseProgress(it, actions.cancelErase) }
        if (item == null) {
            ToolsSection(ui, tools, actions)
        } else {
            BeautyNotes(ui, section, item)
            if (tools.tool == BrushTool.HEAL) {
                BrushSize(tools)
                NoteText(stringResource(R.string.tool_hint_heal))
            } else {
                BeautySlider(scope, ui, item)
            }
            if (item == Adjust.LEG_LENGTHEN) LegRow(scope.params, ui.legHint, tools, actions)
            val heal = ToolItem(BrushTool.HEAL.icon, BrushTool.HEAL.shortVi, selected = tools.tool == BrushTool.HEAL) {
                if (tools.tool == BrushTool.HEAL) tools.exit() else tools.enter(BrushTool.HEAL)
            }
            ToolStrip(
                (if (section == BeautySection.FACE && ui.editingPhoto) listOf(heal) else emptyList()) +
                    section.items.mapIndexed { i, a ->
                        ToolItem(
                            a.icon, a.shortVi,
                            selected = a == item && tools.tool == null,
                            edited = subjectValue(scope.params, a, subjectOf(ui, a)) != a.default,
                            onClick = {
                                tools.exit()
                                picks[key] = i
                            },
                        )
                    },
            )
        }
    }
}

const val SECTION = "beauty.section"

/** Mặt / người mà mục [a] nhắm tới, bỏ lựa chọn không còn hợp lệ (đổi ảnh, sửa cảnh). */
private fun subjectOf(ui: BeautyUi, a: Adjust): Int? = if (!ui.editingPhoto) {
    null
} else {
    BeautyLogic.subject(
        a, ui.face?.takeIf { it < (ui.scan?.faceCount ?: 0) }, ui.person?.takeIf { it < (ui.scan?.bodyCount ?: 0) },
    )
}

private fun subjectValue(p: EditParams, a: Adjust, subject: Int?): Float = when {
    subject == null -> p[a]
    a.scope == BeautyScope.PERSON -> p.forPerson(subject, a)
    else -> p.forFace(subject, a)
}

@Composable
private fun BeautySlider(scope: SliderScope, ui: BeautyUi, a: Adjust) {
    val failed = ui.scan?.status == AnalysisStatus.FAILED
    // Bậc cảnh / cả buổi áp cho cả các ảnh khác nên chỉ khóa theo ảnh đang mở khi sửa chính ảnh đó.
    val enabled = !ui.editingPhoto || when (a.scope) {
        BeautyScope.PERSON -> BeautyLogic.bodySlidersEnabled(BeautyLogic.bodyNote(ui.scan, subjectOf(ui, a)))
        BeautyScope.FACE -> !failed && BeautyLogic.faceEnabled(a, ui.scan?.faceCount ?: 0)
        else -> !failed
    }
    val subject = subjectOf(ui, a)
    ScopedSlider(scope, a, subject, enabled, subjectValue(scope.params, a, subject))
}

@Composable
private fun BeautyNotes(ui: BeautyUi, section: BeautySection, item: Adjust) {
    if (section == BeautySection.BODY) {
        when (BeautyLogic.bodyNote(ui.scan, subjectOf(ui, Adjust.BODY_SLIM))) {
            BodyNote.NONE -> Unit
            BodyNote.DETECTING -> NoteText(stringResource(R.string.body_detecting))
            BodyNote.FAILED_SCAN -> NoteText(stringResource(R.string.face_failed), error = true)
            BodyNote.FAILED_BODIES -> NoteText(stringResource(R.string.body_failed), error = true)
            BodyNote.NO_BODIES -> NoteText(stringResource(R.string.body_none))
            BodyNote.SIDE -> NoteText(stringResource(R.string.body_side))
        }
        return
    }
    faceStatusText(ui.scan)?.let { NoteText(it, error = ui.scan?.status == AnalysisStatus.FAILED) }
    // Mặt nghiêng không bị bóp: thanh dáng mặt vẫn kéo được (giá trị vẫn lưu) nhưng không áp cho mặt đó.
    if (item in SHAPE_ITEMS && ui.scan != null && BeautyLogic.showTurnedNotice(ui.scan.turnedFaces, subjectOf(ui, item))) {
        NoteText(stringResource(R.string.face_turned))
    }
}

private val SHAPE_ITEMS = setOf(Adjust.FACE_SLIM, Adjust.CHIN_V, Adjust.EYE_ENLARGE, Adjust.NOSE_SLIM)

/** Kéo chân: gợi ý khi không đủ chỗ, kéo vạch điểm bắt đầu trên ảnh, trả về tự động. */
@Composable
private fun LegRow(p: EditParams, hint: String?, tools: ToolState, actions: BeautyActions) {
    hint?.takeIf { p[Adjust.LEG_LENGTHEN] > 0f }?.let { NoteText(it) }
    PillRow {
        Pill(stringResource(R.string.leg_start_edit), selected = tools.legEditing) { tools.legEditing = !tools.legEditing }
        if (p.legStart != null) Pill(stringResource(R.string.leg_start_auto)) { actions.legStart(null) }
    }
}

@Composable
private fun EraseProgress(progress: Float, onCancel: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.tool_erasing, (progress * 100f).roundToInt().coerceIn(0, 100)),
            style = MaterialTheme.typography.bodyMedium,
        )
        LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.tool_erase_cancel)) }
    }
}

/** Thanh cỡ cọ dùng chung cho mọi cọ (kể cả cọ tô vùng của AI). */
@Composable
fun BrushSize(tools: ToolState) = LabeledSlider(
    stringResource(R.string.tool_brush_size), tools.size, 0f..1f, (tools.size * 100f).roundToInt().toString(), onChange = { tools.size = it },
)

/** Mục "Công cụ": bốn cọ; xóa vật thể có "Xóa" và "Bỏ vùng tô"; chạm lại cọ đang chọn hoặc "Xong" là thoát. */
@Composable
private fun ToolsSection(ui: BeautyUi, tools: ToolState, actions: BeautyActions) {
    if (!ui.editingPhoto) {
        NoteText(stringResource(R.string.tools_photo_only))
        return
    }
    val tool = tools.tool
    if (tool != null) {
        BrushSize(tools)
        NoteText(
            stringResource(
                when (tool) {
                    BrushTool.PUSH -> R.string.tool_hint_push
                    BrushTool.RESTORE -> R.string.tool_hint_restore
                    BrushTool.ERASE -> R.string.tool_hint_erase
                    BrushTool.HEAL -> R.string.tool_hint_heal
                },
            ),
        )
    } else {
        NoteText(stringResource(R.string.tool_pick))
    }
    ToolStrip(
        BrushTool.entries.map { t ->
            ToolItem(t.icon, t.shortVi, selected = t == tool) { if (t == tool && ui.erasing == null) tools.exit() else tools.enter(t) }
        },
    )
    if (tool == null) return
    PillRow {
        if (tool == BrushTool.ERASE && ui.erasing == null) {
            val size = ui.imageSize
            val hasMask = tools.strokes.isNotEmpty() && size != null
            Pill(stringResource(R.string.tool_erase_run), enabled = hasMask, strong = true) {
                if (size != null) {
                    val mask = BrushLogic.rasterize(tools.strokes.toList(), size.first, size.second)
                    if (BrushLogic.bounds(mask) != null) actions.erase(mask)
                }
            }
            Pill(stringResource(R.string.tool_erase_clear), enabled = hasMask, onClick = tools::clearMask)
        }
        // Xong: thoát công cụ và phóng/dời về 1 (đang xóa thì chờ xong hoặc Hủy).
        Pill(stringResource(R.string.tool_done), enabled = ui.erasing == null, onClick = tools::exit)
    }
}
