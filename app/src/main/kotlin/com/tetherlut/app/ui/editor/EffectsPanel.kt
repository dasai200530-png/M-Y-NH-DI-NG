package com.tetherlut.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.effects.EffectPresets
import com.tetherlut.edit.session.Session

/**
 * Tab Hiệu ứng: hàng chip nhóm sẵn (chạm = một mục lịch sử ở bậc đang sửa), rồi bốn nhóm thanh
 * ([EffectsLogic.sections]). Hai thanh màu tách tông hiện ô màu cạnh nhãn; Xóa phông có gợi ý khi ảnh không có người.
 */
@Composable
fun EffectsPanel(vm: EditorViewModel, s: Session, photoId: String, p: EditParams) {
    val hasPerson by vm.bgBlurHasPerson.collectAsState()
    val active = EffectsLogic.activePreset(p)
    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EffectPresets.all.forEach { preset ->
                FilterChip(
                    selected = preset == active,
                    onClick = { vm.applyEffectPreset(preset) },
                    label = { Text(preset.nameVi) },
                )
            }
        }
        for (section in EffectsLogic.sections) {
            Text(
                section.titleVi,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 12.dp, top = 8.dp),
            )
            for (a in section.items) {
                val swatch = EffectsLogic.hueSwatch(a, p[a])
                SliderFor(
                    vm, s, photoId, p, a,
                    labelExtra = swatch?.let { c -> { HueSwatch(Color(c[0], c[1], c[2])) } },
                )
                if (a == Adjust.BG_BLUR) {
                    EffectsLogic.bgBlurHint(p, hasPerson)?.let {
                        Text(
                            it,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HueSwatch(color: Color) {
    Box(Modifier.size(16.dp).background(color, CircleShape))
}
