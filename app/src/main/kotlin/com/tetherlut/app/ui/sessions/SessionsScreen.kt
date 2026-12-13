package com.tetherlut.app.ui.sessions

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.outlined.WbSunny
import com.tetherlut.app.ui.theme.UiPrefs
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.common.CameraStatusBar
import com.tetherlut.app.ui.common.PhotoThumbnail
import com.tetherlut.app.ui.settings.freeSpace
import com.tetherlut.edit.store.Cleanup
import com.tetherlut.edit.session.Session
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(app: TetherApp, onOpen: (String) -> Unit, onSettings: () -> Unit, onTablet: () -> Unit) {
    val sessions by app.repository.sessions.collectAsState()
    val uiScope = rememberCoroutineScope()
    val context = LocalContext.current
    var renaming by remember { mutableStateOf<Session?>(null) }
    var deleting by remember { mutableStateOf<Session?>(null) }
    // Spec 5.2: cảnh báo khi bộ nhớ trống dưới 2 GB (đọc StatFs ngoài main thread).
    val lowStorage by produceState(false) {
        value = withContext(Dispatchers.IO) { freeSpace(app).let { it >= 0 && Cleanup.isLowStorage(it) } }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sessions_title)) },
                actions = {
                    val sunlight by UiPrefs.sunlight.collectAsState()
                    // Chế độ ngoài nắng: bật/tắt nhanh ngay ở màn đầu.
                    IconButton(onClick = { UiPrefs.toggleSunlight(context) }) {
                        Icon(
                            if (sunlight) Icons.Filled.WbSunny else Icons.Outlined.WbSunny,
                            contentDescription = "Chế độ ngoài nắng",
                            tint = if (sunlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = onTablet) {
                        Icon(Icons.Filled.TabletAndroid, contentDescription = stringResource(R.string.tablet_title))
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings_title))
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    uiScope.launch {
                        try {
                            onOpen(app.repository.create(null).id)
                        } catch (e: Exception) {
                            app.log("Tạo buổi lỗi: $e")
                            Toast.makeText(context, R.string.action_failed, Toast.LENGTH_LONG).show()
                        }
                    }
                },
                icon = { Icon(Icons.Filled.PersonAdd, contentDescription = null) },
                text = { Text(stringResource(R.string.btn_new_session)) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            CameraStatusBar(app.camera)
            if (lowStorage) {
                Text(
                    stringResource(R.string.settings_low_storage),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (sessions.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.sessions_empty))
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(sessions, key = { it.id }) { s ->
                        SessionCard(app, s, onOpen = { onOpen(s.id) }, onRename = { renaming = s }, onDelete = { deleting = s })
                    }
                }
            }
        }
    }

    renaming?.let { s ->
        NameDialog(
            title = stringResource(R.string.rename_session_title),
            initial = s.name,
            onDismiss = { renaming = null },
            onConfirm = { name ->
                renaming = null
                app.scope.launch { app.repository.update(s.id) { it.copy(name = name) } }
            },
        )
    }
    deleting?.let { s ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            text = { Text(stringResource(R.string.delete_session_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    app.log("UI: xóa buổi ${s.id}")
                    app.scope.launch { app.repository.delete(s.id) }
                }) { Text(stringResource(R.string.menu_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionCard(app: TetherApp, s: Session, onOpen: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Card(
            Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }),
        ) {
            Row(
                Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val first = s.scenes.firstOrNull()?.photoIds?.firstOrNull()
                val thumbModifier = Modifier.size(72.dp).clip(RoundedCornerShape(8.dp))
                if (first != null) PhotoThumbnail(app.thumbnails, s, first, thumbModifier)
                else Box(thumbModifier)
                Column(Modifier.weight(1f)) {
                    Text(s.name, style = MaterialTheme.typography.titleMedium)
                    Text(DATE_FORMAT.get()!!.format(Date(s.createdAtMs)), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.session_photo_count, s.photos.size), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.menu_rename)) }, onClick = { menu = false; onRename() })
            DropdownMenuItem(text = { Text(stringResource(R.string.menu_delete)) }, onClick = { menu = false; onDelete() })
        }
    }
}

/** Hộp nhập tên (dùng chung cho đổi tên buổi, cảnh, đặt tên công thức). Tên rỗng không được xác nhận. */
@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { onConfirm(text.trim()) }) {
                Text(stringResource(R.string.dialog_ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) } },
    )
}

private val DATE_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue() = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US)
}
