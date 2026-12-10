package com.tetherlut.app.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.tetherlut.R
import com.tetherlut.app.usb.UsbCameraConnector
import com.tetherlut.ptp.CameraState
import java.io.File
import java.util.Locale

private val VI = Locale.forLanguageTag("vi-VN")

private fun formatMb(bytes: Int) = String.format(VI, "%.1f", bytes / 1_048_576.0)
private fun formatSeconds(ms: Long) = String.format(VI, "%.1f", ms / 1000.0)

@Composable
fun SpikeScreen(vm: SpikeViewModel) {
    val state by vm.cameraState.collectAsState()
    val received by vm.received.collectAsState()
    val problem by vm.problem.collectAsState()
    val context = LocalContext.current
    var showGuide by remember { mutableStateOf(false) }

    val connected = state is CameraState.Connecting || state is CameraState.Connected || state is CameraState.Receiving
    val view = LocalView.current
    DisposableEffect(connected) {
        view.keepScreenOn = connected
        onDispose { view.keepScreenOn = false }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val isError = state is CameraState.Error
        Text(
            text = statusText(state),
            style = if (isError) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            fontWeight = if (isError) FontWeight.Bold else FontWeight.Normal,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        if (isError) {
            Button(onClick = { vm.retry() }) { Text(stringResource(R.string.btn_retry)) }
        }
        val lastError by vm.lastError.collectAsState()
        val sticky = lastError
        if (sticky != null && state !is CameraState.Error) {
            Text(stringResource(R.string.last_error, sticky), color = MaterialTheme.colorScheme.error)
        }
        if (state is CameraState.Disconnected) {
            val p = problem
            Text(
                if (p == null || p == UsbCameraConnector.NOT_FOUND_VI) stringResource(R.string.no_camera) else p,
                color = if (p == UsbCameraConnector.PENDING_VI) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.error,
            )
        }

        val last = received.last
        if (last == null) {
            Text(stringResource(R.string.no_image_yet))
        } else {
            last.preview?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = last.fileName,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp),
                    contentScale = ContentScale.Fit,
                )
            }
            Text(
                stringResource(
                    R.string.label_name_raw,
                    last.fileName,
                    last.rawFileName ?: stringResource(R.string.raw_none),
                ),
            )
            Text(
                stringResource(
                    R.string.label_size,
                    last.width,
                    last.height,
                    formatMb(last.sizeBytes),
                    formatSeconds(last.elapsedMs),
                ),
            )
        }
        Text(stringResource(R.string.label_count, received.count))

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { shareLog(context, vm) }) { Text(stringResource(R.string.btn_export_log)) }
            Button(onClick = { showGuide = true }) { Text(stringResource(R.string.btn_guide)) }
        }
    }

    if (showGuide) GuideDialog { showGuide = false }
}

@Composable
private fun statusText(state: CameraState): String = when (state) {
    is CameraState.Disconnected -> stringResource(R.string.status_label, stringResource(R.string.status_disconnected))
    is CameraState.Connecting -> stringResource(R.string.status_label, stringResource(R.string.status_connecting, state.brand))
    is CameraState.Connected -> stringResource(R.string.status_label, stringResource(R.string.status_connected, state.brand))
    is CameraState.Receiving -> {
        val name = state.fileName
        val detail = if (state.total > 0) {
            val pct = (state.done * 100 / state.total).toInt().coerceIn(0, 100)
            if (name != null) stringResource(R.string.status_receiving_named, name, pct)
            else stringResource(R.string.status_receiving_pct, pct)
        } else {
            stringResource(R.string.status_receiving)
        }
        stringResource(R.string.status_label, detail)
    }
    is CameraState.Error -> stringResource(R.string.status_error, state.messageVi)
}

@Composable
private fun GuideDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_close)) } },
        title = { Text(stringResource(R.string.guide_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GuideSection(R.string.guide_sony_title, R.string.guide_sony_body)
                GuideSection(R.string.guide_canon_title, R.string.guide_canon_body)
                GuideSection(R.string.guide_nikon_title, R.string.guide_nikon_body)
                Text(stringResource(R.string.guide_untested), fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun GuideSection(title: Int, body: Int) {
    Column {
        Text(stringResource(title), fontWeight = FontWeight.Bold)
        Text(stringResource(body))
    }
}

private fun shareLog(context: Context, vm: SpikeViewModel) {
    vm.log("UI: xuất log")
    try {
        val files = listOf(vm.logFile, File(vm.logFile.parentFile, "log.1")).filter { it.exists() }
        val uris = ArrayList(files.map { FileProvider.getUriForFile(context, "com.tetherlut.fileprovider", it) })
        val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/plain"
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first())
            else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            clipData = ClipData.newRawUri(null, uris.first()).also { clip ->
                uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, context.getString(R.string.share_log_title))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    } catch (e: Exception) {
        vm.log("UI: xuất log lỗi: $e")
        Toast.makeText(context, R.string.share_log_failed, Toast.LENGTH_LONG).show()
    }
}
