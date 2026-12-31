package com.tetherlut.app.ui.collage

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.template.TemplateEntry
import com.tetherlut.edit.session.SessionOps
import com.tetherlut.edit.template.Template
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Chọn mẫu cho ảnh ghép mới của Buổi [sessionId]: chạm một mẫu là tạo ảnh ghép rồi mở màn ghép. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplatePickerScreen(app: TetherApp, sessionId: String, onBack: () -> Unit, onCreated: (collageId: String) -> Unit) {
    val entries by produceState<List<TemplateEntry>?>(null) { value = withContext(Dispatchers.IO) { app.templates.all() } }
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.templates_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        val list = entries ?: return@Scaffold
        LazyVerticalGrid(
            columns = GridCells.Adaptive(140.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CollageViewModelLogic.groups(list).forEach { group ->
                item(key = "h-${group.category}", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        group.category ?: stringResource(R.string.templates_imported),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                items(group.entries, key = { it.template.id }) { entry ->
                    TemplateCard(app, entry.template, onClick = {
                        if (creating) return@TemplateCard
                        creating = true
                        scope.launch {
                            val id = UUID.randomUUID().toString()
                            try {
                                val c = CollageViewModelLogic.newCollage(entry.template, id, System.currentTimeMillis())
                                app.repository.update(sessionId) { SessionOps.addCollage(it, c) }
                                onCreated(id)
                            } finally {
                                creating = false
                            }
                        }
                    })
                }
            }
        }
    }
}

/** Ảnh xem trước của một mẫu (ô trống) kèm tên; dựng ngoài main thread, hủy khi rời màn hình. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun TemplateCard(app: TetherApp, t: Template, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val thumb by produceState<Bitmap?>(null, t.id, t) { value = app.collageThumbnails.forTemplate(t) }
    Column(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(t.width.toFloat() / t.height).background(MaterialTheme.colorScheme.surfaceVariant)) {
            thumb?.let { Image(it.asImageBitmap(), t.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
    }
}
