package com.tetherlut.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.render.HslBand
import com.tetherlut.edit.session.Session

/** Tab "Chỉnh": các thanh màu cơ bản, rồi mục HSL chỉnh riêng từng dải màu. */
@Composable
internal fun AdjustTab(vm: EditorViewModel, s: Session, photoId: String, p: EditParams) {
    var band by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
        Adjust.basicColor.filter { it != Adjust.LUT_STRENGTH }.forEach { a -> SliderFor(vm, s, photoId, p, a) }
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.hsl_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            val anyHsl = Adjust.hsl.any { p[it] != it.default }
            TextButton(enabled = anyHsl, onClick = vm::resetHsl) {
                Text(stringResource(R.string.hsl_reset_all))
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HslBand.entries.forEachIndexed { i, b ->
                val edited = b.adjusts.any { p[it] != it.default }
                Box(
                    Modifier
                        .size(34.dp)
                        .border(if (i == band) 3.dp else 1.dp, if (i == band) Color.White else Color(0x55FFFFFF), CircleShape)
                        .padding(4.dp)
                        .background(Color(b.rgb), CircleShape)
                        .clickable { band = i }
                        .semantics { contentDescription = b.labelVi },
                    contentAlignment = Alignment.Center,
                ) {
                    if (edited) Box(Modifier.size(6.dp).background(Color.White, CircleShape))
                }
            }
        }
        val b = HslBand.entries[band.coerceIn(0, HslBand.entries.size - 1)]
        b.adjusts.forEach { a -> SliderFor(vm, s, photoId, p, a) }
    }
}
