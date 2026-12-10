package com.tetherlut.app

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.tetherlut.app.ui.AppNav

class MainActivity : ComponentActivity() {
    private val app get() = application as TetherApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) app.camera.onNewUsbIntent(intent)
        setContent {
            // Giữ màn hình sáng khi đang kết nối máy ảnh.
            val keepOn by app.camera.keepScreenOn.collectAsState()
            DisposableEffect(keepOn) {
                if (keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
            MaterialTheme {
                AppNav(app)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        app.camera.onNewUsbIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        app.camera.rescan()
    }
}
