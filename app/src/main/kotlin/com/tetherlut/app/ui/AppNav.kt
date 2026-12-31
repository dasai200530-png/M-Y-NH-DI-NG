package com.tetherlut.app.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.collage.CollageEditorScreen
import com.tetherlut.app.ui.collage.TemplatePickerScreen
import com.tetherlut.app.ui.editor.EditorScreen
import com.tetherlut.app.ui.templates.TemplateLibraryScreen
import com.tetherlut.app.ui.luts.LutLibraryScreen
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
    const val TEMPLATES = "templates/{sessionId}"
    const val COLLAGE = "collage/{sessionId}/{collageId}"
    const val TEMPLATE_LIBRARY = "template-library"

    fun templates(sessionId: String) = "templates/$sessionId"
    fun collage(sessionId: String, collageId: String) = "collage/$sessionId/$collageId"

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
                onPickTemplate = { nav.navigate(Routes.templates(it)) },
                onOpenCollage = { sessionId, collageId -> nav.navigate(Routes.collage(sessionId, collageId)) },
            )
        }
        composable(Routes.TEMPLATES, arguments = listOf(navArgument("sessionId") { type = NavType.StringType })) { entry ->
            val sessionId = checkNotNull(entry.arguments?.getString("sessionId"))
            TemplatePickerScreen(
                app = app,
                sessionId = sessionId,
                onBack = { nav.popBackStack() },
                // Thay màn chọn mẫu bằng màn ghép: Back từ màn ghép về thẳng màn Buổi.
                onCreated = { nav.navigate(Routes.collage(sessionId, it)) { popUpTo(Routes.TEMPLATES) { inclusive = true } } },
            )
        }
        composable(
            Routes.COLLAGE,
            arguments = listOf(
                navArgument("sessionId") { type = NavType.StringType },
                navArgument("collageId") { type = NavType.StringType },
            ),
        ) {
            CollageEditorScreen(app = app, onBack = { nav.popBackStack() })
        }
        composable(Routes.TEMPLATE_LIBRARY) {
            TemplateLibraryScreen(app = app, onBack = { nav.popBackStack() })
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
            EditorScreen(app = app, onBack = { nav.popBackStack() }, onOpenLuts = { nav.navigate(Routes.LUTS) })
        }
        composable(Routes.LUTS) {
            LutLibraryScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(app = app, onBack = { nav.popBackStack() }, onLuts = { nav.navigate(Routes.LUTS) },
                onTemplates = { nav.navigate(Routes.TEMPLATE_LIBRARY) },
            )
        }
    }
}
