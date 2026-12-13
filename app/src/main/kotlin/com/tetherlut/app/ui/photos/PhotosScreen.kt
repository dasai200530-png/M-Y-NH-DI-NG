package com.tetherlut.app.ui.photos

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.common.PhotoThumbnail
import com.tetherlut.edit.quality.QualityFlag
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.Session

/** Bộ lọc của màn Ảnh. */
enum class PhotoFilter(val labelVi: String) {
    ALL("Tất cả"),
    SAVED("Đã Lưu"),
    UNSAVED("Chưa Lưu"),
    FLAGGED("Cần xem"),
}

/** Phần thuần của màn Ảnh (kiểm thử được không cần Android). */
object PhotosLogic {
    /** Ảnh của buổi, mới nhất lên đầu; chỉ lấy ảnh còn trong buổi. */
    fun ordered(session: Session): List<String> =
        session.photos.values.sortedWith(compareByDescending<Photo> { it.captureTimeMs }.thenByDescending { it.addedAtMs })
            .map { it.id }

    fun filter(session: Session, ids: List<String>, filter: PhotoFilter, flags: Map<String, Set<QualityFlag>>): List<String> =
        when (filter) {
            PhotoFilter.ALL -> ids
            PhotoFilter.SAVED -> ids.filter { session.photos[it]?.saved != null }
            PhotoFilter.UNSAVED -> ids.filter { session.photos[it]?.saved == null }
            PhotoFilter.FLAGGED -> ids.filter { !flags[it].isNullOrEmpty() }
        }
}

/**
 * Màn "Ảnh": lưới thumbnail lớn (2–3 cột) của Buổi đang mở, lọc nhanh Đã Lưu / Chưa Lưu / Cần xem.
 * Chạm: mở trình chỉnh ảnh. Chạm giữ: xem to.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PhotosScreen(
    app: TetherApp,
    sessionId: String,
    onEdit: (sessionId: String, photoId: String, target: EditTarget) -> Unit,
) {
    val sessions by app.repository.sessions.collectAsState()
    val session = sessions.firstOrNull { it.id == sessionId }
    val flags by app.quality.flags(sessionId).collectAsState()
    var filter by rememberSaveable { mutableStateOf(PhotoFilter.ALL) }
    var preview by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (session != null) "Ảnh · ${session.name}" else "Ảnh",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val s = session
            if (s == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Chưa có buổi nào đang mở") }
                return@Column
            }
            val all = remember(s) { PhotosLogic.ordered(s) }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PhotoFilter.entries.forEach { f ->
                    val n = PhotosLogic.filter(s, all, f, flags).size
                    if (f == PhotoFilter.FLAGGED && n == 0 && filter != f) return@forEach
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text("${f.labelVi} $n", maxLines = 1) },
                    )
                }
            }
            val shown = PhotosLogic.filter(s, all, filter, flags)
            if (shown.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (all.isEmpty()) "Chưa có ảnh. Cắm máy ảnh và chụp, ảnh sẽ tự vào đây." else "Không có ảnh nào ở mục này.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@Column
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(shown, key = { it }) { photoId ->
                    val saved = s.photos[photoId]?.saved != null
                    val photoFlags = flags[photoId].orEmpty()
                    Box(
                        Modifier
                            .aspectRatio(1f)
                            .clip(MaterialTheme.shapes.small)
                            .combinedClickable(
                                onClick = { onEdit(s.id, photoId, EditTarget.PHOTO) },
                                onLongClick = { preview = photoId },
                            ),
                    ) {
                        PhotoThumbnail(app.thumbnails, s, photoId, Modifier.fillMaxSize())
                        if (photoFlags.isNotEmpty()) {
                            Text(
                                photoFlags.sortedBy { it.ordinal }.joinToString(" · ") { it.labelVi },
                                color = Color.White,
                                fontSize = 11.sp,
                                maxLines = 2,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp)
                                    .background(Color(0xCCB71C1C), MaterialTheme.shapes.extraSmall)
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                        if (saved) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(6.dp)
                                    .size(24.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.Check, contentDescription = "Đã Lưu", tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    val previewId = preview
    val previewSession = session
    if (previewId != null && previewSession != null && previewId in previewSession.photos) {
        Dialog(onDismissRequest = { preview = null }) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .background(Color.Black)
                    .combinedClickable(onClick = { preview = null }),
            ) {
                PhotoThumbnail(app.thumbnails, previewSession, previewId, Modifier.fillMaxWidth().aspectRatio(1f))
            }
        }
    }
}
