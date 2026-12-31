package com.tetherlut.app.ui.editor

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.tetherlut.R
import com.tetherlut.app.ui.sessions.NameDialog

/**
 * Dữ liệu của thẻ Combo. [next] = ảnh chụp tiếp đang lấy chỉnh của ảnh này; [locked] = đã khóa LUT cho ảnh sau;
 * [forPhoto] = false ở màn phim: chỉ áp và lưu combo.
 */
class ComboUi(
    val names: List<String>,
    val next: Boolean = false,
    val locked: Boolean = false,
    val canApplyScene: Boolean = false,
    val forPhoto: Boolean = true,
)

class ComboActions(
    val apply: (String) -> Unit = {},
    val delete: (String) -> Unit = {},
    val save: (String) -> Unit = {},
    val next: () -> Unit = {},
    val scene: () -> Unit = {},
)

/**
 * Thẻ Combo: chạm một combo là áp cho ảnh (một bước hoàn tác, vẫn chỉnh tay tiếp được), giữ lâu để xóa. Dưới là lưu chỉnh
 * đang thấy thành combo, cho ảnh sau như ảnh này, và áp cho cả cảnh.
 */
@Composable
fun ComboPanel(ui: ComboUi, actions: ComboActions) {
    var naming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }
    EditorPanel {
        if (ui.names.isEmpty()) {
            NoteText("Chưa có combo nào. Chỉnh cho ưng rồi bấm Lưu combo, lần sau chạm một cái là áp cả bộ.")
        } else {
            NoteText("Chạm để áp, giữ lâu để xóa.")
            PillRow { ui.names.forEach { n -> Pill(n, onLongClick = { deleting = n }, longLabel = "Xóa combo") { actions.apply(n) } } }
        }
        val save = ToolItem(Icons.Filled.Add, stringResource(R.string.combo_save)) { naming = true }
        ToolStrip(
            if (!ui.forPhoto) listOf(save) else listOf(
                save,
                ToolItem(
                    if (ui.locked) Icons.Filled.Lock else Icons.Filled.Repeat,
                    if (ui.locked) "Đã khóa" else "Cho ảnh sau",
                    selected = ui.next, enabled = !ui.locked, onClick = actions.next,
                ),
                ToolItem(Icons.Filled.DoneAll, "Cả cảnh", enabled = ui.canApplyScene, onClick = actions.scene),
            ),
        )
        if (ui.next) NoteText("Ảnh chụp tiếp theo sẽ tự có chỉnh như ảnh này.")
    }
    if (naming) {
        NameDialog(
            title = stringResource(R.string.recipe_name_title),
            initial = "",
            onDismiss = { naming = false },
            onConfirm = { name ->
                naming = false
                actions.save(name)
            },
        )
    }
    deleting?.let { name ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.combo_delete_title, name)) },
            text = { Text(stringResource(R.string.combo_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    actions.delete(name)
                }) { Text(stringResource(R.string.menu_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
}
