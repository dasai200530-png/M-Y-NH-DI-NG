package com.tetherlut.app.ui.editor

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.app.ui.sessions.NameDialog
import com.tetherlut.edit.session.NextMode
import com.tetherlut.edit.session.NextPhoto
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.store.Recipe

/**
 * Hàng Combo ở màn sửa ảnh: chạm một combo là áp cho ảnh (một mục lịch sử, vẫn chỉnh tay tiếp được),
 * "Lưu combo" lưu chỉnh đang thấy, "Ảnh sau như ảnh này" cho các ảnh mới về nhận chỉnh này ([NextPhoto]).
 * Giữ lâu một combo để xóa.
 */
@Composable
fun ComboBar(vm: EditorViewModel, s: Session) {
    val combos by vm.combos.collectAsState()
    var naming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Recipe?>(null) }
    LaunchedEffect(Unit) { vm.refreshCombos() }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.combo_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        val photoId by vm.photoId.collectAsState()
        val next = NextPhoto.mode(s) == NextMode.LIKE_PHOTO && NextPhoto.sourceId(s) == photoId
        FilterChip(
            selected = next,
            enabled = !s.lutLocked,
            onClick = { if (next) vm.nextOriginal() else vm.useForNext() },
            label = { Text(stringResource(if (s.lutLocked) R.string.combo_next_locked else R.string.combo_next)) },
            leadingIcon = { Icon(if (s.lutLocked) Icons.Filled.Lock else Icons.Filled.Repeat, null, Modifier.size(18.dp)) },
        )
        AssistChip(
            onClick = { naming = true },
            label = { Text(stringResource(R.string.combo_save)) },
            leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) },
        )
        combos.forEach { c ->
            LongPressChip(c.name, onClick = { vm.applyCombo(c) }, onLongClick = { deleting = c })
        }
    }
    if (naming) {
        NameDialog(
            title = stringResource(R.string.recipe_name_title),
            initial = "",
            onDismiss = { naming = false },
            onConfirm = { name ->
                naming = false
                vm.saveCombo(name)
            },
        )
    }
    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.combo_delete_title, c.name)) },
            text = { Text(stringResource(R.string.combo_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    vm.deleteCombo(c.name)
                }) { Text(stringResource(R.string.menu_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
}

/** Chip có giữ lâu (FilterChip không có): chạm = áp combo, giữ lâu = hỏi xóa. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LongPressChip(label: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    val shape = MaterialTheme.shapes.small
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .height(32.dp)
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}
