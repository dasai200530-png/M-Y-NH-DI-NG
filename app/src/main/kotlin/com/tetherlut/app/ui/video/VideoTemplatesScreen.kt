package com.tetherlut.app.ui.video

import android.app.Application
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.common.ButtonIcon
import com.tetherlut.app.video.VideoError
import com.tetherlut.edit.music.Songs
import com.tetherlut.edit.video.template.BuiltInTemplates
import com.tetherlut.edit.video.template.FrameStyle
import com.tetherlut.edit.video.template.TemplateRules
import com.tetherlut.edit.video.template.VideoTemplate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class VideoTemplatesViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as TetherApp
    private val store = app.videoTemplates

    @OptIn(ExperimentalCoroutinesApi::class)
    val templates: StateFlow<List<VideoTemplate>> = store.revision
        .mapLatest { runCatching { store.list() }.getOrDefault(BuiltInTemplates.all) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, BuiltInTemplates.all)

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _open = MutableSharedFlow<String>(extraBufferCapacity = 1)
    /** id mẫu vừa tạo/sao chép, để mở màn sửa. */
    val open: SharedFlow<String> = _open.asSharedFlow()

    private fun work(label: String, block: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: VideoError) {
                _messages.tryEmit(e.messageVi)
            } catch (e: Exception) {
                app.log("Mẫu video: $label lỗi ${e.javaClass.simpleName}")
                _messages.tryEmit("Không $label được")
            } finally {
                _busy.value = false
            }
        }
    }

    fun create() = work("tạo mẫu") {
        val t = store.save(TemplateRules.blank(store.newId()))
        _open.tryEmit(t.id)
    }

    fun duplicate(t: VideoTemplate) = work("sao chép mẫu") {
        val copy = store.duplicate(t)
        _open.tryEmit(copy.id)
    }

    fun delete(t: VideoTemplate) = work("xoá mẫu") { store.delete(t.id) }

    fun importZip(uri: Uri) = work("nhập gói mẫu") {
        val t = store.importZip(getApplication<Application>().contentResolver, uri)
        _messages.tryEmit("Đã nhập mẫu \"${t.name}\"")
    }

    fun exportZip(t: VideoTemplate, uri: Uri) = work("xuất gói mẫu") {
        store.exportZip(getApplication<Application>().contentResolver, t, uri)
        _messages.tryEmit("Đã lưu gói mẫu")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoTemplatesScreen(
    app: TetherApp,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    vm: VideoTemplatesViewModel = viewModel(),
) {
    val templates by vm.templates.collectAsState()
    val busy by vm.busy.collectAsState()
    val context = LocalContext.current
    var exporting by remember { mutableStateOf<VideoTemplate?>(null) }
    var deleting by remember { mutableStateOf<VideoTemplate?>(null) }

    LaunchedEffect(Unit) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    LaunchedEffect(Unit) { vm.open.collect { onEdit(it) } }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importZip(uri)
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val t = exporting
        exporting = null
        if (uri != null && t != null) vm.exportZip(t, uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.vt_manage_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = vm::create, enabled = !busy) {
                            ButtonIcon(Icons.Filled.Add)
                            Text(stringResource(R.string.vt_new))
                        }
                        OutlinedButton(
                            onClick = { importer.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                            enabled = !busy,
                        ) {
                            ButtonIcon(Icons.Filled.FileDownload)
                            Text(stringResource(R.string.vt_import))
                        }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.vt_help), style = MaterialTheme.typography.bodySmall)
                }
            }
            items(templates, key = { it.id }) { t ->
                Card(Modifier.fillMaxWidth()) {
                    Row {
                        TemplateCover(t, null, app.videoTemplates::asset, Modifier.width(84.dp).aspectRatio(9f / 16f))
                        Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(t.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                if (t.builtIn) Text(stringResource(R.string.vt_builtin), style = MaterialTheme.typography.labelSmall)
                            }
                            Text(
                                stringResource(R.string.vt_info, t.slots.size, t.slots.sumOf { it.durationMs } / 1000, t.transition.labelVi),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            val extras = listOfNotNull(
                                (t.musicName?.takeIf { t.music != null } ?: Songs.byId(t.track)?.nameVi)?.let { "Nhạc: $it" },
                                t.frameStyle.takeIf { it != FrameStyle.NONE }?.let { "Khung: ${it.labelVi}" },
                                t.frame?.let { stringResource(R.string.vt_has_frame) },
                                t.intro?.let { "Intro" },
                                t.outro?.let { "Outro" },
                            )
                            if (extras.isNotEmpty()) Text(extras.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (t.builtIn) {
                                    TextButton(onClick = { vm.duplicate(t) }, enabled = !busy) {
                                        ButtonIcon(Icons.Filled.ContentCopy)
                                        Text(stringResource(R.string.vt_copy_edit))
                                    }
                                } else {
                                    TextButton(onClick = { onEdit(t.id) }, enabled = !busy) {
                                        ButtonIcon(Icons.Filled.Edit)
                                        Text(stringResource(R.string.vt_edit))
                                    }
                                    TextButton(onClick = { vm.duplicate(t) }, enabled = !busy) {
                                        ButtonIcon(Icons.Filled.ContentCopy)
                                        Text(stringResource(R.string.vt_copy))
                                    }
                                    TextButton(
                                        onClick = {
                                            exporting = t
                                            exporter.launch(VideoUiLogic.zipName(t.name))
                                        },
                                        enabled = !busy,
                                    ) {
                                        ButtonIcon(Icons.Filled.FileUpload)
                                        Text(stringResource(R.string.vt_export))
                                    }
                                    IconButton(onClick = { deleting = t }, enabled = !busy) {
                                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.vt_delete))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deleting?.let { t ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.vt_delete_title, t.name)) },
            text = { Text(stringResource(R.string.vt_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    vm.delete(t)
                }) { Text(stringResource(R.string.vt_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.vt_cancel)) } },
        )
    }
}
