package com.tetherlut.app.ui.collage

import com.tetherlut.app.ui.common.ButtonIcon
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Save
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.common.PhotoThumbnail
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.template.Template

/** Màn ghép: xem trước, chọn ô, chọn ảnh, kéo/chụm ảnh trong ô, sửa chữ, Lưu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollageEditorScreen(app: TetherApp, onBack: () -> Unit, vm: CollageViewModel = viewModel()) {
    val session by vm.session.collectAsState()
    val collage by vm.collage.collectAsState()
    val template by vm.template.collectAsState()
    val missing by vm.missing.collectAsState()
    val selected by vm.selectedSlot.collectAsState()
    val preview by vm.preview.collectAsState()
    val saving by vm.saving.collectAsState()
    var picking by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(template?.name ?: stringResource(R.string.collage_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        val t = template
        val c = collage
        val s = session
        if (missing) {
            Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.collage_missing))
            }
            return@Scaffold
        }
        if (t == null || c == null || s == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        Column(Modifier.fillMaxSize().padding(padding)) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                PreviewPane(t, selected, preview, vm)
            }
            Column(
                Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                t.texts.forEach { tx ->
                    OutlinedTextField(
                        value = c.texts[tx.id] ?: tx.text,
                        onValueChange = { vm.setText(tx.id, it) },
                        label = { Text(tx.id) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picking = true }, modifier = Modifier.weight(1f)) {
                    ButtonIcon(Icons.Filled.AddPhotoAlternate)
                    Text(stringResource(R.string.collage_pick_photo, selected + 1), maxLines = 1)
                }
                Button(enabled = !saving, onClick = vm::save, modifier = Modifier.weight(1f)) {
                    ButtonIcon(Icons.Filled.Save)
                    Text(stringResource(if (saving) R.string.saving else R.string.btn_save))
                }
            }
        }
        if (picking) {
            PhotoSheet(app, s, onDismiss = { picking = false }, onPick = {
                picking = false
                vm.setPhoto(selected, it)
            })
        }
    }
}

@Composable
private fun PreviewPane(t: Template, selected: Int, preview: android.graphics.Bitmap?, vm: CollageViewModel) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val highlight = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .aspectRatio(t.width.toFloat() / t.height)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .onSizeChanged { size = it }
            .pointerInput(t, size) {
                detectTapGestures { p ->
                    CollageGestures.hitCell(t, size.width.toFloat(), size.height.toFloat(), p.x, p.y)?.let(vm::selectSlot)
                }
            }
            .pointerInput(t, size) {
                detectTransformGestures { _, pan, zoom, _ ->
                    if (pan != Offset.Zero) vm.drag(pan.x, pan.y, size.width.toFloat(), size.height.toFloat())
                    if (zoom != 1f) vm.zoom(zoom)
                }
            },
    ) {
        preview?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            ?: CircularProgressIndicator(Modifier.align(Alignment.Center))
        Canvas(Modifier.fillMaxSize()) {
            for (cell in t.cells.filter { it.slot == selected }) {
                val topLeft = Offset(cell.x * this.size.width, cell.y * this.size.height)
                val cellSize = Size(cell.w * this.size.width, cell.h * this.size.height)
                rotate(cell.rotation, pivot = Offset(topLeft.x + cellSize.width / 2f, topLeft.y + cellSize.height / 2f)) {
                    drawRect(highlight, topLeft, cellSize, style = Stroke(width = 3.dp.toPx()))
                }
            }
        }
    }
}

/** Bảng ảnh của Buổi (ảnh đã Lưu xếp trước) để gán vào ô đang chọn. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoSheet(app: TetherApp, session: Session, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ids = remember(session.photos, session.scenes) { CollageViewModelLogic.photoOrder(session) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        if (ids.isEmpty()) {
            Text(stringResource(R.string.session_empty), Modifier.padding(24.dp))
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(88.dp),
                modifier = Modifier.heightIn(max = 480.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(ids, key = { it }) { id ->
                    PhotoThumbnail(app.thumbnails, session, id, Modifier.aspectRatio(1f).clickable { onPick(id) })
                }
            }
        }
    }
}
