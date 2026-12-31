package com.tetherlut.app.ui.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Chọn vai cho điện thoại này: đặt trên tripod để chụp, hay cầm tay để điều khiển. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteHomeScreen(onBack: () -> Unit, onCamera: () -> Unit, onTether: () -> Unit, onControl: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Hai điện thoại") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Điện thoại này sẽ là:", style = MaterialTheme.typography.titleMedium)
            RoleCard(Icons.Filled.PhotoCamera, "Máy quay", "Đặt trên tripod, chụp và quay", onCamera)
            RoleCard(Icons.Filled.Cable, "Máy ảnh rời", "Sony, Canon, Nikon: cắm cáp, chuyển hình cho máy cầm tay", onTether)
            RoleCard(Icons.Filled.SettingsRemote, "Máy điều khiển", "Cầm tay, xem khung hình và bấm máy", onControl)
            Hint(Icons.Filled.Wifi, "Hai máy phải chung một Wi-Fi. Không cần Internet.")
            Hint(Icons.Filled.WifiTethering, "Ở ngoài trời: bật Điểm phát sóng trên một máy, máy kia nối vào. Wi-Fi quán, khách sạn hay chặn hai máy thấy nhau.")
            Hint(Icons.Filled.Settings, "Sony (a6400, a6600): USB Connection = PC Remote, Still Img. Save Dest. = PC+Camera.")
            Hint(Icons.Filled.PhotoCamera, "Canon EOS, Nikon: tắt Wi-Fi và Bluetooth trên máy ảnh. Hai hãng này chưa thử trên máy thật, thử trước ở nhà.")
        }
    }
}

@Composable
private fun RoleCard(icon: ImageVector, title: String, note: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(64.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(34.dp), tint = Color.White)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Hint(icon: ImageVector, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
