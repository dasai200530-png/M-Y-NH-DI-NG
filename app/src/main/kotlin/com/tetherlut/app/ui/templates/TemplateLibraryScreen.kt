package com.tetherlut.app.ui.templates

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.template.TemplateEntry
import com.tetherlut.app.ui.collage.CollageViewModelLogic
import com.tetherlut.app.ui.collage.TemplateCard
import com.tetherlut.edit.template.TemplateError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Thư viện mẫu ghép (từ Cài đặt): nhập gói .zip, xóa mẫu đã nhập (giữ lâu), xem hướng dẫn tự làm mẫu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplateLibraryScreen(app: TetherApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    val entries by produceState<List<TemplateEntry>?>(null, revision) { value = withContext(Dispatchers.IO) { app.templates.all() } }
    var importing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<TemplateEntry?>(null) }
    var showGuide by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            try {
                val t = app.templates.import(uri)
                Toast.makeText(context, context.getString(R.string.templates_imported_done, t.name), Toast.LENGTH_LONG).show()
                revision++
            } catch (e: CancellationException) {
                throw e
            } catch (e: TemplateError) {
                // Lỗi nhập đã là một câu tiếng Việt hoàn chỉnh: hiện nguyên văn.
                Toast.makeText(context, e.message ?: context.getString(R.string.action_failed), Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                app.log("Nhập mẫu lỗi: $e")
                Toast.makeText(context, R.string.action_failed, Toast.LENGTH_LONG).show()
            } finally {
                importing = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.templates_library_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        val list = entries ?: return@Scaffold
        LazyVerticalGrid(
            columns = GridCells.Adaptive(140.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "actions", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(enabled = !importing, onClick = { picker.launch(arrayOf("application/zip", "application/x-zip-compressed")) }) {
                        Text(stringResource(if (importing) R.string.importing else R.string.templates_import))
                    }
                    TextButton(onClick = { showGuide = !showGuide }) { Text(stringResource(R.string.templates_guide_title)) }
                    if (showGuide) Text(stringResource(R.string.templates_guide_body), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.templates_delete_hint), style = MaterialTheme.typography.bodySmall)
                }
            }
            CollageViewModelLogic.groups(list).forEach { group ->
                item(key = "h-${group.category}", span = { GridItemSpan(maxLineSpan) }) {
                    Text(group.category ?: stringResource(R.string.templates_imported), style = MaterialTheme.typography.titleSmall)
                }
                items(group.entries, key = { it.template.id }) { entry ->
                    TemplateCard(app, entry.template, onClick = {}, onLongClick = if (entry.builtIn) null else ({ deleting = entry }))
                }
            }
        }
    }

    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            text = { Text(stringResource(R.string.templates_delete_confirm, entry.template.name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    app.log("UI: xóa mẫu ${entry.template.id}")
                    scope.launch {
                        withContext(Dispatchers.IO) { app.templates.delete(entry.template.id) }
                        revision++
                    }
                }) { Text(stringResource(R.string.menu_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
}
