package com.tetherlut.app.ui.luts

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.editor.EditorLogic
import com.tetherlut.app.ui.editor.LutSnapshot
import com.tetherlut.app.ui.sessions.NameDialog
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.lut.LutFormatException
import com.tetherlut.edit.lut.LutGroup
import com.tetherlut.edit.lut.LutLibrary
import com.tetherlut.edit.session.SessionOps
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LutImportSummary(val added: Int, val errors: List<String>)

class LutLibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as TetherApp

    private val _lib = MutableStateFlow<LutSnapshot?>(null)
    val lib: StateFlow<LutSnapshot?> = _lib.asStateFlow()

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _importResult = MutableStateFlow<LutImportSummary?>(null)
    val importResult: StateFlow<LutImportSummary?> = _importResult.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) { refresh() }
    }

    fun createGroup(name: String) = op("tạo nhóm \"$name\"") { it.createGroup(name) }
    fun renameGroup(id: String, name: String) = op("đổi tên nhóm $id") { it.renameGroup(id, name) }
    fun deleteGroup(id: String) = op("xóa nhóm $id") { it.deleteGroup(id) }
    fun moveGroup(id: String, toIndex: Int) = op("chuyển nhóm $id tới $toIndex") { it.moveGroup(id, toIndex) }
    fun rename(id: String, name: String) = op("đổi tên LUT $id") { it.rename(id, name) }
    fun move(id: String, groupId: String) = op("chuyển LUT $id sang nhóm $groupId") { it.move(id, groupId) }
    fun setFavorite(id: String, favorite: Boolean) = op("yêu thích LUT $id = $favorite") { it.setFavorite(id, favorite) }

    /** Xóa LUT rồi bỏ mọi chỗ dùng nó ở mọi Buổi (các bậc đó thừa hưởng lại). Chạy ở scope của app. */
    fun delete(entry: LutEntry) {
        app.log("UI: xóa LUT ${entry.id} \"${entry.name}\"")
        app.scope.launch(Dispatchers.IO) {
            try {
                app.withLuts { it.delete(entry.id) }
                val repo = app.repository
                repo.load()
                for (s in repo.sessions.value) repo.update(s.id) { SessionOps.clearLutEverywhere(it, entry.id) }
                _messages.tryEmit(app.getString(R.string.lut_deleted_done, entry.name))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                app.log("Xóa LUT ${entry.id} lỗi: $e")
                _messages.tryEmit(app.getString(R.string.action_failed))
            }
            refresh()
        }
    }

    /** Nhập các tệp .cube / .zip vào [groupId]; kết quả (số LUT thêm được + lỗi) ở [importResult]. */
    fun import(uris: List<Uri>, groupId: String) {
        if (uris.isEmpty()) return
        _importing.value = true
        app.log("UI: nhập ${uris.size} tệp LUT vào nhóm $groupId")
        app.scope.launch(Dispatchers.IO) {
            var added = 0
            val errors = ArrayList<String>()
            for (uri in uris) {
                val name = displayName(uri)
                try {
                    when {
                        name.endsWith(".zip", ignoreCase = true) -> {
                            val r = app.withLuts { l -> open(uri).use { l.importZip(it, groupId) } }
                            added += r.added.size
                            errors += r.errors
                        }
                        name.endsWith(".cube", ignoreCase = true) -> {
                            val bytes = open(uri).use { readLimited(it) }
                            if (bytes == null) {
                                errors += "$name: ${app.getString(R.string.import_too_large)}"
                            } else {
                                app.withLuts { it.importCube(name, bytes, groupId) }
                                added++
                            }
                        }
                        else -> errors += "$name: ${app.getString(R.string.import_not_lut)}"
                    }
                } catch (e: LutFormatException) {
                    errors += "$name: ${e.messageVi}"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    app.log("Nhập LUT $name lỗi: $e")
                    errors += "$name: ${app.getString(R.string.import_read_failed)}"
                }
            }
            app.log("Nhập LUT xong: thêm $added, lỗi ${errors.size}: $errors")
            _importResult.value = LutImportSummary(added, errors)
            _importing.value = false
            refresh()
        }
    }

    fun dismissImportResult() {
        _importResult.value = null
    }

    private fun op(what: String, block: (LutLibrary) -> Unit) {
        app.log("UI: thư viện LUT – $what")
        viewModelScope.launch(Dispatchers.IO) {
            try {
                app.withLuts(block)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                app.log("Thư viện LUT: $what lỗi: $e")
                _messages.tryEmit(app.getString(R.string.action_failed))
            }
            refresh()
        }
    }

    private suspend fun refresh() {
        try {
            _lib.value = app.withLuts { LutSnapshot(it.groups, it.entries) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            app.log("Đọc thư viện LUT lỗi: $e")
        }
    }

    private fun open(uri: Uri): InputStream =
        app.contentResolver.openInputStream(uri) ?: throw java.io.FileNotFoundException(uri.toString())

    private fun displayName(uri: Uri): String {
        val fromQuery = try {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
        return fromQuery ?: uri.lastPathSegment?.substringAfterLast('/') ?: uri.toString()
    }

    /** null nếu tệp lớn hơn giới hạn. */
    private fun readLimited(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) return out.toByteArray()
            out.write(buf, 0, n)
            if (out.size() > MAX_CUBE_BYTES) return null
        }
    }

    private companion object {
        const val MAX_CUBE_BYTES = 64 * 1024 * 1024
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LutLibraryScreen(onBack: () -> Unit, vm: LutLibraryViewModel = viewModel()) {
    val lib by vm.lib.collectAsState()
    val importing by vm.importing.collectAsState()
    val importResult by vm.importResult.collectAsState()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var group by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }

    val groups = lib?.groups.orEmpty()
    val selectedGroup = group?.takeIf { id -> groups.any { it.id == id } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.import(uris, selectedGroup ?: LutLibrary.UNGROUPED_GROUP)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.luts_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.tab_luts)) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.tab_groups)) })
            }
            val snapshot = lib ?: return@Column
            if (tab == 0) {
                LutsTab(
                    vm = vm,
                    snapshot = snapshot,
                    selectedGroup = selectedGroup,
                    onGroup = { group = it },
                    importing = importing,
                    onImport = { picker.launch(arrayOf("*/*")) },
                )
            } else {
                GroupsTab(vm, snapshot)
            }
        }
    }

    importResult?.let { r ->
        AlertDialog(
            onDismissRequest = vm::dismissImportResult,
            title = { Text(stringResource(R.string.import_luts_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.import_luts_added, r.added))
                    if (r.errors.isNotEmpty()) {
                        Text(stringResource(R.string.import_luts_errors), modifier = Modifier.padding(top = 8.dp))
                        r.errors.forEach { Text("• $it", fontSize = 13.sp) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = vm::dismissImportResult) { Text(stringResource(R.string.dialog_close)) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LutsTab(
    vm: LutLibraryViewModel,
    snapshot: LutSnapshot,
    selectedGroup: String?,
    onGroup: (String?) -> Unit,
    importing: Boolean,
    onImport: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var renaming by remember { mutableStateOf<LutEntry?>(null) }
    var moving by remember { mutableStateOf<LutEntry?>(null) }
    var deleting by remember { mutableStateOf<LutEntry?>(null) }
    var guide by rememberSaveable { mutableStateOf(false) }
    val entries = remember(snapshot, selectedGroup, query) { EditorLogic.stripEntries(snapshot.entries, selectedGroup, query) }
    val groupName = snapshot.groups.associate { it.id to it.name }

    Column(Modifier.fillMaxSize()) {
        FlowRow(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !importing, onClick = onImport) {
                Text(stringResource(if (importing) R.string.importing_luts else R.string.btn_import_luts))
            }
            OutlinedButton(onClick = { guide = true }) { Text("Lấy LUT ở đâu?") }
        }
        if (guide) LutGuideDialog(onDismiss = { guide = false }, onPick = onImport)
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                FilterChip(selected = selectedGroup == null, onClick = { onGroup(null) }, label = { Text(stringResource(R.string.lut_all_groups)) })
            }
            items(snapshot.groups, key = { it.id }) { g ->
                FilterChip(selected = selectedGroup == g.id, onClick = { onGroup(g.id) }, label = { Text(g.name) })
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.lut_search)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        )
        if (entries.isEmpty()) {
            Text(stringResource(R.string.lut_empty), modifier = Modifier.padding(12.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(entries, key = { it.id }) { e ->
                LutRow(
                    entry = e,
                    groupName = groupName[e.groupId].orEmpty(),
                    onFavorite = { vm.setFavorite(e.id, !e.favorite) },
                    onRename = { renaming = e },
                    onMove = { moving = e },
                    onDelete = { deleting = e },
                )
                HorizontalDivider()
            }
        }
    }

    renaming?.let { e ->
        NameDialog(
            title = stringResource(R.string.rename_lut_title),
            initial = e.name,
            onDismiss = { renaming = null },
            onConfirm = { name ->
                renaming = null
                vm.rename(e.id, name)
            },
        )
    }
    moving?.let { e ->
        AlertDialog(
            onDismissRequest = { moving = null },
            title = { Text(stringResource(R.string.move_group_title, e.name)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    snapshot.groups.forEach { g ->
                        TextButton(onClick = {
                            moving = null
                            vm.move(e.id, g.id)
                        }) { Text((if (g.id == e.groupId) "✓ " else "") + g.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { moving = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
    deleting?.let { e ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(e.name) },
            text = { Text(stringResource(R.string.delete_lut_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    vm.delete(e)
                }) { Text(stringResource(R.string.menu_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
}

@Composable
private fun LutRow(
    entry: LutEntry,
    groupName: String,
    onFavorite: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onFavorite) {
            Text(if (entry.favorite) "★" else "☆", fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
        }
        Column(Modifier.weight(1f)) {
            Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(groupName, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.menu_rename)) }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text(stringResource(R.string.menu_move_group)) }, onClick = { menu = false; onMove() })
                DropdownMenuItem(text = { Text(stringResource(R.string.menu_delete)) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

@Composable
private fun GroupsTab(vm: LutLibraryViewModel, snapshot: LutSnapshot) {
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<LutGroup?>(null) }
    var deleting by remember { mutableStateOf<LutGroup?>(null) }
    val counts = snapshot.entries.groupingBy { it.groupId }.eachCount()
    val groups = snapshot.groups
    val rowHeight = 56.dp
    val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val lastIndex by rememberUpdatedState(groups.lastIndex)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Button(onClick = { creating = true }, modifier = Modifier.padding(12.dp)) { Text(stringResource(R.string.btn_new_group)) }
        Text(
            stringResource(R.string.groups_drag_hint),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
        groups.forEachIndexed { index, g ->
            key(g.id) {
                val dragging = dragId == g.id
                val currentIndex by rememberUpdatedState(index)
                Row(
                    Modifier
                        .height(rowHeight)
                        .fillMaxWidth()
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = if (dragging) dragOffset else 0f }
                        .background(if (dragging) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)
                        .pointerInput(g.id) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    dragId = g.id
                                    dragOffset = 0f
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount.y
                                },
                                onDragEnd = {
                                    val to = (currentIndex + (dragOffset / rowPx).roundToInt()).coerceIn(0, lastIndex)
                                    if (to != currentIndex) vm.moveGroup(g.id, to)
                                    dragId = null
                                    dragOffset = 0f
                                },
                                onDragCancel = {
                                    dragId = null
                                    dragOffset = 0f
                                },
                            )
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("≡  ${g.name} (${counts[g.id] ?: 0})", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { renaming = g }) { Text(stringResource(R.string.menu_rename)) }
                    if (g.id != LutLibrary.UNGROUPED_GROUP) {
                        TextButton(onClick = { deleting = g }) { Text(stringResource(R.string.menu_delete)) }
                    }
                }
            }
        }
    }

    if (creating) {
        NameDialog(
            title = stringResource(R.string.group_name_title),
            initial = "",
            onDismiss = { creating = false },
            onConfirm = { name ->
                creating = false
                vm.createGroup(name)
            },
        )
    }
    renaming?.let { g ->
        NameDialog(
            title = stringResource(R.string.rename_group_title),
            initial = g.name,
            onDismiss = { renaming = null },
            onConfirm = { name ->
                renaming = null
                vm.renameGroup(g.id, name)
            },
        )
    }
    deleting?.let { g ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            text = { Text(stringResource(R.string.delete_group_confirm, g.name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    vm.deleteGroup(g.id)
                }) { Text(stringResource(R.string.menu_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
}
