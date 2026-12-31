package com.tetherlut.app.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.lut.LutGroup

/**
 * Dải LUT: chip nhóm, ô tìm (không dấu), rồi "Theo bậc trên" (bỏ LUT của bậc này, `null`: theo LUT của bậc trên
 * [inheritedEntry]), "Gốc" (= [LutRef.None]) và các LUT đã lọc/xếp (yêu thích trước).
 * Mỗi ô là ảnh đang sửa qua LUT đó ([thumb], dựng nền). Ô của LUT đang hiệu lực có viền; tên đậm khi
 * bậc đang sửa tự đặt LUT ([lutOverridden]); "Theo bậc trên" có viền và đậm khi bậc này không đặt LUT.
 */
@Composable
fun LutStrip(
    groups: List<LutGroup>,
    entries: List<LutEntry>,
    selectedGroup: String?,
    onGroup: (String?) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    currentLutId: String?,
    lutOverridden: Boolean,
    inheritedEntry: LutEntry?,
    image: PreviewImage?,
    thumb: suspend (PreviewImage, LutEntry?) -> Bitmap?,
    onPick: (LutRef?) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                FilterChip(selected = selectedGroup == null, onClick = { onGroup(null) }, label = { Text(stringResource(R.string.lut_all_groups)) })
            }
            items(groups, key = { it.id }) { g ->
                FilterChip(selected = selectedGroup == g.id, onClick = { onGroup(g.id) }, label = { Text(g.name) })
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            placeholder = { Text(stringResource(R.string.lut_search)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "inherit") {
                LutCell(
                    name = stringResource(R.string.lut_inherit),
                    selected = !lutOverridden,
                    bold = !lutOverridden,
                    image = image,
                    entry = inheritedEntry,
                    thumb = thumb,
                    onClick = { onPick(null) },
                )
            }
            item(key = "goc") {
                LutCell(
                    name = stringResource(R.string.lut_original),
                    selected = currentLutId == null,
                    bold = currentLutId == null && lutOverridden,
                    image = image,
                    entry = null,
                    thumb = thumb,
                    onClick = { onPick(LutRef.None) },
                )
            }
            items(entries, key = { it.id }) { e ->
                LutCell(
                    name = (if (e.favorite) "★ " else "") + e.name,
                    selected = currentLutId == e.id,
                    bold = currentLutId == e.id && lutOverridden,
                    image = image,
                    entry = e,
                    thumb = thumb,
                    onClick = { onPick(LutRef.Use(e.id)) },
                )
            }
        }
        if (entries.isEmpty()) {
            Text(
                stringResource(R.string.lut_empty),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
    }
}

@Composable
private fun LutCell(
    name: String,
    selected: Boolean,
    bold: Boolean,
    image: PreviewImage?,
    entry: LutEntry?,
    thumb: suspend (PreviewImage, LutEntry?) -> Bitmap?,
    onClick: () -> Unit,
) {
    val bitmap by produceState<Bitmap?>(null, image, entry?.id, entry?.contentHash) {
        value = image?.let { thumb(it, entry) }
    }
    Column(Modifier.width(76.dp).clickable(onClick = onClick)) {
        Box(
            Modifier
                .size(76.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .then(if (selected) Modifier.border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary)) else Modifier),
        ) {
            bitmap?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize().padding(if (selected) 3.dp else 0.dp),
                )
            }
        }
        Text(
            name,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
