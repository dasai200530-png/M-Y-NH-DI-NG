package com.tetherlut.app.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams

/** true = bảng công cụ nằm bên phải ảnh (nằm ngang): icon xếp nhiều hàng thay vì một hàng cuộn ngang. */
val LocalEditorWide = staticCompositionLocalOf { false }

/** Các thao tác của thanh kéo, theo đúng thứ tự callback mà [SliderEdits] cần. */
interface EditSliders {
    fun drag(a: Adjust, v: Float)
    fun commitDrag()
    fun sliderPressed()
    fun sliderTapped()
    fun reset(a: Adjust)
}

/** Những gì một thanh kéo cần: thông số hiệu lực, nơi ghi, và mục đã được đặt ở bậc đang sửa hay chưa. */
class SliderScope(
    val params: EditParams,
    val edits: EditSliders,
    val overridden: (Adjust, subject: Int?) -> Boolean = { _, _ -> false },
)

/** Một ô icon của hàng công cụ. [edited] = có chấm xanh (mục này đang khác mặc định). */
class ToolItem(
    val icon: ImageVector,
    val label: String,
    val selected: Boolean = false,
    val edited: Boolean = false,
    val enabled: Boolean = true,
    /** Màu riêng của icon (vd. màu tách tông); null = theo giao diện. */
    val tint: Color? = null,
    val onClick: () -> Unit,
)

/**
 * Khung bảng của một thẻ. Dọc: nội dung ở trên (cuộn khi thiếu chỗ), hàng mục con [sections] luôn đứng yên ở dưới, gần
 * ngón tay. Ngang: mục con ở trên, nội dung cuộn bên dưới.
 */
@Composable
fun EditorPanel(sections: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val wide = LocalEditorWide.current
    Column(Modifier.fillMaxWidth()) {
        if (wide) sections?.invoke()
        Column(
            Modifier.weight(1f, fill = wide).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp),
            content = content,
        )
        if (!wide) sections?.invoke()
    }
}

/** Hàng mục con dạng viên thuốc. */
@Composable
fun SectionPills(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(if (on) colors.surfaceContainerHighest else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .semantics { this.selected = on }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    color = if (on) colors.onSurface else colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ToolStrip(items: List<ToolItem>) {
    if (LocalEditorWide.current) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) { items.forEach { ToolTile(it) } }
    } else {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) { items.forEach { ToolTile(it) } }
    }
}

@Composable
private fun ToolTile(item: ToolItem) {
    val colors = MaterialTheme.colorScheme
    val color = if (item.selected) colors.primary else colors.onSurfaceVariant
    Box(
        Modifier
            .width(68.dp)
            .height(68.dp)
            .alpha(if (item.enabled) 1f else 0.38f)
            .clip(MaterialTheme.shapes.medium)
            .background(if (item.selected) colors.primaryContainer else Color.Transparent)
            .clickable(enabled = item.enabled, role = Role.Button, onClick = item.onClick)
            .semantics { selected = item.selected },
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            Icon(item.icon, null, tint = item.tint ?: color, modifier = Modifier.size(26.dp))
            Text(
                item.label,
                style = MaterialTheme.typography.labelSmall,
                color = if (item.selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (item.edited) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(6.dp).background(colors.primary, CircleShape))
    }
}

/** Mục đang chọn của từng bảng (khóa → vị trí), giữ lại khi đổi thẻ hoặc xoay máy. */
class PanelPicks(start: Map<String, Int> = emptyMap()) {
    private val map = mutableStateMapOf<String, Int>().apply { putAll(start) }

    operator fun get(key: String): Int = map[key] ?: 0
    operator fun set(key: String, value: Int) {
        map[key] = value
    }

    companion object {
        val Saver: Saver<PanelPicks, Any> = listSaver(
            save = { p -> p.map.entries.map { "${it.key}=${it.value}" } },
            restore = { l -> PanelPicks(l.associate { it.substringBefore('=') to it.substringAfter('=').toInt() }) },
        )
    }
}

/** Hàng viên thuốc: cuộn ngang khi dọc, xuống dòng khi bảng nằm bên phải. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PillRow(content: @Composable () -> Unit) {
    if (LocalEditorWide.current) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { content() }
    } else {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { content() }
    }
}

/** Viên chọn; [strong] = nút chính nền xanh. Giữ lâu nếu có [onLongClick]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Pill(
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    strong: Boolean = false,
    icon: ImageVector? = null,
    onLongClick: (() -> Unit)? = null,
    longLabel: String? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val fill = if (strong) colors.primary else if (selected) colors.primaryContainer else colors.surfaceContainerHigh
    val color = if (strong) colors.onPrimary else if (selected) colors.onPrimaryContainer else colors.onSurface
    Row(
        Modifier
            .height(44.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(CircleShape)
            .background(fill)
            .then(if (selected) Modifier.border(1.5.dp, colors.primary, CircleShape) else Modifier)
            .combinedClickable(enabled = enabled, role = Role.Button, onLongClickLabel = longLabel, onLongClick = onLongClick, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Text(label, color = color, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** Thanh kéo của mục [a] với đối tượng [subject] (mặt / người đang chọn, null = chung). */
@Composable
fun ScopedSlider(scope: SliderScope, a: Adjust, subject: Int? = null, enabled: Boolean = true, value: Float = scope.params[a]) {
    AdjustSlider(
        adjust = a,
        value = value,
        overridden = scope.overridden(a, subject),
        onChange = { scope.edits.drag(a, it) },
        onChangeFinished = scope.edits::commitDrag,
        onPress = scope.edits::sliderPressed,
        onTap = scope.edits::sliderTapped,
        onReset = { scope.edits.reset(a) },
        enabled = enabled,
    )
}

/** Một thanh kéo cho mục đang chọn, bên dưới là hàng icon để đổi mục. Dùng cho mọi nhóm chỉ gồm các mục chỉnh thường. */
@Composable
fun AdjustPicker(
    scope: SliderScope,
    items: List<Adjust>,
    selected: Int,
    onSelect: (Int) -> Unit,
    tint: (Adjust) -> Color? = { null },
) {
    val current = items[selected.coerceIn(items.indices)]
    ScopedSlider(scope, current)
    ToolStrip(
        items.mapIndexed { i, a ->
            ToolItem(
                a.icon, a.shortVi, selected = a == current, edited = scope.params[a] != a.default, tint = tint(a),
                onClick = { onSelect(i) },
            )
        },
    )
}

/** Thanh kéo mảnh, nút tròn trắng. Phần xanh tính từ [origin] (0 của thanh hai chiều nằm giữa). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThinSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onDone: (() -> Unit)? = null,
    enabled: Boolean = true,
    origin: Float = range.start,
) {
    val colors = MaterialTheme.colorScheme
    val active = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.3f)
    val rest = colors.outlineVariant
    Slider(
        value = value.coerceIn(range),
        onValueChange = onChange,
        onValueChangeFinished = onDone,
        valueRange = range,
        enabled = enabled,
        modifier = modifier,
        thumb = { Box(Modifier.size(22.dp).background(if (enabled) Color.White else colors.outline, CircleShape)) },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(22.dp)) {
                val span = range.endInclusive - range.start
                fun x(v: Float) = size.width * ((v - range.start) / span).coerceIn(0f, 1f)
                val y = size.height / 2
                val thick = 4.dp.toPx()
                drawLine(rest, Offset(0f, y), Offset(size.width, y), thick, StrokeCap.Round)
                val zero = x(origin)
                if (origin > range.start && origin < range.endInclusive) {
                    drawLine(rest, Offset(zero, y - 6.dp.toPx()), Offset(zero, y + 6.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                }
                drawLine(active, Offset(zero, y), Offset(x(state.value), y), thick, StrokeCap.Round)
            }
        },
    )
}

/** Thanh kéo thường (không phải mục chỉnh): cỡ cọ, góc xoay, thông số vùng. */
@Composable
fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    text: String,
    onChange: (Float) -> Unit,
    onDone: (() -> Unit)? = null,
    origin: Float = range.start,
) = SliderRow(label, text, bold = false, enabled = true, modifier = Modifier) {
    ThinSlider(value, range, onChange, it, onDone, origin = origin)
}

/** Một dòng: nhãn, thanh kéo, giá trị đậm bên phải. */
@Composable
internal fun SliderRow(
    label: String,
    text: String,
    bold: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    slider: @Composable (Modifier) -> Unit,
) {
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f)
    Row(modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            color = color,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(104.dp),
        )
        slider(Modifier.weight(1f))
        Text(
            text,
            color = color,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(48.dp),
        )
    }
}

/** Câu ghi chú nhỏ trong bảng. */
@Composable
fun NoteText(text: String, error: Boolean = false) {
    Text(
        text,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
    )
}
