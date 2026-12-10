package com.tetherlut.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.session.SessionScreen
import com.tetherlut.app.ui.sessions.SessionsScreen
import com.tetherlut.app.ui.settings.SettingsScreen
import com.tetherlut.edit.session.EditTarget

object Routes {
    const val SESSIONS = "sessions"
    const val SESSION = "session/{sessionId}"
    const val EDITOR = "editor/{sessionId}/{photoId}?target={target}"
    const val LUTS = "luts"
    const val SETTINGS = "settings"

    fun session(id: String) = "session/$id"
    fun editor(sessionId: String, photoId: String, target: EditTarget) = "editor/$sessionId/$photoId?target=${target.name}"
}

@Composable
fun AppNav(app: TetherApp) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = Routes.SESSIONS) {
        composable(Routes.SESSIONS) {
            SessionsScreen(
                app = app,
                onOpen = { nav.navigate(Routes.session(it)) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.SESSION, arguments = listOf(navArgument("sessionId") { type = NavType.StringType })) {
            SessionScreen(
                app = app,
                onBack = { nav.popBackStack() },
                onEdit = { sessionId, photoId, target -> nav.navigate(Routes.editor(sessionId, photoId, target)) },
            )
        }
        composable(
            Routes.EDITOR,
            arguments = listOf(
                navArgument("sessionId") { type = NavType.StringType },
                navArgument("photoId") { type = NavType.StringType },
                navArgument("target") {
                    type = NavType.StringType
                    defaultValue = EditTarget.PHOTO.name
                },
            ),
        ) {
            Placeholder(stringResource(R.string.editor_placeholder)) { nav.popBackStack() }
        }
        composable(Routes.LUTS) {
            Placeholder(stringResource(R.string.luts_placeholder)) { nav.popBackStack() }
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(app = app, onBack = { nav.popBackStack() })
        }
    }
}

/** Màn tạm cho các route Task 10 sẽ thay (màn sửa ảnh, thư viện LUT). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Placeholder(text: String, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { Text(text) }
    }
}
