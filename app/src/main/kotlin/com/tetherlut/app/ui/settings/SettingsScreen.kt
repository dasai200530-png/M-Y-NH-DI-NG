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
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BrandingWatermark
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import com.tetherlut.edit.logo.ExportCrop
import com.tetherlut.app.ui.common.IconLabelButton
import com.tetherlut.app.ui.theme.UiPrefs
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.tetherlut.app.logo.LogoPainter
import com.tetherlut.app.video.VideoSelfCheck
import com.tetherlut.app.video.VideoState
import com.tetherlut.edit.ai.AiConfig
import com.tetherlut.edit.ai.UsageCounter
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.tetherlut.edit.logo.LogoPosition
import com.tetherlut.edit.store.Cleanup
import com.tetherlut.edit.store.LogoSettings
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: TetherApp, onBack: () -> Unit, onLuts: () -> Unit, onTemplates: () -> Unit) {
    val context = LocalContext.current
    val uiScope = rememberCoroutineScope()
    val gpu by app.gpuStatus.collectAsState()
    var gap by remember { mutableIntStateOf(0) }
    var freeBytes by remember { mutableLongStateOf(-1L) }
    var cleaning by remember { mutableStateOf(false) }
    var videoChecking by remember { mutableStateOf(false) }
    var videoCheckResult by remember { mutableStateOf<String?>(null) }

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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsGroup(SettingsGroupId.DISPLAY, Icons.Filled.WbSunny, initiallyOpen = true) {
                // Chế độ ngoài nắng: tương phản cao, chữ và icon to hơn.
                val sunlight by UiPrefs.sunlight.collectAsState()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Chế độ ngoài nắng", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Tương phản cao, chữ và icon to hơn để nhìn rõ khi trời nắng gắt",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = sunlight, onCheckedChange = { UiPrefs.setSunlight(context, it) })
                }
            }

            SettingsGroup(SettingsGroupId.CAMERA, Icons.Filled.PhotoCamera) {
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
                Text(stringResource(R.string.guide_title), fontWeight = FontWeight.Bold)
                GuideSection(R.string.guide_sony_title, R.string.guide_sony_body)
                GuideSection(R.string.guide_canon_title, R.string.guide_canon_body)
                GuideSection(R.string.guide_nikon_title, R.string.guide_nikon_body)
                Text(stringResource(R.string.guide_untested), fontWeight = FontWeight.Bold)
            }

            SettingsGroup(SettingsGroupId.COLOR, Icons.Filled.Palette) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    IconLabelButton(icon = Icons.Filled.Palette, label = "Màu (LUT)", onClick = onLuts)
                    IconLabelButton(icon = Icons.Filled.Dashboard, label = "Mẫu ghép", onClick = onTemplates)
                }
            }

            SettingsGroup(SettingsGroupId.SEND, Icons.Filled.CloudUpload) {
                DriveSection(app)
            }

            SettingsGroup(SettingsGroupId.LOGO, Icons.Filled.BrandingWatermark) {
                LogoSection(app)
            }

            SettingsGroup(SettingsGroupId.AI, Icons.Filled.AutoAwesome) {
                AiSection(app)
            }

            SettingsGroup(SettingsGroupId.STORAGE, Icons.Filled.Storage) {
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
            }

            SettingsGroup(SettingsGroupId.LOG, Icons.Filled.BugReport) {
                Button(onClick = {
                    app.log("UI: chia sẻ log")
                    val files = listOf(app.logFile, File(app.logFile.parentFile, "log.1")).filter { it.exists() }
                    shareFiles(context, app, files, "text/plain", context.getString(R.string.share_log_title), R.string.share_log_failed)
                }) { Text(stringResource(R.string.btn_share_log)) }
                Text(gpu ?: stringResource(R.string.gpu_checking))
                val videoJobRunning = app.video.state.collectAsState().value is VideoState.Running
                OutlinedButton(enabled = !videoChecking && !videoJobRunning, onClick = {
                    videoChecking = true
                    VideoSelfCheck.active.value = true
                    videoCheckResult = context.getString(R.string.video_check_running)
                    app.log("UI: kiểm tra dựng video")
                    uiScope.launch {
                        val result = try {
                            withContext(Dispatchers.IO) { VideoSelfCheck.run(app.cacheDir, app::log) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            app.log("Kiểm tra dựng video lỗi: ${e.javaClass.simpleName}")
                            "Dựng video lỗi: ${e.javaClass.simpleName}"
                        }
                        app.log(result)
                        videoCheckResult = result
                        videoChecking = false
                    }.invokeOnCompletion {
                        // Chạy cả khi scope bị hủy trước lúc thân coroutine kịp bắt đầu (khi đó finally không chạy),
                        // để cờ không kẹt và "Tạo video" không bị khóa tới khi khởi động lại app.
                        VideoSelfCheck.active.value = false
                    }
                }) { Text(stringResource(R.string.btn_video_check)) }
                if (videoJobRunning) Text(stringResource(R.string.video_check_busy))
                videoCheckResult?.let { Text(it) }
            }

            Text(
                stringResource(R.string.version, BuildConfig.VERSION_NAME, BuildConfig.GIT_SHA),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/**
 * Mục "AI (Gemini)". Khóa gõ vào chỉ giữ trong `remember` (không `rememberSaveable`), xóa ngay sau khi lưu;
 * trạng thái chỉ hiện 4 ký tự cuối.
 */
@Composable
private fun AiSection(app: TetherApp) {
    var keyInput by remember { mutableStateOf("") }
    var last4 by remember { mutableStateOf<String?>(null) }
    var keyError by remember { mutableStateOf(false) }
    var keyInvalid by remember { mutableStateOf(false) }
    var suggestModel by remember { mutableStateOf("") }
    var imageModel by remember { mutableStateOf("") }
    var limitText by remember { mutableStateOf("") }
    val usage by app.aiStore.usage.collectAsState()
    val config = remember { app.aiStore.config() }
    var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var testing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { last4 = app.secretStore.read()?.takeLast(4) }
        suggestModel = config.suggestModel
        imageModel = config.imageModel
        limitText = config.monthlyLimit.toString()
    }

    Text(
        last4?.let { stringResource(R.string.ai_key_present, it) } ?: stringResource(R.string.ai_key_absent),
    )
    OutlinedTextField(
        value = keyInput,
        onValueChange = { keyInput = it; keyError = false; keyInvalid = false },
        label = { Text(stringResource(R.string.ai_key_label)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
    if (keyInvalid) Text(stringResource(R.string.ai_key_invalid), color = MaterialTheme.colorScheme.error)
    if (keyError) Text(stringResource(R.string.ai_key_save_failed), color = MaterialTheme.colorScheme.error)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = keyInput.isNotBlank(), onClick = {
            val key = com.tetherlut.edit.ai.ApiKeyFormat.normalize(keyInput)
            if (key == null) {
                keyInvalid = true
                return@Button
            }
            keyInput = ""
            app.log("UI: lưu khóa AI")
            app.scope.launch(Dispatchers.IO) {
                try {
                    app.secretStore.write(key)
                    last4 = key.takeLast(4)
                    keyError = false
                } catch (e: Exception) {
                    app.log("Lưu khóa AI lỗi: ${e.javaClass.simpleName}")
                    keyError = true
                }
            }
        }) { Text(stringResource(R.string.ai_key_save)) }
        Button(enabled = last4 != null, onClick = {
            app.log("UI: xóa khóa AI")
            app.scope.launch(Dispatchers.IO) {
                app.secretStore.clear()
                last4 = null
            }
        }) { Text(stringResource(R.string.ai_key_clear)) }
    }
    fun test(name: String, call: suspend () -> String) {
        app.log("UI: thử $name")
        testing = true
        testResult = null
        app.scope.launch {
            testResult = try {
                if (!app.network.online.value) throw com.tetherlut.edit.ai.GeminiError.Network()
                true to call()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: com.tetherlut.edit.ai.GeminiError) {
                app.log("Thử $name lỗi: ${e.javaClass.simpleName}")
                false to e.messageVi
            } catch (e: Exception) {
                app.log("Thử $name lỗi: ${e.javaClass.simpleName}")
                false to "Không thử được"
            } finally {
                testing = false
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = last4 != null && !testing, onClick = {
            val model = AiConfig(suggestModel, imageModel).sanitized().suggestModel
            test("gợi ý màu") {
                app.gemini.ping(model)
                "Gợi ý màu dùng được ($model)"
            }
        }) { Text(if (testing) "Đang thử…" else "Thử gợi ý màu") }
        Button(enabled = last4 != null && !testing, onClick = {
            val model = AiConfig(suggestModel, imageModel).sanitized().imageModel
            test("sửa ảnh") {
                val (image, mask) = withContext(Dispatchers.Default) { AiTestImage.make() }
                app.gemini.editImage(model, "Return this image unchanged.", image, "image/png", mask)
                "AI sửa ảnh dùng được ($model)"
            }
        }) { Text("Thử sửa ảnh") }
    }
    Text("Mỗi lần thử tính một lượt gọi; thử sửa ảnh có thể tốn phí.", style = MaterialTheme.typography.bodySmall)
    testResult?.let { (ok, msg) ->
        Text(msg, color = if (ok) androidx.compose.ui.graphics.Color(0xFF66BB6A) else MaterialTheme.colorScheme.error)
    }

    OutlinedTextField(
        value = suggestModel,
        onValueChange = { suggestModel = it },
        label = { Text(stringResource(R.string.ai_model_suggest)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = imageModel,
        onValueChange = { imageModel = it },
        label = { Text(stringResource(R.string.ai_model_image)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = limitText,
        onValueChange = { limitText = it.filter(Char::isDigit).take(6) },
        label = { Text(stringResource(R.string.ai_monthly_limit)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = {
        app.log("UI: lưu cài đặt AI")
        val limit = limitText.toIntOrNull() ?: AiConfig().monthlyLimit
        val saved = AiConfig(suggestModel, imageModel, limit).sanitized()
        app.scope.launch(Dispatchers.IO) { app.aiStore.setConfig(saved) }
        suggestModel = saved.suggestModel
        imageModel = saved.imageModel
        limitText = saved.monthlyLimit.toString()
    }) { Text(stringResource(R.string.ai_save_config)) }

    val view = UsageCounter.view(usage, app.today())
    Text(stringResource(R.string.ai_usage, view.dayCount, view.monthCount, limitText.toIntOrNull() ?: config.monthlyLimit))
    Text(stringResource(R.string.ai_setup_title), style = MaterialTheme.typography.titleSmall)
    SetupSteps(geminiSteps())
    Text(stringResource(R.string.ai_note), style = MaterialTheme.typography.bodySmall)
}

/** Mục "Logo / chữ ký":chọn PNG, xem thử trên ảnh mẫu xám 3:2, vị trí, kích thước, độ đậm, lề, công tắc. */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun LogoSection(app: TetherApp) {
    val context = LocalContext.current
    val uiScope = rememberCoroutineScope()
    var logo by remember { mutableStateOf(LogoSettings()) }
    var logoBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { logo = app.settings.get().logo } }
    LaunchedEffect(logo.fileHash) { logoBitmap = withContext(Dispatchers.IO) { app.logos.load() } }

    fun persist(change: (LogoSettings) -> LogoSettings) {
        val next = change(logo)
        logo = next
        app.scope.launch(Dispatchers.IO) {
            app.settings.update { it.copy(logo = change(it.logo)) }
            app.logoRevision.value++
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        app.log("UI: chọn logo")
        uiScope.launch {
            try {
                app.logos.import(uri)
                logo = app.settings.get().logo
                app.logoRevision.value++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Cả OutOfMemoryError: giải mã logo lớn có thể hết bộ nhớ, báo lỗi chứ không để app sập.
                app.log("Nhập logo lỗi: $e")
                Toast.makeText(context, R.string.logo_import_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    val preview = remember(logoBitmap, logo) {
        Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(0xFF808080.toInt())
            logoBitmap?.let { LogoPainter.draw(bmp, it, logo) }
        }.asImageBitmap()
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { picker.launch("image/png") }) { Text(stringResource(R.string.logo_pick)) }
        Button(enabled = logo.fileHash != null, onClick = {
            app.log("UI: xóa logo")
            uiScope.launch {
                withContext(Dispatchers.IO) { app.logos.remove() }
                logo = app.settings.get().logo
                app.logoRevision.value++
            }
        }) { Text(stringResource(R.string.logo_remove)) }
    }
    Image(preview, contentDescription = null, modifier = Modifier.fillMaxWidth().aspectRatio(1.5f))

    Text(stringResource(R.string.logo_position))
    for (row in 0 until 3) {
        Row {
            for (col in 0 until 3) {
                val pos = LogoPosition.entries[row * 3 + col]
                RadioButton(selected = logo.position == pos, onClick = { persist { it.copy(position = pos) } })
            }
        }
    }
    Text("Khung cắt khi lưu")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ExportCrop.entries.forEach { crop ->
            FilterChip(
                selected = logo.crop == crop,
                onClick = { persist { it.copy(crop = crop) } },
                label = { Text(crop.labelVi) },
            )
        }
    }
    LogoSlider(R.string.logo_size, logo.sizePct, 5..50) { v -> persist { it.copy(sizePct = v) } }
    LogoSlider(R.string.logo_opacity, logo.opacityPct, 10..100) { v -> persist { it.copy(opacityPct = v) } }
    LogoSlider(R.string.logo_margin, logo.marginPct, 0..15) { v -> persist { it.copy(marginPct = v) } }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = logo.onSave, onCheckedChange = { v -> persist { it.copy(onSave = v) } })
        Text(stringResource(R.string.logo_on_save), Modifier.padding(start = 8.dp))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = logo.onClient, onCheckedChange = { v -> persist { it.copy(onClient = v) } })
        Text(stringResource(R.string.logo_on_client), Modifier.padding(start = 8.dp))
    }
}

/** Thanh kéo nguyên: đổi giá trị hiện ngay, chỉ ghi cài đặt khi thả tay. */
@Composable
private fun LogoSlider(label: Int, value: Int, range: IntRange, onDone: (Int) -> Unit) {
    var live by remember(value) { mutableIntStateOf(value) }
    Text(stringResource(label, live))
    Slider(
        value = live.toFloat(),
        onValueChange = { live = it.roundToInt().coerceIn(range.first, range.last) },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        onValueChangeFinished = { onDone(live) },
    )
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
