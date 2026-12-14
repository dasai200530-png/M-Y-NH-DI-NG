package com.tetherlut.app.ui.editor

import com.tetherlut.app.ui.common.ButtonIcon
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Crop
import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tetherlut.R
import com.tetherlut.app.beauty.InpaintMask
import com.tetherlut.app.TetherApp
import com.tetherlut.app.beauty.AnalysisStatus
import com.tetherlut.app.render.PreviewRenderer
import com.tetherlut.app.render.RenderInput
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.RestoreDot
import com.tetherlut.edit.beauty.BeautyPlanner
import com.tetherlut.edit.crop.CropAspect
import com.tetherlut.edit.crop.CropMath
import com.tetherlut.edit.crop.PhotoCrop
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import java.time.LocalDateTime
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs

private const val HOLD_MS = 150L

/** Tab Cắt (chỉ khi sửa một ảnh), sau năm tab Màu, Chỉnh, Làm đẹp, Hiệu ứng, AI. */
private const val CROP_TAB = 5
private const val ADJUST_TAB = 1

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(app: TetherApp, onBack: () -> Unit, onOpenLuts: () -> Unit, vm: EditorViewModel = viewModel()) {
    val session by vm.session.collectAsState()
    val photoId by vm.photoId.collectAsState()
    val params by vm.params.collectAsState()
    val preview by vm.preview.collectAsState()
    val previewState by vm.previewState.collectAsState()
    val previewError by vm.previewError.collectAsState()
    val saving by vm.saving.collectAsState()
    val faceScan by vm.faceScan.collectAsState()
    val face by vm.face.collectAsState()
    val person by vm.person.collectAsState()
    val inpainting by vm.inpaintProgress.collectAsState()
    val aiState by vm.ai.collectAsState()
    val tools = remember { ToolState() }
    val analysisStatus by app.analysis.status.collectAsState()
    val detecting by vm.savingDetect.collectAsState()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val cropping = tab == CROP_TAB && vm.target == EditTarget.PHOTO
    // Tab Chỉnh, chế độ "Theo vùng": vùng đang chọn là của từng ảnh.
    var localMode by rememberSaveable { mutableStateOf(false) }
    var localSelected by rememberSaveable(photoId) { mutableStateOf<Int?>(null) }
    val localEditing = tab == ADJUST_TAB && localMode && vm.target == EditTarget.PHOTO
    // Khung cắt đang kéo (chưa ghi): theo ảnh đang sửa, về đúng khung đã lưu khi đổi ảnh hoặc hoàn tác.
    var cropDraft by remember(photoId, params?.crop) { mutableStateOf(params?.crop ?: PhotoCrop()) }
    var cropAspect by remember(photoId) { mutableStateOf(CropAspect.FREE) }

    // Chạy lại mỗi lần quay về màn này (vd. từ Thư viện LUT).
    LaunchedEffect(Unit) { vm.refreshLuts() }
    LaunchedEffect(Unit) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.aiMessages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) { vm.patchAdded.collect { tools.pendingPatchId = it } }
    // Đổi ảnh: công cụ và vạch điểm chân của ảnh cũ không còn nghĩa.
    LaunchedEffect(photoId) {
        tools.exit()
        tools.legEditing = false
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            vm.save()
        } else {
            app.log("UI: không được cấp quyền ghi bộ nhớ để lưu ảnh")
            Toast.makeText(context, R.string.save_permission_denied, Toast.LENGTH_LONG).show()
        }
    }
    val onSave = {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            vm.save()
        }
    }

    val s = session
    val p = params
    val ready = s != null && p != null
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    val title = if (ready) runCatching { EditorLogic.title(s!!, vm.target, photoId) }.getOrDefault("") else ""
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    val history = s?.photos?.get(photoId)?.history
                    if (vm.target == EditTarget.PHOTO && ready && history != null) {
                        IconButton(enabled = history.canUndo, onClick = vm::undo) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Hoàn tác")
                        }
                        IconButton(enabled = history.canRedo, onClick = vm::redo) {
                            Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Làm lại")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
                if (supportsGles3(context)) {
                    PreviewSurface(
                        app, preview, previewState, faceScan, face, tools,
                        legStart = p?.legStart,
                        busy = inpainting != null || aiState.running == AiRun.FILL,
                        onSwipe = vm::go,
                        onPush = vm::addPush,
                        onRestore = vm::addRestores,
                        onHeal = vm::startInpaint,
                        onLegStart = vm::setLegStart,
                    )
                } else {
                    CenterMessage(stringResource(R.string.preview_gles3_missing))
                }
                val localImage = preview?.takeIf { it.photoId == photoId }?.full
                if (localEditing && localImage != null && p != null && tools.tool == null) {
                    LocalOverlay(
                        localImage.width, localImage.height, tools.zoom, tools.panX, tools.panY,
                        p.locals, localSelected,
                        onSelect = { localSelected = it },
                        onDrag = vm::dragLocal,
                        onCommit = vm::commitLocal,
                    )
                }
                val cropImage = preview?.takeIf { it.photoId == photoId }?.full
                if (cropping && cropImage != null) {
                    CropOverlay(
                        cropImage, cropDraft, cropAspect.ratioFor(cropImage.width, cropImage.height),
                        onChange = { cropDraft = it },
                        onDone = { vm.setCrop(cropDraft) },
                    )
                } else if (p?.activeCrop != null) {
                    // Xem trước chỉnh màu luôn hiện cả ảnh; nhắc là ảnh lưu ra sẽ theo khung đã cắt.
                    Text(
                        stringResource(R.string.crop_badge),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.small)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                val message = previewError ?: if (s != null && p == null) stringResource(R.string.photo_missing) else null
                message?.let { CenterMessage(it) }
            }
            if (s == null || p == null) return@Column
            if (vm.target == EditTarget.PHOTO) ComboBar(vm, s)
            TabRow(selectedTabIndex = tab) {
                val tabs = listOf(
                    Icons.Filled.Palette to R.string.tab_color,
                    Icons.Filled.Tune to R.string.tab_adjust,
                    Icons.Filled.Face to R.string.tab_beauty,
                    Icons.Filled.AutoFixHigh to R.string.tab_effects,
                    Icons.Filled.AutoAwesome to R.string.tab_ai,
                ) + if (vm.target == EditTarget.PHOTO) listOf(Icons.Filled.Crop to R.string.tab_crop) else emptyList()
                tabs.forEachIndexed { i, (icon, label) ->
                    Tab(
                        selected = tab == i,
                        onClick = {
                            if (i == CROP_TAB) tools.exit()
                            tab = i
                        },
                        icon = { Icon(icon, contentDescription = null) },
                        text = { Text(stringResource(label), maxLines = 1, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
            when (tab) {
                4 -> AiPanel(vm, tools, preview?.takeIf { it.photoId == photoId })
                0 -> ColorTab(vm, s, photoId, p, preview, onOpenLuts)
                2 -> BeautyPanel(vm, s, photoId, p, faceScan, face, person, tools, preview?.takeIf { it.photoId == photoId })
                3 -> EffectsPanel(vm, s, photoId, p)
                CROP_TAB -> CropPanel(
                    cropDraft, cropAspect,
                    onAspect = { a ->
                        cropAspect = a
                        val img = preview?.takeIf { it.photoId == photoId }?.full
                        if (img != null) {
                            cropDraft = CropMath.withAspect(cropDraft, a.ratioFor(img.width, img.height), img.width, img.height)
                            vm.setCrop(cropDraft)
                        }
                    },
                    onAngle = { cropDraft = CropMath.withAngle(cropDraft, it) },
                    onAngleDone = { vm.setCrop(cropDraft) },
                    onReset = {
                        cropAspect = CropAspect.FREE
                        cropDraft = PhotoCrop()
                        vm.setCrop(cropDraft)
                    },
                )
                else -> Column {
                    if (vm.target == EditTarget.PHOTO) LocalModeRow(localMode) { localMode = it }
                    if (localEditing) {
                        val img = preview?.takeIf { it.photoId == photoId }?.full
                        val aspect = if (img != null && img.height > 0) img.width.toFloat() / img.height else 1.5f
                        LocalPanel(vm, p.locals, localSelected, aspect, onSelect = { localSelected = it })
                    } else {
                        AdjustTab(vm, s, photoId, p)
                    }
                }
            }
            if (vm.target == EditTarget.PHOTO) {
                val photo = s.photos[photoId]
                val isSaving = photoId in saving
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = photo != null && EditorLogic.hasSceneEdit(photo),
                        onClick = vm::applyToScene,
                        modifier = Modifier.weight(1f),
                    ) {
                        ButtonIcon(Icons.Filled.DoneAll)
                        Text(stringResource(R.string.btn_apply_scene), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(enabled = !isSaving, onClick = onSave, modifier = Modifier.weight(1f)) {
                        ButtonIcon(Icons.Filled.Save)
                        val label = when {
                            !isSaving -> R.string.btn_save
                            photoId in detecting && analysisStatus[photoId] == AnalysisStatus.RUNNING -> R.string.face_detecting
                            else -> R.string.saving
                        }
                        Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorTab(vm: EditorViewModel, s: Session, photoId: String, p: EditParams, preview: PreviewImage?, onOpenLuts: () -> Unit) {
    val luts by vm.luts.collectAsState()
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val snapshot = luts
    val groups = snapshot?.groups.orEmpty()
    val selectedGroup = group?.takeIf { id -> groups.any { it.id == id } }
    val entries = remember(snapshot, selectedGroup, query) {
        EditorLogic.stripEntries(snapshot?.entries.orEmpty(), selectedGroup, query)
    }
    val overridden = runCatching { EditorLogic.layerOf(s, vm.target, photoId).lutId != null }.getOrDefault(false)
    val inheritedEntry = runCatching { EditorLogic.inheritedLutId(s, vm.target, photoId) }.getOrNull()
        ?.let { id -> snapshot?.entries?.firstOrNull { it.id == id } }
    Column(Modifier.padding(top = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val missing = snapshot != null && EditorLogic.lutStatus(p) { vm.lutEntry(it) } == LutStatus.Missing
            Text(
                if (missing) stringResource(R.string.lut_deleted) else "",
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpenLuts) {
                ButtonIcon(Icons.Filled.Palette)
                Text(stringResource(R.string.btn_lut_library))
            }
        }
        ColorMatchButton(vm)
        LutStrip(
            groups = groups,
            entries = entries,
            selectedGroup = selectedGroup,
            onGroup = { group = it },
            query = query,
            onQuery = { query = it },
            currentLutId = p.lutId,
            lutOverridden = overridden,
            inheritedEntry = inheritedEntry,
            image = preview?.takeIf { it.photoId == photoId },
            thumb = vm::lutThumb,
            onPick = vm::setLut,
        )
        SliderFor(vm, s, photoId, p, Adjust.LUT_STRENGTH)
    }
}

/** Nút "Bắt chước màu từ ảnh mẫu": chọn ảnh bằng Photo Picker, hỏi tên LUT, rồi chạy nền (vòng quay khi đang chạy). */
@Composable
private fun ColorMatchButton(vm: EditorViewModel) {
    val running by vm.colorMatching.collectAsState()
    var picked by remember { mutableStateOf<Uri?>(null) }
    var name by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            name = ColorMatchFlow.defaultNameAt(LocalDateTime.now())
            picked = uri
        }
    }
    OutlinedButton(
        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        enabled = !running,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) {
        if (running) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        if (!running) ButtonIcon(Icons.Filled.Colorize)
        Text(stringResource(R.string.btn_color_match))
    }
    picked?.let { uri ->
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text(stringResource(R.string.color_match_name_title)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.color_match_name_label)) },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    picked = null
                    vm.matchColor(uri, name)
                }) { Text(stringResource(R.string.color_match_create)) }
            },
            dismissButton = { TextButton(onClick = { picked = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
}

@Composable
internal fun SliderFor(
    vm: EditorViewModel,
    s: Session,
    photoId: String,
    p: EditParams,
    a: Adjust,
    labelExtra: (@Composable () -> Unit)? = null,
) {
    AdjustSlider(
        labelExtra = labelExtra,
        adjust = a,
        value = p[a],
        overridden = runCatching { EditorLogic.isOverridden(s, vm.target, photoId, a) }.getOrDefault(false),
        onChange = { vm.drag(a, it) },
        onChangeFinished = vm::commitDrag,
        onPress = vm::sliderPressed,
        onTap = vm::sliderTapped,
        onReset = { vm.reset(a) },
    )
}

@Composable
private fun CenterMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, textAlign = TextAlign.Center)
    }
}

/**
 * GLSurfaceView (GLES 3, RENDERMODE_WHEN_DIRTY) với [PreviewRenderer]. Giữ ngón tay = ảnh gốc, vuốt ngang =
 * ảnh trước/sau. Lỗi GPU được ghi log và hiện thông báo thay vì làm sập app.
 */
@Composable
private fun PreviewSurface(
    app: TetherApp,
    image: PreviewImage?,
    state: PreviewState?,
    scan: FaceScan?,
    face: Int?,
    tools: ToolState,
    legStart: Float?,
    busy: Boolean,
    onSwipe: (Int) -> Unit,
    onPush: (PushStroke) -> Unit,
    onRestore: (List<RestoreDot>) -> Unit,
    onHeal: (InpaintMask) -> Unit,
    onLegStart: (Float?) -> Unit,
) {
    val context = LocalContext.current
    var glError by remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    val (view, renderer) = remember {
        val v = GLSurfaceView(context)
        v.setEGLContextClientVersion(3)
        val r = PreviewRenderer(
            v::requestRender,
            log = app::log,
            onBeautyFailed = { app.showMessage(app.getString(R.string.preview_beauty_failed)) },
        )
        v.setRenderer(
            SafeRenderer(r) { e ->
                app.log("Xem trước GPU lỗi: $e")
                v.post { glError = true }
            },
        )
        v.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        v to r
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, view) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(image) { image?.let { renderer.setImage(it.full) } }
    // Kế hoạch làm đẹp chỉ dùng cho đúng ảnh của nó (khi vuốt, ảnh mới có thể nạp sau thông số mới).
    val beauty = state?.beauty?.takeIf { it.photoId == image?.photoId }?.plan
    // I2: khi tô vùng xóa, xem trước không kèm làm đẹp (nét đỏ nằm trên toạ độ gốc mà InpaintRunner dùng).
    val previewBeauty = BrushLogic.previewBeauty(beauty, tools.tool)
    // Mặt nạ người (Xóa phông) cũng chỉ cho đúng ảnh của nó.
    val person = state?.takeIf { it.beauty?.photoId == image?.photoId }?.person
    LaunchedEffect(state, previewBeauty, person) {
        state?.let { renderer.setInput(RenderInput(it.params, it.lut, previewBeauty, person)) }
    }
    val swipe by rememberUpdatedState(onSwipe)
    // Phóng/dời của chế độ công cụ: gửi cho renderer (zoom về 1 khi thoát công cụ).
    LaunchedEffect(tools.zoom, tools.panX, tools.panY) { renderer.setViewport(tools.zoom, tools.panX, tools.panY) }
    val toolActive = tools.tool != null
    // Xóa vật thể xong: bỏ vùng tô đỏ chỉ khi ảnh xem trước đã có mảnh vá mới (điểm ảnh đã vá đang hiện).
    val patchKey = image?.patchKey
    LaunchedEffect(patchKey, tools.pendingPatchId) { patchKey?.let { tools.onPreviewPatches(it) } }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        if (toolActive && image != null) {
            // Chế độ công cụ: một ngón = công cụ, hai ngón = phóng/dời; không giữ-xem-gốc, không vuốt chuyển ảnh.
            BrushOverlay(
                tools, image.full.width, image.full.height, busy, beauty?.legs,
                onPush = onPush, onRestore = onRestore, onHeal = onHeal,
            )
        } else {
            Box(
                Modifier
                    .matchParentSize()
                    .pointerInput(renderer) {
                        detectHoldAndSwipe(
                            onHold = {
                                holding = it
                                renderer.showOriginal(it)
                            },
                            onSwipe = { swipe(it) },
                        )
                    },
            )
        }
        // Lớp chồng chỉ vẽ, không nhận chạm: giữ-xem-ảnh-gốc và vuốt vẫn chạy.
        val current = scan?.takeIf { image != null && it.photoId == image.photoId }
        val faces = current?.result?.first?.faces.orEmpty()
        if (image != null && tools.legEditing && !toolActive && !holding) {
            // Vạch kéo được chỉ chặn chạm quanh vạch; chỗ khác vẫn giữ-xem-gốc / vuốt.
            val auto = BeautyPlanner.autoLegStart(current?.result?.first?.bodies.orEmpty())
            LegStartHandle(image.full.width, image.full.height, legStart ?: auto, onCommit = { onLegStart(it) })
        }
        if (image != null && !holding && !glError && !toolActive && faces.isNotEmpty()) {
            FaceMarkers(faces, image.full.width, image.full.height, selected = face)
        }
        if (current?.status == AnalysisStatus.RUNNING) {
            Text(
                stringResource(R.string.face_detecting),
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        if (glError) CenterMessage(stringResource(R.string.preview_gpu_failed))
    }
}

private enum class Early { UP, MOVED }

/** Giữ yên > [HOLD_MS] → `onHold(true)` tới khi nhả; kéo ngang đủ xa rồi nhả → `onSwipe(+1)` (sang trái = ảnh sau) / `-1`. */
private suspend fun PointerInputScope.detectHoldAndSwipe(onHold: (Boolean) -> Unit, onSwipe: (Int) -> Unit) {
    val swipeDistance = 80.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown()
        val early = withTimeoutOrNull(HOLD_MS) {
            var result: Early? = null
            while (result == null) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                result = when {
                    c == null || !c.pressed -> Early.UP
                    (c.position - down.position).getDistance() > viewConfiguration.touchSlop -> Early.MOVED
                    else -> null
                }
            }
            result
        }
        when (early) {
            null -> {
                onHold(true)
                try {
                    releasePosition(down.id, down.position)
                } finally {
                    onHold(false)
                }
            }
            Early.MOVED -> {
                val d = releasePosition(down.id, down.position) - down.position
                if (abs(d.x) > swipeDistance && abs(d.x) > abs(d.y)) onSwipe(if (d.x < 0) 1 else -1)
            }
            Early.UP -> Unit
        }
    }
}

private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.releasePosition(
    id: PointerId,
    start: androidx.compose.ui.geometry.Offset,
): androidx.compose.ui.geometry.Offset {
    var last = start
    while (true) {
        val c = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: return last
        last = c.position
        if (!c.pressed) return last
    }
}

private fun supportsGles3(context: Context): Boolean =
    (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).deviceConfigurationInfo.reqGlEsVersion >= 0x30000

/** Bọc renderer: lỗi trên GL thread được báo một lần qua [onError] và khung hình chỉ tô đen, không làm sập app. */
private class SafeRenderer(
    private val inner: GLSurfaceView.Renderer,
    private val onError: (Throwable) -> Unit,
) : GLSurfaceView.Renderer {
    private var failed = false
    private var reported = false

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        failed = false // Context mới: thử lại.
        guard { inner.onSurfaceCreated(gl, config) }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) = guard { inner.onSurfaceChanged(gl, width, height) }

    override fun onDrawFrame(gl: GL10?) {
        if (failed) {
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }
        guard { inner.onDrawFrame(gl) }
    }

    private inline fun guard(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            failed = true
            if (!reported) {
                reported = true
                onError(e)
            }
        }
    }
}
