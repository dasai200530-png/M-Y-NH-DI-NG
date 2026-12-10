package com.tetherlut.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import com.tetherlut.app.ui.SpikeScreen
import com.tetherlut.app.ui.SpikeViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: SpikeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) viewModel.onNewUsbIntent(intent)
        setContent {
            MaterialTheme {
                SpikeScreen(viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.onNewUsbIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.rescan()
    }
}
