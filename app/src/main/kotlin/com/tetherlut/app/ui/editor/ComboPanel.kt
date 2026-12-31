package com.tetherlut.app.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.edit.session.ComboPart

/**
 * Dữ liệu của thẻ Combo. [next] = ảnh chụp tiếp đang lấy chỉnh của ảnh này; [locked] = đã khóa LUT cho ảnh sau;
 * [forPhoto] = false ở màn phim: chỉ áp, lưu và chia sẻ combo. [parts] = các phần của ảnh này chọn được khi lưu, [leftOut] =
 * thao tác combo không mang theo được, [extras] = mỗi combo có gì ngoài màu.
 */
class ComboUi(
    val names: List<String>,
    val next: Boolean = false,
    val locked: Boolean = false,
    val canApplyScene: Boolean = false,
    val forPhoto: Boolean = true,
    val parts: List<ComboPart> = emptyList(),
    val leftOut: List<String> = emptyList(),
    val extras: Map<String, List<String>> = emptyMap(),
)

class ComboActions(
    val apply: (String) -> Unit = {},
    val delete: (String) -> Unit = {},
    val save: (String, Set<ComboPart>) -> Unit = { _, _ -> },
    val next: () -> Unit = {},
    val scene: () -> Unit = {},
    val share: (String) -> Unit = {},
    val import: () -> Unit = {},
)

/**
 * Thẻ Combo: chạm một combo là áp cho ảnh (một bước hoàn tác, vẫn chỉnh tay tiếp được), giữ lâu để chia sẻ hoặc xóa. Dưới
 * là lưu chỉnh đang thấy thành combo, cho ảnh sau như ảnh này, áp cho cả cảnh, chia sẻ và nhập combo.
 */
@Composable
fun ComboPanel(ui: ComboUi, actions: ComboActions) {
    var naming by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<String?>(null) }
    var sharing by remember { mutableStateOf(false) }
    EditorPanel {
        if (ui.names.isEmpty()) {
            NoteText("Chưa có combo nào. Chỉnh cho ưng rồi bấm Lưu combo, lần sau chạm một cái là áp cả bộ.")
        } else {
            NoteText("Chạm để áp, giữ lâu để chia sẻ hoặc xóa.")
            PillRow { ui.names.forEach { n -> Pill(n, onLongClick = { picked = n }, longLabel = "Chia sẻ hoặc xóa") { actions.apply(n) } } }
        }
        val save = ToolItem(Icons.Filled.Add, stringResource(R.string.combo_save)) { naming = true }
        val files = listOf(
            ToolItem(Icons.Filled.Share, "Chia sẻ", enabled = ui.names.isNotEmpty()) {
                if (ui.names.size == 1) actions.share(ui.names[0]) else sharing = true
            },
            ToolItem(Icons.Filled.FileOpen, "Nhập", onClick = actions.import),
        )
        ToolStrip(
            if (!ui.forPhoto) listOf(save) + files else listOf(
                save,
                ToolItem(
                    if (ui.locked) Icons.Filled.Lock else Icons.Filled.Repeat,
                    if (ui.locked) "Đã khóa" else "Cho ảnh sau",
                    selected = ui.next, enabled = !ui.locked, onClick = actions.next,
                ),
                ToolItem(Icons.Filled.DoneAll, "Cả cảnh", enabled = ui.canApplyScene, onClick = actions.scene),
            ) + files,
        )
        if (ui.next) NoteText("Ảnh chụp tiếp theo tự có màu và các thanh chỉnh như ảnh này. Muốn kèm cả vùng thì chọn một combo ở màn Chụp.")
    }
    if (naming) {
        SaveComboDialog(ui, onDismiss = { naming = false }) { name, parts ->
            naming = false
            actions.save(name, parts)
        }
    }
    if (sharing) {
        AlertDialog(
            onDismissRequest = { sharing = false },
            title = { Text("Chia sẻ combo nào?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ui.names.forEach { n ->
                        TextButton(onClick = {
                            sharing = false
                            actions.share(n)
                        }) { Text(n) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { sharing = false }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
    picked?.let { name ->
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text(name) },
            text = {
                val more = ui.extras[name].orEmpty()
                Text("Gồm màu, các thanh chỉnh${more.joinToString("") { ", $it" }}. " + stringResource(R.string.combo_delete_body))
            },
            confirmButton = {
                TextButton(onClick = {
                    picked = null
                    actions.share(name)
                }) { Text("Chia sẻ") }
            },
            dismissButton = {
                TextButton(onClick = {
                    picked = null
                    actions.delete(name)
                }) { Text(stringResource(R.string.menu_delete), color = MaterialTheme.colorScheme.error) }
            },
        )
    }
}

/** Đặt tên và chọn các phần sẽ lưu. Khung cắt mặc định không lưu vì mỗi ảnh thường cần một khung khác. */
@Composable
private fun SaveComboDialog(ui: ComboUi, onDismiss: () -> Unit, onSave: (String, Set<ComboPart>) -> Unit) {
    var name by remember { mutableStateOf("") }
    var parts by remember { mutableStateOf(ui.parts.toSet() - ComboPart.CROP) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.recipe_name_title)) },
        text = { SaveComboForm(ui, name, { name = it }, parts, { parts = it }) },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), parts) }) { Text(stringResource(R.string.dialog_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) } },
    )
}

/** Phần giữa của hộp Lưu combo; tách ra để thử được ngoài hộp thoại. */
@Composable
internal fun SaveComboForm(ui: ComboUi, name: String, onName: (String) -> Unit, parts: Set<ComboPart>, onParts: (Set<ComboPart>) -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, onName, singleLine = true)
        if (name.trim() in ui.names) Text("Đã có combo tên này, lưu là thay combo cũ.", color = MaterialTheme.colorScheme.error)
        if (ui.parts.isNotEmpty()) {
            Text("Lưu kèm màu và các thanh chỉnh:", style = MaterialTheme.typography.bodySmall)
            ui.parts.forEach { p ->
                FilterChip(p in parts, { onParts(if (p in parts) parts - p else parts + p) }, { Text(p.labelVi) })
            }
        }
        if (ComboPart.LOCALS in ui.parts || ComboPart.PEOPLE in ui.parts) {
            Text(
                "Vùng rơi đúng chỗ cũ trong khung hình, từng người tính theo thứ tự trên ảnh. Ảnh sau bố cục khác thì kéo lại.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (ui.leftOut.isNotEmpty()) {
            Text(
                "Không lưu được: ${ui.leftOut.joinToString(", ")}. Chúng gắn với đúng tấm ảnh này.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
