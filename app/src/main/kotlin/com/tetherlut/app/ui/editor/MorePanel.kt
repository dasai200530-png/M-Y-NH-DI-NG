package com.tetherlut.app.ui.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.effects.EffectPreset
import com.tetherlut.edit.effects.EffectPresets

private const val MORE_SECTION = "more.section"

/** Thẻ Thêm: nhóm hiệu ứng dựng sẵn, bốn nhóm thanh hiệu ứng ([EffectsLogic.sections]) và AI ([ai]). */
@Composable
fun MorePanel(
    scope: SliderScope,
    picks: PanelPicks,
    hasPerson: Boolean?,
    onPreset: (EffectPreset) -> Unit,
    ai: @Composable () -> Unit,
) {
    val labels = listOf("Mẫu") + EffectsLogic.sections.map { it.titleVi } + "AI"
    val index = picks[MORE_SECTION].coerceIn(labels.indices)
    EditorPanel(sections = { SectionPills(labels, index) { picks[MORE_SECTION] = it } }) {
        when (index) {
            0 -> {
                NoteText("Chạm một mẫu để áp cả bộ hiệu ứng, rồi chỉnh tay thêm ở các mục bên cạnh.")
                val active = EffectsLogic.activePreset(scope.params)
                PillRow { EffectPresets.all.forEach { p -> Pill(p.nameVi, selected = p == active) { onPreset(p) } } }
            }
            labels.lastIndex -> ai()
            else -> {
                val section = EffectsLogic.sections[index - 1]
                val key = "more.$index"
                AdjustPicker(
                    scope, section.items, picks[key], { picks[key] = it },
                    tint = { a -> EffectsLogic.hueSwatch(a, scope.params[a])?.let { Color(it[0], it[1], it[2]) } },
                )
                if (Adjust.BG_BLUR in section.items) EffectsLogic.bgBlurHint(scope.params, hasPerson)?.let { NoteText(it) }
            }
        }
    }
}
