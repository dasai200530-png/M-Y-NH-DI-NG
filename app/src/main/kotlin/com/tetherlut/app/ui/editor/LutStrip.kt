package com.tetherlut.app.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.lut.LutEntry

/**
 * Dải LUT: "Mặc định" (bỏ LUT của bậc này, `null`: theo [inheritedEntry]), "Gốc" (= [LutRef.None]) và các LUT đã
 * lọc/xếp (yêu thích trước). Mỗi ô là ảnh đang sửa qua LUT đó ([thumb], dựng nền). Luôn có đúng một ô xanh: thứ mà bậc
 * đang sửa chọn ([lutOverridden] sai = "Mặc định").
 */
@Composable
fun LutStrip(
    entries: List<LutEntry>,
    currentLutId: String?,
    lutOverridden: Boolean,
    inheritedEntry: LutEntry?,
    image: PreviewImage?,
    thumb: suspend (PreviewImage, LutEntry?) -> Bitmap?,
    onPick: (LutRef?) -> Unit,
    /** Có bậc trên để theo (cảnh, buổi). false thì bỏ ô "Mặc định", chưa chọn gì là "Gốc". */
    inheritable: Boolean = true,
) {
    val inherit: @Composable () -> Unit = {
        LutCell(
            name = stringResource(R.string.lut_inherit),
            selected = !lutOverridden,
            image = image,
            entry = inheritedEntry,
            thumb = thumb,
            onClick = { onPick(null) },
        )
    }
    val original: @Composable () -> Unit = {
        LutCell(
            name = stringResource(R.string.lut_original),
            selected = currentLutId == null && (lutOverridden || !inheritable),
            image = image,
            entry = null,
            thumb = thumb,
            onClick = { onPick(LutRef.None) },
        )
    }
    val use: @Composable (LutEntry) -> Unit = { e ->
        LutCell(
            name = (if (e.favorite) "★ " else "") + e.name,
            selected = currentLutId == e.id && lutOverridden,
            image = image,
            entry = e,
            thumb = thumb,
            onClick = { onPick(LutRef.Use(e.id)) },
        )
    }
    // Mở ra là thấy ngay ô đang chọn, không phải cuộn tìm (các ô đầu là "Mặc định" và "Gốc").
    val at = if (lutOverridden) entries.indexOfFirst { it.id == currentLutId } + (if (inheritable) 1 else 0) else 0
    if (LocalEditorWide.current) {
        // Bảng nằm bên phải: hai hàng, cuộn ngang; vẫn chỉ dựng các ô đang thấy.
        LazyHorizontalGrid(
            rows = GridCells.Fixed(2),
            state = rememberLazyGridState(at),
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().height(208.dp),
        ) {
            if (inheritable) item(key = "inherit") { inherit() }
            item(key = "goc") { original() }
            gridItems(entries, key = { it.id }) { use(it) }
        }
    } else {
        LazyRow(
            state = rememberLazyListState(at),
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (inheritable) item(key = "inherit") { inherit() }
            item(key = "goc") { original() }
            items(entries, key = { it.id }) { use(it) }
        }
    }
    if (entries.isEmpty()) NoteText(stringResource(R.string.lut_empty))
}

@Composable
private fun LutCell(
    name: String,
    selected: Boolean,
    image: PreviewImage?,
    entry: LutEntry?,
    thumb: suspend (PreviewImage, LutEntry?) -> Bitmap?,
    onClick: () -> Unit,
) {
    val bitmap by produceState<Bitmap?>(null, image, entry?.id, entry?.contentHash) {
        value = image?.let { thumb(it, entry) }
    }
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    Column(
        Modifier
            .width(80.dp)
            .clip(shape)
            .background(if (selected) colors.primary else colors.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(76.dp).clip(shape).background(colors.surfaceVariant)) {
            bitmap?.let {
                Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            }
        }
        Text(
            name,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) colors.onPrimary else colors.onSurface,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
        )
    }
}
