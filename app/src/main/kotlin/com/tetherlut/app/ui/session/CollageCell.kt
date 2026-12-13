package com.tetherlut.app.ui.session

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.drive.ItemUpload
import com.tetherlut.app.ui.collage.CollageViewModelLogic
import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.Session


/**
 * Ảnh ghép trong danh sách: ảnh nhỏ dựng ô trống xám; chấm tròn như ảnh đã Lưu: xanh khi khớp bản đã lưu, cam khi đã
 * đổi sau khi lưu hoặc chưa lưu lần nào. [keyKnown] false = khóa chưa tính xong (chưa hiện chấm).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CollageCell(
    app: TetherApp,
    session: Session,
    collage: Collage,
    keyKnown: Boolean,
    currentKey: String?,
    upload: ItemUpload,
    onDriveFailed: (String) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    val thumb by produceState<Bitmap?>(null, collage.id, currentKey) {
        value = currentKey?.let { app.collageThumbnails.forCollage(session, collage, it) }
    }
    Box(
        modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        if (keyKnown && currentKey == null) {
            Text(stringResource(R.string.collage_template_gone), fontSize = 11.sp, modifier = Modifier.padding(4.dp))
        }
        if (keyKnown) {
            val changed = CollageViewModelLogic.changedSinceSaved(collage.saved, currentKey)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .size(18.dp)
                    .background(if (changed) UNSAVED_ORANGE else SAVED_GREEN, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (collage.saved != null) "✓" else "•", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            DriveBadge(upload, onDriveFailed)
        }
    }
}
