package com.tetherlut.app.ui.editor

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.tetherlut.app.TetherApp
import com.tetherlut.app.share.SharedFiles
import com.tetherlut.edit.store.SharedFileException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Hai nút tệp của thẻ Combo: gửi một combo, và nhập combo (hay LUT) từ tệp. */
class ComboFiles(val share: (String) -> Unit, val import: () -> Unit)

@Composable
fun rememberComboFiles(onAdded: () -> Unit): ComboFiles {
    val context = LocalContext.current
    val app = context.applicationContext as TetherApp
    val added by rememberUpdatedState(onAdded)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        app.scope.launch(Dispatchers.Main) {
            app.showMessage(
                try {
                    SharedFiles.add(app, SharedFiles.open(app, uri))
                } catch (e: SharedFileException) {
                    e.messageVi
                },
            )
            added()
        }
    }
    return remember(picker) {
        ComboFiles(
            share = { name ->
                app.scope.launch(Dispatchers.Main) {
                    try {
                        SharedFiles.exportCombo(app, name)?.let { SharedFiles.send(context, it) }
                    } catch (e: Exception) {
                        app.log("Chia sẻ combo lỗi: ${e.javaClass.simpleName}")
                        Toast.makeText(app, "Chưa chia sẻ được combo", Toast.LENGTH_LONG).show()
                    }
                }
            },
            import = { picker.launch(arrayOf("*/*")) },
        )
    }
}
