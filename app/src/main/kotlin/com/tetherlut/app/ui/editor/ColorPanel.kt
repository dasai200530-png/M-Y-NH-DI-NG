package com.tetherlut.app.ui.editor

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.lut.LutEntry
import java.time.LocalDateTime

/** Dữ liệu của thẻ Màu. [overridden] = bậc đang sửa tự đặt LUT; [inherited] = LUT của bậc trên. */
class ColorUi(
    val library: LutSnapshot?,
    val missing: Boolean,
    val overridden: Boolean,
    val inherited: LutEntry?,
    val image: PreviewImage?,
    /** Đang bắt chước màu từ ảnh mẫu. */
    val matching: Boolean,
)

/** Thẻ Màu: độ mạnh LUT, dải LUT xem trước trên chính ảnh này, nhóm LUT, và ba việc phụ (tìm, bắt chước màu, thư viện). */
@Composable
fun ColorPanel(
    scope: SliderScope,
    ui: ColorUi,
    thumb: suspend (PreviewImage, LutEntry?) -> Bitmap?,
    onPick: (LutRef?) -> Unit,
    onOpenLuts: () -> Unit,
    /** null = màn này không có "Bắt chước màu". */
    onMatch: ((Uri, String) -> Unit)?,
    inheritable: Boolean = true,
) {
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    val groups = ui.library?.groups.orEmpty()
    val selectedGroup = group?.takeIf { id -> groups.any { it.id == id } }
    val entries = remember(ui.library, selectedGroup, query) {
        EditorLogic.stripEntries(ui.library?.entries.orEmpty(), selectedGroup, query)
    }
    EditorPanel(
        sections = {
            SectionPills(
                listOf(stringResource(R.string.lut_all_groups)) + groups.map { it.name },
                groups.indexOfFirst { it.id == selectedGroup } + 1,
            ) { group = groups.getOrNull(it - 1)?.id }
        },
    ) {
        if (ui.missing) NoteText(stringResource(R.string.lut_deleted), error = true)
        ScopedSlider(scope, Adjust.LUT_STRENGTH)
        LutStrip(entries, scope.params.lutId, ui.overridden, ui.inherited, ui.image, thumb, onPick, inheritable)
        if (searching) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.lut_search)) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        PillRow {
            Pill(stringResource(R.string.lut_search), selected = searching, icon = Icons.Filled.Search) {
                searching = !searching
                if (!searching) query = "" // Đóng ô tìm thì hiện lại đủ LUT.
            }
            if (onMatch != null) ColorMatchPill(ui.matching, onMatch)
            Pill(stringResource(R.string.btn_lut_library), icon = Icons.Filled.PhotoLibrary, onClick = onOpenLuts)
        }
    }
}

/** "Bắt chước màu từ ảnh mẫu": chọn ảnh bằng Photo Picker, hỏi tên LUT, rồi chạy nền. */
@Composable
private fun ColorMatchPill(running: Boolean, onMatch: (Uri, String) -> Unit) {
    var picked by remember { mutableStateOf<Uri?>(null) }
    var name by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            name = ColorMatchFlow.defaultNameAt(LocalDateTime.now())
            picked = uri
        }
    }
    Pill(
        stringResource(if (running) R.string.color_match_running else R.string.btn_color_match),
        enabled = !running,
        icon = Icons.Filled.Colorize,
    ) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    picked?.let { uri ->
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text(stringResource(R.string.color_match_name_title)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.color_match_name_label)) },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    picked = null
                    onMatch(uri, name)
                }) { Text(stringResource(R.string.color_match_create)) }
            },
            dismissButton = { TextButton(onClick = { picked = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
}
