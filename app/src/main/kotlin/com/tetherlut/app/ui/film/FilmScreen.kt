package com.tetherlut.app.ui.film

import android.net.Uri
import android.view.TextureView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.common.ButtonIcon
import com.tetherlut.app.ui.editor.CompareToggle
import com.tetherlut.app.ui.editor.EditorPanel
import com.tetherlut.app.ui.editor.LocalEditorWide
import com.tetherlut.app.ui.editor.PanelPicks
import com.tetherlut.app.ui.editor.TabsRow
import com.tetherlut.app.ui.editor.TopRow
import com.tetherlut.app.ui.share.ClientPickLogic
import com.tetherlut.app.ui.share.PostMedia
import com.tetherlut.app.ui.share.SocialPostSheet
import com.tetherlut.app.ui.video.StatusSection
import com.tetherlut.app.ui.video.openInCapCut
import com.tetherlut.app.ui.video.openVideo
import com.tetherlut.app.ui.video.rememberVideoStart
import com.tetherlut.app.video.VideoSelfCheck
import com.tetherlut.app.video.VideoState
import com.tetherlut.edit.film.FilmOps
import com.tetherlut.edit.film.FilmProject

/** Sáu thẻ dưới cùng của màn phim. */
enum class FilmTab(val labelVi: String, val icon: ImageVector) {
    CLIP("Cắt ghép", Icons.Filled.ContentCut),
    COLOR("Màu", Icons.Filled.Palette),
    ADJUST("Chỉnh", Icons.Filled.Tune),
    COMBO("Combo", Icons.Filled.Style),
    MUSIC("Nhạc", Icons.Filled.MusicNote),
    FRAME("Khung", Icons.Filled.AspectRatio),
}

/** Dựng phim từ clip quay của Buổi: cắt nối, màu, nhạc, khung, rồi tạo video để gửi khách. */
@Composable
fun FilmScreen(
    app: TetherApp,
    onBack: () -> Unit,
    onOpenLuts: () -> Unit,
    onOpenQr: (sessionId: String, shareId: String) -> Unit,
    vm: FilmViewModel = viewModel(),
) {
    val context = LocalContext.current
    val film by vm.film.collectAsState()
    val loaded by vm.loaded.collectAsState()
    val history by vm.history.collectAsState()
    val importing by vm.importing.collectAsState()
    val state by vm.state.collectAsState()
    val selfChecking by VideoSelfCheck.active.collectAsState()
    val head by vm.head.collectAsState()
    val playing by vm.playing.collectAsState()
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val tab = FilmTab.entries[tabIndex]
    val picks = rememberSaveable(saver = PanelPicks.Saver) { PanelPicks() }

    LaunchedEffect(Unit) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    LaunchedEffect(Unit) { vm.shareCreated.collect { onOpenQr(vm.sessionId, it) } }
    LaunchedEffect(Unit) { vm.refreshLuts() } // vừa thêm hay xóa LUT ở Thư viện
    LaunchedEffect(state) { if (state is VideoState.Cancelled) vm.acknowledge() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.quiet() }
    DisposableEffect(Unit) { onDispose { vm.quiet() } }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { vm.import(it) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> -> vm.import(uris) }
    val add = AddActions(
        gallery = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
        files = {
            try {
                files.launch(arrayOf("video/*"))
            } catch (e: android.content.ActivityNotFoundException) {
                Toast.makeText(context, "Máy này không có trình chọn tệp, hãy dùng Thư viện", Toast.LENGTH_LONG).show()
            }
        },
    )
    val start = rememberVideoStart(app, vm::create)
    val problem = vm.problem(film, state, selfChecking)
    val top: @Composable () -> Unit = {
        TopRow(
            title = if (film.clips.isEmpty()) "Phim từ clip" else "Phim ${film.clips.size} đoạn",
            history = history.takeIf { loaded },
            saveLabel = "TẠO",
            canSave = problem == null,
            onBack = onBack, onUndo = vm::undo, onRedo = vm::redo, onSave = start,
        )
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val short = maxHeight < 480.dp
        val wide = maxWidth >= 600.dp && maxWidth > maxHeight
        CompositionLocalProvider(LocalEditorWide provides wide, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            if (!loaded || film.clips.isEmpty()) {
                Column(Modifier.fillMaxSize()) {
                    top()
                    if (loaded) EmptyFilm(importing, add, Modifier.weight(1f))
                    Status(app, vm, state)
                }
                return@CompositionLocalProvider
            }
            val index = FilmOps.at(film, head)?.index ?: 0
            val stage: @Composable (Modifier) -> Unit = { m ->
                Column(m) {
                    Preview(vm, film, playing, Modifier.weight(1f).fillMaxWidth())
                    Transport(head, film.totalMs, playing != null, vm::seek, vm::nudge, vm::togglePlay)
                    ClipStrip(film, index, importing, vm::thumb, vm::select, add)
                }
            }
            val panel: @Composable () -> Unit = {
                if (state is VideoState.Running || state is VideoState.Failed || (state as? VideoState.Done)?.sessionId == vm.sessionId) {
                    EditorPanel { Status(app, vm, state) }
                } else {
                    FilmPanel(vm, film, index, tab, picks, onOpenLuts, problem)
                }
            }
            val tabs: @Composable () -> Unit = {
                TabsRow(FilmTab.entries.map { it.labelVi to it.icon }, tabIndex, labels = !short) { tabIndex = it }
            }
            if (wide) {
                val side = (maxWidth * 0.36f).coerceIn(300.dp, 440.dp)
                Row(Modifier.fillMaxSize()) {
                    stage(Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.width(side).fillMaxHeight()) {
                        top()
                        Box(Modifier.weight(1f)) { panel() }
                        tabs()
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    top()
                    stage(Modifier.weight(1f).fillMaxWidth())
                    Box(Modifier.fillMaxWidth().heightIn(max = this@BoxWithConstraints.maxHeight * 0.34f)) { panel() }
                    tabs()
                }
            }
        }
    }
}

/** Hai nguồn clip: thư viện của điện thoại, và tệp bất kỳ (đầu đọc thẻ nhớ, USB). */
class AddActions(val gallery: () -> Unit = {}, val files: () -> Unit = {})

@Composable
private fun EmptyFilm(importing: Boolean, add: AddActions, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Icon(Icons.Filled.Videocam, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text("Thêm clip để bắt đầu", style = MaterialTheme.typography.titleMedium)
        Text(
            "Clip quay bằng máy ảnh nằm trong thẻ nhớ của máy: cắm đầu đọc thẻ vào điện thoại rồi chọn Thẻ nhớ.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        if (importing) {
            CircularProgressIndicator()
            Text("Đang đọc clip…")
        } else {
            Button(onClick = add.gallery) {
                ButtonIcon(Icons.Filled.PhotoLibrary)
                Text("Thư viện")
            }
            OutlinedButton(onClick = add.files) {
                ButtonIcon(Icons.Filled.SdCard)
                Text("Thẻ nhớ")
            }
        }
    }
}

@Composable
private fun Status(app: TetherApp, vm: FilmViewModel, state: VideoState) {
    val context = LocalContext.current
    val creatingShare by vm.creatingShare.collectAsState()
    val online by app.network.online.collectAsState()
    val signedIn by app.driveAuth.signedIn.collectAsState()
    var posting by remember { mutableStateOf<PostMedia?>(null) }
    posting?.let { SocialPostSheet(app, it) { posting = null } }
    Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        StatusSection(
            state = state,
            sessionId = vm.sessionId,
            creatingShare = creatingShare,
            qrReason = ClientPickLogic.createDisabledReason(online, signedIn, 1),
            onCancel = vm::cancel,
            onView = { openVideo(context, it) },
            onQr = { vm.createShare(it.id) },
            onAck = vm::acknowledge,
            onCapCut = { openInCapCut(context, it) },
            onPost = { posting = PostMedia(listOf(it.saved.uri), video = true) },
        )
    }
}

/** Khung phim: hình đứng đúng màu sẽ xuất; đang phát thì video đè lên khi đã có hình. */
@Composable
private fun Preview(vm: FilmViewModel, film: FilmProject, playing: FilmViewModel.Playing?, modifier: Modifier) {
    val still by vm.still.collectAsState()
    val error by vm.clipError.collectAsState()
    val comparing by vm.comparing.collectAsState()
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val ratio = film.frame.w.toFloat() / film.frame.h
            val fitHeight = maxWidth / maxHeight > ratio
            Box(Modifier.then(if (fitHeight) Modifier.fillMaxHeight() else Modifier.fillMaxWidth()).aspectRatio(ratio, fitHeight)) {
                if (playing != null) {
                    AndroidView(
                        factory = { TextureView(it).apply { isOpaque = false }.also(vm::attach) },
                        onRelease = { vm.attach(null) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (playing?.shown != true) {
                    still?.let { Image(it.asImageBitmap(), "Khung hình đang xem", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                }
            }
        }
        val message = error
        if (message != null && playing == null) {
            Text(
                message,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp).widthIn(max = 360.dp),
            )
        }
        CompareToggle(comparing, vm::compare, Modifier.align(Alignment.BottomEnd).padding(10.dp), original = "Hình gốc")
    }
}
