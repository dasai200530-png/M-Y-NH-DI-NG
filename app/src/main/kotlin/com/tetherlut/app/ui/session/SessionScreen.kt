package com.tetherlut.app.ui.session

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.drive.DriveLine
import com.tetherlut.app.drive.DriveLineLogic
import com.tetherlut.app.drive.ItemUpload
import com.tetherlut.app.ui.common.IconLabelButton
import com.tetherlut.app.ui.tablet.TabletStatusLine
import com.tetherlut.app.ui.common.PhotoThumbnail
import com.tetherlut.app.ui.sessions.NameDialog
import com.tetherlut.app.ui.settings.shareFiles
import com.tetherlut.app.ui.share.ClientPickLogic
import com.tetherlut.app.ui.video.openVideo
import com.tetherlut.edit.session.VideoClip
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.tetherlut.edit.quality.QualityFlag
import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Scene
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import kotlinx.coroutines.launch

internal val SAVED_GREEN = Color(0xFF2E7D32)
internal val UNSAVED_ORANGE = Color(0xFFEF6C00)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionScreen(
    app: TetherApp,
    onEdit: (sessionId: String, photoId: String, target: EditTarget) -> Unit,
    onPickTemplate: (sessionId: String) -> Unit,
    onOpenCollage: (sessionId: String, collageId: String) -> Unit,
    onPickClient: (sessionId: String) -> Unit,
    onVideo: (sessionId: String) -> Unit,
    onFilm: (sessionId: String) -> Unit,
    onOpenQr: (sessionId: String, shareId: String) -> Unit,
    onTablet: () -> Unit,
    onRemote: () -> Unit,
    vm: SessionViewModel = viewModel(),
) {
    val session by vm.session.collectAsState()
    val unsaved by vm.unsaved.collectAsState()
    val collageKeys by vm.collageKeys.collectAsState()
    var deletingCollage by remember { mutableStateOf<Collage?>(null) }
    var removingVideo by remember { mutableStateOf<VideoClip?>(null) }
    var creatingVideoShare by remember { mutableStateOf(false) }
    val selected by vm.selectedPhotoId.collectAsState()
    val importing by vm.importing.collectAsState()
    val context = LocalContext.current
    val uiScope = rememberCoroutineScope()
    val flags by vm.qualityFlags.collectAsState()
    val qualityProgress by vm.qualityProgress.collectAsState()
    val flaggedIds = remember(flags) { flags.filterValues { it.isNotEmpty() }.keys }
    var onlyFlagged by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var renamingScene by remember { mutableStateOf<Scene?>(null) }
    var namingRecipe by remember { mutableStateOf(false) }
    val drive by app.driveSync.status.collectAsState()
    val driveSignedIn by app.driveAuth.signedIn.collectAsState()
    val driveNeedsReauth by app.driveAuth.needsReauth.collectAsState()
    val driveOnline by app.network.online.collectAsState()
    val driveSettings by app.driveSettings.flow.collectAsState()
    var driveFailure by remember { mutableStateOf<Triple<String, String, String>?>(null) }

    LaunchedEffect(Unit) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        vm.import(uris)
    }
    val pickPhotos = {
        if (!importing) picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    // Mở buổi là vào màn Chụp; "Cả buổi" (cảnh, ảnh ghép, video, link đã gửi) nằm sau nút Thêm.
    var manage by rememberSaveable { mutableStateOf(false) }

    if (!manage) {
        val s = session
        if (s != null) {
            ShootScreen(
                app, s, vm,
                ShootNav(
                    edit = { onEdit(s.id, it, EditTarget.PHOTO) },
                    send = { onPickClient(s.id) },
                    manage = { manage = true },
                    import = pickPhotos,
                    collage = { onPickTemplate(s.id) },
                    video = { onVideo(s.id) },
                    film = { onFilm(s.id) },
                    tablet = onTablet,
                    remote = onRemote,
                ),
                Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            )
        }
        return
    }
    BackHandler { manage = false }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(session?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { manage = false }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_quality_filter)) },
                                enabled = qualityProgress == null && session?.photos?.isNotEmpty() == true,
                                onClick = {
                                    menu = false
                                    vm.startQuality()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.tablet_menu_item)) },
                                onClick = {
                                    menu = false
                                    onTablet()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_share_raw)) },
                                onClick = {
                                    menu = false
                                    uiScope.launch {
                                        val file = vm.writeRawList()
                                        if (file == null) {
                                            Toast.makeText(context, R.string.share_raw_failed, Toast.LENGTH_LONG).show()
                                        } else {
                                            shareFiles(
                                                context, app, listOf(file), "text/csv",
                                                context.getString(R.string.share_raw_title), R.string.share_raw_failed,
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = pickPhotos,
                icon = { Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null) },
                text = { Text(stringResource(if (importing) R.string.importing else R.string.btn_import)) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val s = session ?: return@Column
            TabletStatusLine(app, s.id)
            RecipeRow(
                vm = vm,
                session = s,
                onSaveCurrent = { namingRecipe = true },
                onEditRecipe = { firstPhotoId(s)?.let { onEdit(s.id, it, EditTarget.SESSION) } },
                modifier = Modifier.fillMaxWidth(),
            )
            // Thao tác chính của Buổi: icon + nhãn ngắn, bấm được bằng một tay.
            val hasPickable = ClientPickLogic.pickable(s).isNotEmpty()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconLabelButton(
                    icon = Icons.AutoMirrored.Filled.Send,
                    label = "Gửi khách",
                    enabled = hasPickable,
                    accent = true,
                    onClick = { onPickClient(s.id) },
                )
                IconLabelButton(
                    icon = Icons.Filled.Dashboard,
                    label = "Ghép",
                    enabled = s.photos.isNotEmpty(),
                    onClick = { onPickTemplate(s.id) },
                )
                IconLabelButton(
                    icon = Icons.Filled.Movie,
                    label = "Video",
                    enabled = hasPickable,
                    onClick = { onVideo(s.id) },
                )
                IconLabelButton(
                    icon = Icons.Filled.Videocam,
                    label = "Phim",
                    onClick = { onFilm(s.id) },
                )
                IconLabelButton(
                    icon = Icons.Filled.TabletAndroid,
                    label = "Màn khách",
                    onClick = onTablet,
                )
                IconLabelButton(
                    icon = Icons.Filled.SettingsRemote,
                    label = "Hai máy",
                    onClick = onRemote,
                )
            }
            qualityProgress?.let { p ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.quality_progress, p.done, p.total),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = vm::cancelQuality) { Text(stringResource(R.string.quality_stop)) }
                }
                LinearProgressIndicator(
                    progress = { if (p.total == 0) 0f else p.done.toFloat() / p.total },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
            val driveLine = when (
                val line = DriveLineLogic.of(
                    signedIn = driveSignedIn,
                    needsReauth = driveNeedsReauth,
                    online = driveOnline,
                    uploadOnSave = driveSettings.uploadOnSave,
                    pending = drive.pending,
                    pausedReason = drive.pausedReason,
                )
            ) {
                DriveLine.None -> null
                DriveLine.Reauth -> stringResource(R.string.drive_line_reauth)
                is DriveLine.Paused -> line.reasonVi
                DriveLine.WaitingNetwork -> stringResource(R.string.drive_line_waiting_network)
                DriveLine.AutoOff -> stringResource(R.string.drive_line_auto_off)
                is DriveLine.Uploading -> stringResource(R.string.drive_uploading, line.n)
            }
            driveLine?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
            }
            if (flaggedIds.isNotEmpty() || onlyFlagged) {
                FilterChip(
                    selected = onlyFlagged,
                    onClick = { onlyFlagged = !onlyFlagged },
                    label = { Text(stringResource(R.string.quality_chip, flaggedIds.size)) },
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            // Đọc revision để vẽ lại khi share đổi; share hết hạn không hiện.
            val activeShares = if (drive.revision >= 0) {
                ClientPickLogic.activeShares(app.driveSync.shares(s.id), System.currentTimeMillis(), driveSettings.retentionDays)
            } else {
                emptyList()
            }
            if (s.scenes.isEmpty() && s.collages.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.session_empty))
                }
                return@Column
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val columns = (maxWidth / 104.dp).toInt().coerceAtLeast(3)
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 88.dp),
                ) {
                    if (activeShares.isNotEmpty()) {
                        item(key = "qr-h") {
                            Text(
                                stringResource(R.string.share_qr_list_title),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                            )
                        }
                        items(activeShares, key = { "qr-${it.id}" }) { share ->
                            val time = remember(share.createdAtMs) {
                                SimpleDateFormat("HH:mm dd/MM", Locale.getDefault()).format(Date(share.createdAtMs))
                            }
                            Text(
                                stringResource(R.string.share_qr_row, time, share.itemKeys.distinct().size),
                                modifier = Modifier.fillMaxWidth().clickable { onOpenQr(s.id, share.id) }.padding(vertical = 10.dp, horizontal = 4.dp),
                            )
                        }
                    }
                    if (s.videos.isNotEmpty()) {
                        item(key = "videos-h") {
                            Text(
                                stringResource(R.string.video_section_title, s.videos.size),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                            )
                        }
                        items(s.videos.sortedByDescending { it.createdAtMs }, key = { "video-${it.id}" }) { clip ->
                            val qrReason = ClientPickLogic.createDisabledReason(driveOnline, driveSignedIn, 1)
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(24.dp)) {
                                    DriveBadge(
                                        upload = if (drive.revision >= 0) app.driveSync.itemStatus(s.id, "v:${clip.id}") else ItemUpload.NotQueued,
                                        onFailedClick = { r -> driveFailure = Triple(s.id, "v:${clip.id}", r) },
                                    )
                                }
                                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                                    Text(clip.fileName, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        stringResource(R.string.video_row_info, clip.templateName ?: clip.style.labelVi, clip.durationMs / 1000),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    qrReason?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                }
                                TextButton(onClick = { openVideo(context, clip) }) { Text(stringResource(R.string.video_row_view)) }
                                TextButton(
                                    enabled = qrReason == null && !creatingVideoShare,
                                    onClick = {
                                        creatingVideoShare = true
                                        uiScope.launch {
                                            try {
                                                val share = app.driveSync.createShare(s.id, listOf("v:${clip.id}"))
                                                onOpenQr(s.id, share.id)
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                app.log("Màn buổi: tạo QR video lỗi ${e.javaClass.simpleName}")
                                                val res = if (e is com.tetherlut.edit.drive.DriveError.NeedsSignIn) R.string.share_need_sign_in else R.string.share_create_failed
                                                Toast.makeText(context, res, Toast.LENGTH_LONG).show()
                                            } finally {
                                                creatingVideoShare = false
                                            }
                                        }
                                    },
                                ) { Text(stringResource(R.string.video_row_qr)) }
                                TextButton(onClick = { removingVideo = clip }) { Text(stringResource(R.string.video_row_remove)) }
                            }
                        }
                    }
                    if (s.collages.isNotEmpty()) {
                        item(key = "collages-h") {
                            Text(
                                stringResource(R.string.collages_title, s.collages.size),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                            )
                        }
                        itemsIndexed(s.collages.chunked(columns), key = { i, _ -> "collages-$i" }) { _, row ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                row.forEach { c ->
                                    CollageCell(
                                        app = app,
                                        session = s,
                                        collage = c,
                                        keyKnown = c.id in collageKeys,
                                        currentKey = collageKeys[c.id],
                                        upload = if (drive.revision >= 0) app.driveSync.itemStatus(s.id, "c:${c.id}") else ItemUpload.NotQueued,
                                        onDriveFailed = { r -> driveFailure = Triple(s.id, "c:${c.id}", r) },
                                        onClick = { onOpenCollage(s.id, c.id) },
                                        onLongClick = { deletingCollage = c },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    s.scenes.forEachIndexed { index, scene ->
                        item(key = "h-${scene.id}") {
                            SceneHeader(
                                scene = scene,
                                canMerge = index > 0,
                                canSplit = selected != null && scene.photoIds.indexOf(selected) > 0,
                                onEditScene = { onEdit(s.id, scene.photoIds.first(), EditTarget.SCENE) },
                                onRename = { renamingScene = scene },
                                onMerge = { vm.mergeWithPrevious(scene.id) },
                                onSplit = { vm.splitAtSelected(scene.id) },
                            )
                        }
                        val shown = if (onlyFlagged) scene.photoIds.filter { it in flaggedIds } else scene.photoIds
                        itemsIndexed(shown.chunked(columns), key = { i, _ -> "r-${scene.id}-$i" }) { _, row ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                row.forEach { photoId ->
                                    PhotoCell(
                                        app = app,
                                        session = s,
                                        photoId = photoId,
                                        selected = photoId == selected,
                                        unsaved = photoId in unsaved,
                                        flags = flags[photoId].orEmpty(),
                                        upload = if (drive.revision >= 0) app.driveSync.itemStatus(s.id, "p:$photoId") else ItemUpload.NotQueued,
                                        onDriveFailed = { r -> driveFailure = Triple(s.id, "p:$photoId", r) },
                                        onDismissFlag = { vm.dismissFlag(photoId) },
                                        onClick = { onEdit(s.id, photoId, EditTarget.PHOTO) },
                                        onLongClick = { vm.toggleSelect(photoId) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }

    deletingCollage?.let { c ->
        AlertDialog(
            onDismissRequest = { deletingCollage = null },
            text = { Text(stringResource(R.string.delete_collage_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    deletingCollage = null
                    app.log("UI: xóa ảnh ghép ${c.id}")
                    vm.deleteCollage(c.id)
                }) { Text(stringResource(R.string.menu_delete)) }
            },
            dismissButton = { TextButton(onClick = { deletingCollage = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
    removingVideo?.let { clip ->
        AlertDialog(
            onDismissRequest = { removingVideo = null },
            text = { Text(stringResource(R.string.video_remove_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    removingVideo = null
                    app.log("UI: xóa video ${clip.id} khỏi buổi")
                    vm.removeVideo(clip.id)
                }) { Text(stringResource(R.string.video_row_remove)) }
            },
            dismissButton = { TextButton(onClick = { removingVideo = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
    driveFailure?.let { (sid, key, reason) ->
        AlertDialog(
            onDismissRequest = { driveFailure = null },
            title = { Text(stringResource(R.string.drive_failed_title)) },
            text = { Text(reason) },
            confirmButton = {
                TextButton(onClick = {
                    driveFailure = null
                    uiScope.launch {
                        if (!app.driveSync.retry(sid, key)) {
                            Toast.makeText(context, R.string.drive_retry_failed, Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text(stringResource(R.string.drive_retry)) }
            },
            dismissButton = { TextButton(onClick = { driveFailure = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
    renamingScene?.let { scene ->
        NameDialog(
            title = stringResource(R.string.rename_scene_title),
            initial = scene.name,
            onDismiss = { renamingScene = null },
            onConfirm = { name ->
                renamingScene = null
                vm.renameScene(scene.id, name)
            },
        )
    }
    if (namingRecipe) {
        NameDialog(
            title = stringResource(R.string.recipe_name_title),
            initial = session?.recipeName.orEmpty(),
            onDismiss = { namingRecipe = false },
            onConfirm = { name ->
                namingRecipe = false
                vm.saveCurrentRecipe(name)
            },
        )
    }
}

private fun firstPhotoId(s: Session): String? = s.scenes.firstOrNull()?.photoIds?.firstOrNull()

@Composable
private fun RecipeRow(
    vm: SessionViewModel,
    session: Session,
    onSaveCurrent: () -> Unit,
    onEditRecipe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val recipes by vm.recipes.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box(modifier.padding(horizontal = 8.dp)) {
        TextButton(onClick = {
            vm.refreshRecipes()
            open = true
        }) {
            val name = session.recipeName
            Text(
                (if (name != null) stringResource(R.string.recipe_button, name) else stringResource(R.string.recipe_button_empty)) + " ▾",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            recipes.forEach { r ->
                DropdownMenuItem(
                    text = { Text((if (r.name == session.recipeName) "✓ " else "") + r.name) },
                    onClick = {
                        open = false
                        vm.applyRecipe(r)
                    },
                )
            }
            if (recipes.isNotEmpty()) HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.recipe_none)) },
                onClick = {
                    open = false
                    vm.applyRecipe(null)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.recipe_save_current)) },
                onClick = {
                    open = false
                    onSaveCurrent()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.recipe_edit)) },
                enabled = firstPhotoId(session) != null,
                onClick = {
                    open = false
                    onEditRecipe()
                },
            )
        }
    }
}

@Composable
private fun SceneHeader(
    scene: Scene,
    canMerge: Boolean,
    canSplit: Boolean,
    onEditScene: () -> Unit,
    onRename: () -> Unit,
    onMerge: () -> Unit,
    onSplit: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.scene_title, scene.name, scene.photoIds.size),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = onEditScene) { Text(stringResource(R.string.btn_edit_scene)) }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.menu_rename)) }, onClick = { menu = false; onRename() })
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_merge_up)) },
                    enabled = canMerge,
                    onClick = { menu = false; onMerge() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_split)) },
                    enabled = canSplit,
                    onClick = { menu = false; onSplit() },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoCell(
    app: TetherApp,
    session: Session,
    photoId: String,
    selected: Boolean,
    unsaved: Boolean,
    flags: Set<QualityFlag>,
    upload: ItemUpload,
    onDriveFailed: (String) -> Unit,
    onDismissFlag: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    val photo = session.photos[photoId]
    var flagMenu by remember { mutableStateOf(false) }
    Box(
        modifier
            .aspectRatio(1f)
            .then(if (selected) Modifier.border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary)) else Modifier)
            // Ảnh bị đánh dấu: bấm giữ mở menu "Bỏ đánh dấu" (kèm "Chọn ảnh" để vẫn tách cảnh được).
            .combinedClickable(onClick = onClick, onLongClick = if (flags.isEmpty()) onLongClick else ({ flagMenu = true })),
    ) {
        PhotoThumbnail(app.thumbnails, session, photoId, Modifier.fillMaxSize())
        if (flags.isNotEmpty()) {
            Text(
                flags.sortedBy { it.ordinal }.joinToString(" · ") { it.labelVi },
                color = Color.White,
                fontSize = 10.sp,
                maxLines = 2,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
                    .background(Color(0xCCB71C1C), MaterialTheme.shapes.extraSmall)
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
            DropdownMenu(expanded = flagMenu, onDismissRequest = { flagMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.quality_dismiss)) },
                    onClick = { flagMenu = false; onDismissFlag() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.quality_select)) },
                    onClick = { flagMenu = false; onLongClick() },
                )
            }
        }
        if (photo != null && SessionOps.isEdited(photo)) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .size(10.dp)
                    .border(1.dp, Color.White, CircleShape)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
            )
        }
        if (photo?.saved != null) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .size(18.dp)
                    .background(if (unsaved) UNSAVED_ORANGE else SAVED_GREEN, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("✓", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            DriveBadge(upload, onDriveFailed)
        }
    }
}
