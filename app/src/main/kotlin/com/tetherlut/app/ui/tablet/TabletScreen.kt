package com.tetherlut.app.ui.tablet

import com.tetherlut.app.ui.common.ButtonIcon
import androidx.compose.material.icons.filled.Tablet
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.tablet.TabletService
import com.tetherlut.app.tablet.TabletServerState
import com.tetherlut.app.ui.share.QrBitmap
import com.tetherlut.edit.qr.QrEncoder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Suppress("UNUSED_PARAMETER")
fun TabletScreen(app: TetherApp, onBack: () -> Unit, vm: TabletViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    val clients by vm.clients.collectAsState()
    val selected by vm.selectedCount.collectAsState()
    val shown by vm.shownCount.collectAsState()
    val pin by vm.pin.collectAsState()
    val settings by vm.settings.collectAsState()
    val wifiPassword by vm.wifiPassword.collectAsState()
    val activeName by vm.activeName.collectAsState()
    var confirmReset by remember { mutableStateOf(false) }

    // Android 13+: xin quyền thông báo khi bật; bị từ chối vẫn bật máy chủ (dịch vụ nền vẫn chạy).
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        TabletService.start(context)
    }
    val startServer = {
        val needAsk = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needAsk) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else TabletService.start(context)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tablet_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val running = state as? TabletServerState.Running
            if (state == TabletServerState.Off) {
                Text(stringResource(R.string.tablet_off_hint))
                Button(onClick = { startServer() }, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                    ButtonIcon(Icons.Filled.Tablet)
                    Text(stringResource(R.string.tablet_start), fontSize = 20.sp)
                }
            } else {
                Text(
                    TabletUiLogic.statusLine(state, clients),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (state is TabletServerState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
                )
                Text(stringResource(R.string.tablet_showing, activeName.orEmpty(), shown))
                TabletUiLogic.selectionLine(selected)?.let { Text(it, fontWeight = FontWeight.Bold) }

                val side = (minOf(LocalConfiguration.current.screenWidthDp, LocalConfiguration.current.screenHeightDp) * 0.6f).dp
                val wifiText = TabletUiLogic.wifiQrText(settings.wifiSsid, wifiPassword)
                Text(stringResource(R.string.tablet_step1), style = MaterialTheme.typography.titleMedium)
                if (wifiText != null) {
                    QrImage(wifiText, side)
                    Text(settings.wifiSsid, modifier = Modifier.align(Alignment.CenterHorizontally))
                } else {
                    Text(stringResource(if (wifiPassword == null) R.string.tablet_step1_loading else R.string.tablet_step1_empty))
                }
                if (running != null) {
                    Text(stringResource(R.string.tablet_step2), style = MaterialTheme.typography.titleMedium)
                    QrImage(running.url, side)
                    Text(running.url, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text(stringResource(R.string.tablet_step3), style = MaterialTheme.typography.titleMedium)
                    // PIN rỗng = chưa đọc xong từ đĩa → chỗ giữ chỗ.
                    Text(
                        pin.ifEmpty { stringResource(R.string.tablet_pin_placeholder) },
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 6.sp,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                    OutlinedButton(enabled = pin.isNotEmpty(), onClick = { confirmReset = true }) {
                        ButtonIcon(Icons.Filled.Refresh)
                        Text(stringResource(R.string.tablet_reset_pin))
                    }
                    PinScreenCard()
                }
                OutlinedButton(onClick = { TabletService.stop(context) }, modifier = Modifier.fillMaxWidth()) {
                    ButtonIcon(Icons.Filled.Stop)
                    Text(stringResource(R.string.tablet_stop))
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.tablet_hide_flagged), modifier = Modifier.weight(1f))
                Switch(checked = settings.hideFlagged, onCheckedChange = vm::setHideFlagged)
            }

            WifiFields(
                savedSsid = settings.wifiSsid,
                savedPassword = wifiPassword,
                onSave = vm::saveWifi,
            )
            Spacer(Modifier.height(16.dp))
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.tablet_reset_pin_title)) },
            text = { Text(stringResource(R.string.tablet_reset_pin_msg)) },
            confirmButton = {
                TextButton(onClick = { confirmReset = false; vm.resetPin() }) {
                    Text(stringResource(R.string.tablet_reset_pin))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.tablet_cancel)) }
            },
        )
    }
}

/** Bước 4: nhắc ghim màn hình trên tablet để khách không thoát khỏi trang chọn ảnh. */
@Composable
private fun PinScreenCard() {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.PushPin, contentDescription = null)
                Text(stringResource(R.string.tablet_step4), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(stringResource(R.string.tablet_pin_android))
            Text(stringResource(R.string.tablet_pin_ipad))
            Text(stringResource(R.string.tablet_idle_note), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** QR vẽ lại chỉ khi nội dung hoặc kích thước đổi. */
@Composable
private fun QrImage(text: String, side: androidx.compose.ui.unit.Dp) {
    val sidePx = with(LocalDensity.current) { side.roundToPx() }
    val bitmap: Bitmap? = remember(text, sidePx) {
        runCatching { QrBitmap.render(QrEncoder.encode(text), sidePx) }.getOrNull()
    }
    bitmap?.let {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            // Không làm mịn: giữ các ô QR sắc nét.
            Image(it.asImageBitmap(), null, Modifier.size(side), filterQuality = FilterQuality.None)
        }
    }
}

@Composable
private fun WifiFields(savedSsid: String, savedPassword: String?, onSave: (String, String) -> Unit) {
    var ssid by remember(savedSsid) { mutableStateOf(savedSsid) }
    var password by remember(savedPassword) { mutableStateOf(savedPassword.orEmpty()) }
    var reveal by remember { mutableStateOf(false) }
    val ssidError = TabletUiLogic.ssidError(ssid)
    val passwordError = TabletUiLogic.passwordError(password)
    OutlinedTextField(
        value = ssid,
        onValueChange = { ssid = it },
        label = { Text(stringResource(R.string.tablet_wifi_name)) },
        singleLine = true,
        isError = ssidError != null,
        supportingText = ssidError?.let { { Text(it) } },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = password,
        onValueChange = { password = it },
        label = { Text(stringResource(R.string.tablet_wifi_password)) },
        singleLine = true,
        visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
        isError = passwordError != null,
        supportingText = passwordError?.let { { Text(it) } },
        trailingIcon = {
            TextButton(onClick = { reveal = !reveal }) {
                Text(stringResource(if (reveal) R.string.tablet_wifi_hide else R.string.tablet_wifi_show))
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        enabled = ssidError == null && passwordError == null && savedPassword != null,
        onClick = { onSave(ssid, password) },
    ) { Text(stringResource(R.string.tablet_wifi_save)) }
}

/** Dòng trạng thái nhỏ trên màn Buổi: chỉ hiện khi máy chủ đang chạy và đây là Buổi đang mở. */
@Composable
fun TabletStatusLine(app: TetherApp, sessionId: String) {
    val state by app.tablet.state.collectAsState()
    val clients by app.tablet.clients.collectAsState()
    val selected by app.tablet.selectedCount.collectAsState()
    val active by app.repository.activeId.collectAsState()
    if (state !is TabletServerState.Running || active != sessionId) return
    val text = listOfNotNull(TabletUiLogic.statusLine(state, clients), TabletUiLogic.selectionLine(selected))
        .joinToString(" · ")
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}
