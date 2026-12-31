package com.tetherlut.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.render.HslBand

/** Ba mục con của thẻ Chỉnh; "Theo vùng" chỉ có khi sửa từng ảnh. */
enum class AdjustSection(val labelVi: String) {
    WHOLE("Cả ảnh"),
    HSL("Từng màu"),
    LOCAL("Theo vùng"),
}

const val ADJUST_SECTION = "adjust.section"

private val WHOLE_ITEMS = Adjust.basicColor.filter { it != Adjust.LUT_STRENGTH }

fun adjustSection(picks: PanelPicks, editingPhoto: Boolean): AdjustSection =
    AdjustSection.entries[picks[ADJUST_SECTION].coerceIn(0, if (editingPhoto) 2 else 1)]

/** Thẻ Chỉnh: các mục cơ bản, HSL theo tám dải màu, hoặc chỉnh theo vùng ([local]). */
@Composable
fun AdjustPanel(scope: SliderScope, editingPhoto: Boolean, picks: PanelPicks, onResetHsl: () -> Unit, local: @Composable () -> Unit) {
    val section = adjustSection(picks, editingPhoto)
    val labels = AdjustSection.entries.filter { editingPhoto || it != AdjustSection.LOCAL }.map { it.labelVi }
    EditorPanel(sections = { SectionPills(labels, section.ordinal) { picks[ADJUST_SECTION] = it } }) {
        when (section) {
            AdjustSection.WHOLE -> AdjustPicker(scope, WHOLE_ITEMS, picks["adjust.item"], { picks["adjust.item"] = it })
            AdjustSection.HSL -> HslSection(scope, picks, onResetHsl)
            AdjustSection.LOCAL -> local()
        }
    }
}

@Composable
internal fun HslSection(scope: SliderScope, picks: PanelPicks, onReset: () -> Unit) {
    val p = scope.params
    val band = HslBand.entries[picks["hsl.band"].coerceIn(HslBand.entries.indices)]
    val current = band.adjusts[picks["hsl.item"].coerceIn(band.adjusts.indices)]
    ScopedSlider(scope, current)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp)) {
        HslBand.entries.forEach { b ->
            val on = b == band
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable { picks["hsl.band"] = b.ordinal }
                    .semantics {
                        contentDescription = b.labelVi
                        selected = on
                    }
                    .padding(7.dp)
                    .border(if (on) 3.dp else 1.dp, if (on) Color.White else Color(0x55FFFFFF), CircleShape)
                    .padding(if (on) 5.dp else 3.dp)
                    .background(Color(b.rgb), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (b.adjusts.any { p[it] != it.default }) Box(Modifier.size(6.dp).background(Color.White, CircleShape))
            }
        }
    }
    ToolStrip(
        band.adjusts.mapIndexed { i, a ->
            ToolItem(a.icon, a.shortVi, selected = a == current, edited = p[a] != a.default) { picks["hsl.item"] = i }
        } + ToolItem(Icons.Filled.RestartAlt, "Đặt lại", enabled = Adjust.hsl.any { p[it] != it.default }, onClick = onReset),
    )
}
