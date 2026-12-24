package com.tetherlut.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector

/** Năm tab của thanh điều hướng dưới cùng. */
enum class MainTab(val labelVi: String) {
    CHUP("Chụp"),
    ANH("Ảnh"),
    KHACH("Khách"),
    GUI("Gửi"),
    CAI_DAT("Cài đặt"),
    ;

    companion object {
        /** Tab ứng với màn đang mở; null = màn con (chỉnh ảnh, ghép, video…) thì ẩn thanh dưới cho rộng chỗ. */
        fun forRoute(route: String?): MainTab? = when (route) {
            Routes.SESSION -> CHUP
            Routes.PHOTOS -> ANH
            Routes.SESSIONS -> KHACH
            Routes.PICK, Routes.QR -> GUI
            Routes.SETTINGS -> CAI_DAT
            else -> null
        }
    }
}

private fun MainTab.icon(): ImageVector = when (this) {
    MainTab.CHUP -> Icons.Filled.PhotoCamera
    MainTab.ANH -> Icons.Filled.PhotoLibrary
    MainTab.KHACH -> Icons.Filled.Groups
    MainTab.GUI -> Icons.AutoMirrored.Filled.Send
    MainTab.CAI_DAT -> Icons.Filled.Settings
}

@Composable
fun MainBottomBar(selected: MainTab, onSelect: (MainTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    NavigationBar(containerColor = colors.surfaceContainer) {
        MainTab.entries.forEach { t ->
            NavigationBarItem(
                selected = t == selected,
                onClick = { onSelect(t) },
                icon = { Icon(t.icon(), contentDescription = t.labelVi) },
                label = { Text(t.labelVi, maxLines = 1) },
                alwaysShowLabel = true,
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = colors.primary,
                    selectedTextColor = colors.primary,
                    indicatorColor = colors.primary.copy(alpha = 0.16f),
                    unselectedIconColor = colors.onSurfaceVariant,
                    unselectedTextColor = colors.onSurfaceVariant,
                ),
            )
        }
    }
}
