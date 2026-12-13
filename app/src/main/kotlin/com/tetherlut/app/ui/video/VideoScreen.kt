package com.tetherlut.app.ui.video

import com.tetherlut.app.ui.common.ButtonIcon
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MusicOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tetherlut.edit.video.template.TemplateRules
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.common.PhotoThumbnail
import com.tetherlut.app.ui.share.ClientPickLogic
import com.tetherlut.app.video.VideoNotifLogic
import com.tetherlut.app.video.VideoState
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.VideoClip
import com.tetherlut.edit.video.MusicPlan
import com.tetherlut.edit.video.VideoDuration
import com.tetherlut.edit.video.VideoSpec
import com.tetherlut.edit.video.VideoStyle

/** Gửi video sang CapCut để làm tiếp (bản quốc tế, rồi bản Trung Quốc); không có thì cho chọn app. */
internal fun openInCapCut(context: Context, clip: VideoClip) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, Uri.parse(clip.saved.uri))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    for (pkg in listOf("com.lemon.lvoverseas", "com.lemon.lv")) {
        try {
            context.startActivity(Intent(send).setPackage(pkg))
            return
        } catch (e: ActivityNotFoundException) {
            // thử gói tiếp theo
        } catch (e: SecurityException) {
            // thử gói tiếp theo
        }
    }
    Toast.makeText(context, R.string.video_capcut_missing, Toast.LENGTH_LONG).show()
    try {
        context.startActivity(Intent.createChooser(send, context.getString(R.string.video_capcut)))
    } catch (e: Exception) {
        Toast.makeText(context, R.string.video_no_viewer, Toast.LENGTH_LONG).show()
    }
}

/** Mở video đã lưu trong thư viện bằng ứng dụng xem video của máy. */
internal fun openVideo(context: Context, clip: VideoClip) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(clip.saved.uri), "video/mp4")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.video_no_viewer, Toast.LENGTH_LONG).show()
    } catch (e: SecurityException) {
        // File trong thư viện đã bị xóa hoặc không còn quyền đọc.
        Toast.makeText(context, R.string.video_no_viewer, Toast.LENGTH_LONG).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoScreen(
    app: TetherApp,
    onBack: () -> Unit,
    onOpenQr: (sessionId: String, shareId: String) -> Unit,
    onManageTemplates: () -> Unit = {},
    vm: VideoViewModel = viewModel(),
) {
    val templates by vm.templates.collectAsState()
    val templateId by vm.templateId.collectAsState()
    var showPreview by remember { mutableStateOf(false) }
    val session by vm.session.collectAsState()
    val collageKeys by vm.collageKeys.collectAsState()
    val state by vm.state.collectAsState()
    val selection by vm.selection.collectAsState()
    val preselected by vm.preselected.collectAsState()
    val trimmed by vm.preselectTrimmed.collectAsState()
    val style by vm.style.collectAsState()
    val userLength by vm.userLengthMs.collectAsState()
    val music by vm.music.collectAsState()
    val musicStart by vm.musicStartMs.collectAsState()
    val musicLoading by vm.musicLoading.collectAsState()
    val musicError by vm.musicError.collectAsState()
    val withLogo by vm.withLogo.collectAsState()
    val logoSwitch by vm.logoSwitch.collectAsState()
    val creatingShare by vm.creatingShare.collectAsState()
    val online by vm.online.collectAsState()
    val signedIn by vm.signedIn.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    LaunchedEffect(Unit) { vm.shareCreated.collect { onOpenQr(vm.sessionId, it) } }
    // Hủy xong: không có gì để hiện, đưa về trạng thái rảnh.
    LaunchedEffect(state) { if (state is VideoState.Cancelled) vm.acknowledge() }

    val s = session
    val keys = s?.let { ClientPickLogic.pickable(it) }.orEmpty()
    val running = state is VideoState.Running
    val count = selection.count { it in keys }
    val template = templates.firstOrNull { it.id == templateId }
    val totalMs = if (template != null) {
        VideoUiLogic.templateEstimateMs(template, count)
    } else {
        userLength ?: VideoDuration.defaultMs(count, style)
    }
    val selfChecking = com.tetherlut.app.video.VideoSelfCheck.active.collectAsState().value
    val reason = VideoUiLogic.createDisabledReason(count, running, musicLoading, selfChecking, template)

    // Android 13+: xin quyền thông báo trước khi dựng; bị từ chối vẫn dựng (dịch vụ nền vẫn chạy).
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (!vm.create(keys)) Toast.makeText(context, "Đang dựng một video khác", Toast.LENGTH_SHORT).show()
    }
    // Android 9 (API 28): lưu vào Movies cần quyền ghi bộ nhớ; xin ngay khi bấm Tạo, giống nút Lưu ảnh.
    val storageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            app.log("UI: không được cấp quyền ghi bộ nhớ để lưu video")
            Toast.makeText(context, R.string.video_save_permission_denied, Toast.LENGTH_LONG).show()
        } else if (!vm.create(keys)) {
            Toast.makeText(context, "Đang dựng một video khác", Toast.LENGTH_SHORT).show()
        }
    }
    val startCreate = {
        val needAsk = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        val needStorage = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        if (needStorage) {
            storageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else if (needAsk) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!vm.create(keys)) {
            Toast.makeText(context, "Đang dựng một video khác", Toast.LENGTH_SHORT).show()
        }
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.pickMusic(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.video_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        if (s == null || keys.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.video_empty))
            }
            return@Scaffold
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(96.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (preselected > 0) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        stringResource(R.string.video_preselected, preselected) +
                            if (trimmed) "\n" + stringResource(R.string.video_preselected_trimmed) else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            items(keys, key = { it }) { key ->
                val order = selection.indexOf(key) + 1
                VideoPickCell(
                    app = app,
                    session = s,
                    itemKey = key,
                    collageKey = if (key.startsWith("c:")) collageKeys[key.substring(2)] else null,
                    order = order,
                    onClick = { vm.toggle(key) },
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.vt_title),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onManageTemplates, enabled = !running) {
                            ButtonIcon(Icons.Filled.Dashboard)
                            Text(stringResource(R.string.vt_manage))
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = template == null,
                            onClick = { vm.setTemplate(null) },
                            label = { Text(stringResource(R.string.vt_auto)) },
                        )
                        templates.forEach { t ->
                            FilterChip(selected = t.id == templateId, onClick = { vm.setTemplate(t.id) }, label = { Text(t.name) })
                        }
                    }
                    if (template == null) {
                        Text(stringResource(R.string.video_style_title), style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VideoStyle.entries.forEach { st ->
                                FilterChip(selected = st == style, onClick = { vm.setStyle(st) }, label = { Text(st.labelVi) })
                            }
                        }
                        Text(stringResource(R.string.video_length, totalMs / 1000), style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = totalMs / 1000f,
                            onValueChange = { vm.setLengthSeconds(it) },
                            valueRange = (VideoSpec.MIN_MS / 1000f)..(VideoSpec.MAX_MS / 1000f),
                            steps = (VideoSpec.MAX_MS - VideoSpec.MIN_MS) / 1000 - 1,
                        )
                    } else {
                        val plan = TemplateRules.plan(template, count)
                        Text(
                            stringResource(
                                R.string.vt_info, template.slots.size, plan.photoMs / 1000, template.transition.labelVi,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (template.intro != null || template.outro != null) {
                            Text(stringResource(R.string.vt_has_clips), style = MaterialTheme.typography.bodySmall)
                        }
                        plan.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        OutlinedButton(onClick = { showPreview = true }, enabled = plan.slots.isNotEmpty()) {
                            ButtonIcon(Icons.Filled.Visibility)
                            Text(stringResource(R.string.vt_preview))
                        }
                        if (template.music != null && music == null) {
                            Text(
                                stringResource(R.string.vt_template_music, template.musicName ?: template.music.orEmpty()),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    MusicSection(
                        music = music,
                        musicStartMs = musicStart,
                        totalMs = totalMs,
                        loading = musicLoading,
                        locked = running,
                        error = musicError,
                        onPick = { musicPicker.launch("audio/*") },
                        onNone = vm::clearMusic,
                        onStart = vm::setMusicStartMs,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.video_logo_switch), style = MaterialTheme.typography.titleSmall)
                            if (!logoSwitch.first) {
                                Text(stringResource(R.string.video_logo_missing), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Switch(
                            checked = withLogo && logoSwitch.first,
                            onCheckedChange = vm::setWithLogo,
                            enabled = logoSwitch.first,
                        )
                    }
                    StatusSection(
                        state = state,
                        sessionId = vm.sessionId,
                        creatingShare = creatingShare,
                        qrReason = ClientPickLogic.createDisabledReason(online, signedIn, 1),
                        onCancel = vm::cancel,
                        onView = { clip -> openVideo(context, clip) },
                        onQr = { clip -> vm.createShare(clip.id) },
                        onAck = vm::acknowledge,
                        onCapCut = { clip -> openInCapCut(context, clip) },
                    )
                    reason?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Button(onClick = startCreate, enabled = reason == null, modifier = Modifier.fillMaxWidth()) {
                        ButtonIcon(Icons.Filled.Movie)
                        Text(stringResource(R.string.video_create, count))
                    }
                }
            }
        }
    }
    val pt = template
    if (showPreview && pt != null && s != null) {
        TemplatePreviewDialog(
            app = app,
            session = s,
            keys = selection.filter { it in keys },
            collageKeys = collageKeys,
            template = pt,
            onDismiss = { showPreview = false },
        )
    }
}

@Composable
private fun MusicSection(
    music: MusicUi?,
    musicStartMs: Long,
    totalMs: Int,
    loading: Boolean,
    locked: Boolean,
    error: String?,
    onPick: () -> Unit,
    onNone: () -> Unit,
    onStart: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.video_music_title), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPick, enabled = !loading && !locked) {
                ButtonIcon(Icons.Filled.MusicNote)
                Text(stringResource(R.string.video_music_pick))
            }
            TextButton(onClick = onNone, enabled = music != null && !loading && !locked) {
                ButtonIcon(Icons.Filled.MusicOff)
                Text(stringResource(R.string.video_music_none))
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (music != null) {
            Text(
                stringResource(R.string.video_music_file, music.displayName, VideoUiLogic.timeLabel(music.durationMs)),
                style = MaterialTheme.typography.bodyMedium,
            )
            val max = VideoUiLogic.maxMusicStartMs(music.durationMs)
            if (max > 0) {
                Text(
                    stringResource(R.string.video_music_start, VideoUiLogic.timeLabel(musicStartMs)),
                    style = MaterialTheme.typography.bodySmall,
                )
                Slider(
                    value = musicStartMs.coerceIn(0, max).toFloat(),
                    onValueChange = { onStart(it.toLong() / 1000 * 1000) },
                    valueRange = 0f..max.toFloat(),
                )
            }
            val plan = MusicPlan.of(music.durationMs * 1000, musicStartMs * 1000, totalMs * 1000L)
            if (plan.shorterThanVideo) {
                Text(stringResource(R.string.video_music_short), style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(stringResource(R.string.video_music_copyright), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun StatusSection(
    state: VideoState,
    sessionId: String,
    creatingShare: Boolean,
    qrReason: String?,
    onCancel: () -> Unit,
    onView: (VideoClip) -> Unit,
    onQr: (VideoClip) -> Unit,
    onAck: () -> Unit,
    onCapCut: (VideoClip) -> Unit,
) {
    when (state) {
        is VideoState.Running -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LinearProgressIndicator(
                progress = { VideoNotifLogic.percent(state.progress) / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(VideoNotifLogic.text(state.progress), modifier = Modifier.weight(1f))
                TextButton(onClick = onCancel) { Text(stringResource(R.string.video_cancel)) }
            }
        }
        is VideoState.Done -> if (state.sessionId == sessionId) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.video_done_msg), fontWeight = FontWeight.Bold)
                if (state.skipped > 0) Text(stringResource(R.string.video_skipped, state.skipped))
                qrReason?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onView(state.clip) }) {
                        ButtonIcon(Icons.Filled.PlayArrow)
                        Text(stringResource(R.string.video_view))
                    }
                    OutlinedButton(onClick = { onQr(state.clip) }, enabled = qrReason == null && !creatingShare) {
                        ButtonIcon(Icons.Filled.QrCode2)
                        Text(stringResource(R.string.video_qr))
                    }
                    TextButton(onClick = onAck) { Text(stringResource(R.string.video_finish)) }
                }
                OutlinedButton(onClick = { onCapCut(state.clip) }) {
                    ButtonIcon(Icons.Filled.Share)
                    Text(stringResource(R.string.video_capcut))
                }
            }
        }
        is VideoState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(state.messageVi, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onAck) { Text(stringResource(R.string.video_close)) }
        }
        else -> Unit
    }
}

@Composable
private fun VideoPickCell(
    app: TetherApp,
    session: Session,
    itemKey: String,
    collageKey: String?,
    order: Int,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
    ) {
        if (itemKey.startsWith("p:")) {
            PhotoThumbnail(app.thumbnails, session, itemKey.substring(2), Modifier.fillMaxSize())
        } else {
            val collage = session.collages.firstOrNull { it.id == itemKey.substring(2) }
            val thumb by produceState<Bitmap?>(null, itemKey, collageKey) {
                value = if (collage != null && collageKey != null) app.collageThumbnails.forCollage(session, collage, collageKey) else null
            }
            thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        if (order > 0) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
            Box(
                Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("$order", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
