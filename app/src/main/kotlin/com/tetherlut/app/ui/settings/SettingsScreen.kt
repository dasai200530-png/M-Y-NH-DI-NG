package com.tetherlut.app.ui.settings

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.StatFs
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.tetherlut.BuildConfig
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.edit.store.Cleanup
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: TetherApp, onBack: () -> Unit, onLuts: () -> Unit) {
    val context = LocalContext.current
    val uiScope = rememberCoroutineScope()
    val gpu by app.gpuStatus.collectAsState()
    var gap by remember { mutableIntStateOf(0) }
    var freeBytes by remember { mutableLongStateOf(-1L) }
    var cleaning by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            gap = app.settings.get().sceneGapMinutes
            freeBytes = freeSpace(app)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(onClick = onLuts) { Text(stringResource(R.string.btn_lut_library)) }
            HorizontalDivider()

            if (gap > 0) {
                Text(stringResource(R.string.settings_scene_gap, gap))
                Slider(
                    value = gap.toFloat(),
                    onValueChange = { gap = it.roundToInt().coerceIn(1, 120) },
                    valueRange = 1f..120f,
                    onValueChangeFinished = {
                        val minutes = gap
                        app.log("UI: tách cảnh sau $minutes phút")
                        app.scope.launch(Dispatchers.IO) { app.settings.update { it.copy(sceneGapMinutes = minutes) } }
                    },
                )
            }
            HorizontalDivider()

            if (freeBytes >= 0) {
                Text(stringResource(R.string.settings_storage, String.format(Locale.US, "%.1f", freeBytes / 1e9)))
                if (Cleanup.isLowStorage(freeBytes)) {
                    Text(stringResource(R.string.settings_low_storage), color = MaterialTheme.colorScheme.error)
                }
            }
            Button(enabled = !cleaning, onClick = {
                cleaning = true
                app.log("UI: dọn ảnh chưa lưu")
                uiScope.launch {
                    try {
                        val n = app.repository.cleanupExpired()
                        Toast.makeText(context, context.getString(R.string.cleanup_done, n), Toast.LENGTH_LONG).show()
                    } catch (e: Exception) {
                        app.log("Dọn ảnh lỗi: $e")
                        Toast.makeText(context, R.string.action_failed, Toast.LENGTH_LONG).show()
                    }
                    freeBytes = withContext(Dispatchers.IO) { freeSpace(app) }
                    cleaning = false
                }
            }) { Text(stringResource(R.string.btn_cleanup)) }
            HorizontalDivider()

            Text(gpu ?: stringResource(R.string.gpu_checking))
            Button(onClick = {
                app.log("UI: chia sẻ log")
                val files = listOf(app.logFile, File(app.logFile.parentFile, "log.1")).filter { it.exists() }
                shareFiles(context, app, files, "text/plain", context.getString(R.string.share_log_title), R.string.share_log_failed)
            }) { Text(stringResource(R.string.btn_share_log)) }
            Text(stringResource(R.string.version, BuildConfig.VERSION_NAME, BuildConfig.GIT_SHA))
            HorizontalDivider()

            Text(stringResource(R.string.guide_title), style = MaterialTheme.typography.titleMedium)
            GuideSection(R.string.guide_sony_title, R.string.guide_sony_body)
            GuideSection(R.string.guide_canon_title, R.string.guide_canon_body)
            GuideSection(R.string.guide_nikon_title, R.string.guide_nikon_body)
            Text(stringResource(R.string.guide_untested), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun GuideSection(title: Int, body: Int) {
    Column {
        Text(stringResource(title), fontWeight = FontWeight.Bold)
        Text(stringResource(body))
    }
}

/** Dung lượng trống của bộ nhớ trong (byte); -1 nếu lỗi (đã ghi log). Gọi ngoài main thread. */
internal fun freeSpace(app: TetherApp): Long = try {
    StatFs(app.filesDir.path).availableBytes
} catch (e: Exception) {
    app.log("Không đọc được dung lượng trống: $e")
    -1L
}

/** Chia sẻ tệp qua FileProvider (log, danh sách RAW); lỗi ghi log và báo [failedMessage]. */
fun shareFiles(context: Context, app: TetherApp, files: List<File>, mime: String, title: String, failedMessage: Int) {
    try {
        require(files.isNotEmpty()) { "không có tệp" }
        val uris = ArrayList(files.map { FileProvider.getUriForFile(context, "com.tetherlut.fileprovider", it) })
        val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = mime
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first())
            else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            clipData = ClipData.newRawUri(null, uris.first()).also { clip ->
                uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (e: Exception) {
        app.log("UI: chia sẻ ${files.map { it.name }} lỗi: $e")
        Toast.makeText(context, failedMessage, Toast.LENGTH_LONG).show()
    }
}
