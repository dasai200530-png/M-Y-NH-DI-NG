package com.tetherlut.app.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.photos.PhotosScreen
import com.tetherlut.app.ui.status.TopStatusStrip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.tetherlut.app.ui.collage.CollageEditorScreen
import com.tetherlut.app.ui.collage.TemplatePickerScreen
import com.tetherlut.app.ui.editor.EditorScreen
import com.tetherlut.app.ui.templates.TemplateLibraryScreen
import com.tetherlut.app.ui.luts.LutLibraryScreen
import com.tetherlut.app.ui.session.SessionScreen
import com.tetherlut.app.ui.sessions.SessionsScreen
import com.tetherlut.app.ui.settings.SettingsScreen
import com.tetherlut.app.ui.share.ClientPickScreen
import com.tetherlut.app.ui.share.QrScreen
import com.tetherlut.app.ui.remote.RemoteCameraScreen
import com.tetherlut.app.ui.remote.RemoteControlScreen
import com.tetherlut.app.ui.remote.RemoteHomeScreen
import com.tetherlut.app.ui.remote.TetheredCameraScreen
import com.tetherlut.app.ui.tablet.TabletScreen
import com.tetherlut.app.ui.film.FilmScreen
import com.tetherlut.app.ui.video.VideoScreen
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
    const val PICK = "pick/{sessionId}"
    const val VIDEO = "video/{sessionId}"
    const val FILM = "film/{sessionId}"
    const val VIDEO_TEMPLATES = "video-templates"
    const val VIDEO_TEMPLATE = "video-template/{templateId}"
    const val QR = "qr/{sessionId}/{shareId}"
    const val TABLET = "tablet"
    const val PHOTOS = "photos/{sessionId}"
    const val REMOTE = "remote"
    const val REMOTE_CAMERA = "remote/camera"
    const val REMOTE_SONY = "remote/sony"
    const val REMOTE_CONTROL = "remote/control"

    fun photos(sessionId: String) = "photos/$sessionId"

    fun pick(sessionId: String) = "pick/$sessionId"
    fun video(sessionId: String) = "video/$sessionId"
    fun film(sessionId: String) = "film/$sessionId"
    fun videoTemplate(templateId: String) = "video-template/$templateId"
    fun qr(sessionId: String, shareId: String) = "qr/$sessionId/$shareId"

    fun templates(sessionId: String) = "templates/$sessionId"
    fun collage(sessionId: String, collageId: String) = "collage/$sessionId/$collageId"

    fun session(id: String) = "session/$id"
    fun editor(sessionId: String, photoId: String, target: EditTarget) = "editor/$sessionId/$photoId?target=${target.name}"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppNav(app: TetherApp) {
    val nav = rememberNavController()
    val current by nav.currentBackStackEntryAsState()
    val tab = MainTab.forRoute(current?.destination?.route)
    val scope = rememberCoroutineScope()
    Scaffold(
        topBar = { if (tab != null) TopStatusStrip(app) },
        bottomBar = {
            if (tab != null) {
                MainBottomBar(selected = tab, onSelect = { t -> scope.launch { openTab(app, nav, t) } })
            }
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { outer ->
        // Thanh dưới đã chừa chỗ cho thanh điều hướng của hệ thống: các màn bên trong không chừa thêm lần nữa.
        AppNavHost(app, nav, Modifier.padding(outer).consumeWindowInsets(outer))
    }
}

@Composable
private fun AppNavHost(app: TetherApp, nav: NavHostController, modifier: Modifier) {
    NavHost(navController = nav, startDestination = Routes.SESSIONS, modifier = modifier) {
        composable(Routes.SESSIONS) {
            SessionsScreen(
                app = app,
                onOpen = { nav.navigate(Routes.session(it)) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
                onTablet = { nav.navigate(Routes.TABLET) },
            )
        }
        composable(Routes.SESSION, arguments = listOf(navArgument("sessionId") { type = NavType.StringType })) {
            SessionScreen(
                app = app,
                onEdit = { sessionId, photoId, target -> nav.navigate(Routes.editor(sessionId, photoId, target)) },
                onPickTemplate = { nav.navigate(Routes.templates(it)) },
                onOpenCollage = { sessionId, collageId -> nav.navigate(Routes.collage(sessionId, collageId)) },
                onPickClient = { nav.navigate(Routes.pick(it)) },
                onVideo = { nav.navigate(Routes.video(it)) },
                onFilm = { nav.navigate(Routes.film(it)) },
                onOpenQr = { sessionId, shareId -> nav.navigate(Routes.qr(sessionId, shareId)) },
                onTablet = { nav.navigate(Routes.TABLET) },
                onRemote = { nav.navigate(Routes.REMOTE) },
            )
        }
        composable(Routes.PICK, arguments = listOf(navArgument("sessionId") { type = NavType.StringType })) {
            ClientPickScreen(
                app = app,
                onBack = { nav.popBackStack() },
                // Thay màn chọn bằng màn QR: Xong/Back về thẳng màn Buổi.
                onCreated = { sessionId, shareId ->
                    nav.navigate(Routes.qr(sessionId, shareId)) { popUpTo(Routes.PICK) { inclusive = true } }
                },
            )
        }
        composable(Routes.VIDEO, arguments = listOf(navArgument("sessionId") { type = NavType.StringType })) {
            VideoScreen(
                app = app,
                onBack = { nav.popBackStack() },
                onOpenQr = { sessionId, shareId -> nav.navigate(Routes.qr(sessionId, shareId)) },
                onManageTemplates = { nav.navigate(Routes.VIDEO_TEMPLATES) },
            )
        }
        composable(Routes.FILM, arguments = listOf(navArgument("sessionId") { type = NavType.StringType })) {
            FilmScreen(
                app = app,
                onBack = { nav.popBackStack() },
                onOpenLuts = { nav.navigate(Routes.LUTS) },
                onOpenQr = { sessionId, shareId -> nav.navigate(Routes.qr(sessionId, shareId)) },
            )
        }
        composable(Routes.VIDEO_TEMPLATES) {
            com.tetherlut.app.ui.video.VideoTemplatesScreen(
                app = app,
                onBack = { nav.popBackStack() },
                onEdit = { id -> nav.navigate(Routes.videoTemplate(id)) },
            )
        }
        composable(Routes.VIDEO_TEMPLATE, arguments = listOf(navArgument("templateId") { type = NavType.StringType })) {
            com.tetherlut.app.ui.video.TemplateEditorScreen(onBack = { nav.popBackStack() })
        }
        composable(
            Routes.QR,
            arguments = listOf(
                navArgument("sessionId") { type = NavType.StringType },
                navArgument("shareId") { type = NavType.StringType },
            ),
        ) { entry ->
            QrScreen(
                app = app,
                sessionId = checkNotNull(entry.arguments?.getString("sessionId")),
                shareId = checkNotNull(entry.arguments?.getString("shareId")),
                onDone = { nav.popBackStack() },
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
        composable(Routes.TABLET) {
            TabletScreen(app = app, onBack = { nav.popBackStack() })
        }
        composable(Routes.REMOTE) {
            RemoteHomeScreen(
                onBack = { nav.popBackStack() },
                onCamera = { nav.navigate(Routes.REMOTE_CAMERA) },
                onTether = { nav.navigate(Routes.REMOTE_SONY) },
                onControl = { nav.navigate(Routes.REMOTE_CONTROL) },
            )
        }
        composable(Routes.REMOTE_CAMERA) { RemoteCameraScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.REMOTE_SONY) { TetheredCameraScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.REMOTE_CONTROL) { RemoteControlScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.LUTS) {
            LutLibraryScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(app = app, onBack = { nav.popBackStack() }, onLuts = { nav.navigate(Routes.LUTS) },
                onTemplates = { nav.navigate(Routes.TEMPLATE_LIBRARY) },
            )
        }
        composable(Routes.PHOTOS, arguments = listOf(navArgument("sessionId") { type = NavType.StringType })) { entry ->
            PhotosScreen(
                app = app,
                sessionId = checkNotNull(entry.arguments?.getString("sessionId")),
                onEdit = { sessionId, photoId, target -> nav.navigate(Routes.editor(sessionId, photoId, target)) },
            )
        }
    }
}

/** Mở một tab của thanh dưới; các tab gắn với Buổi dùng Buổi đang mở (tự tạo nếu chưa có). */
private suspend fun openTab(app: TetherApp, nav: NavHostController, tab: MainTab) {
    val route = when (tab) {
        MainTab.KHACH -> Routes.SESSIONS
        MainTab.CAI_DAT -> Routes.SETTINGS
        MainTab.CHUP -> Routes.session(activeSession(app))
        MainTab.ANH -> Routes.photos(activeSession(app))
        MainTab.GUI -> Routes.pick(activeSession(app))
    }
    if (route == Routes.SESSIONS) {
        // Màn Khách là gốc: quay về đó thay vì mở chồng thêm.
        nav.popBackStack(Routes.SESSIONS, inclusive = false)
        return
    }
    nav.navigate(route) {
        // Giữ màn Khách làm gốc: Back từ một tab luôn về danh sách khách, không chồng nhiều màn.
        popUpTo(Routes.SESSIONS) { inclusive = false }
    }
}

private suspend fun activeSession(app: TetherApp): String =
    withContext(Dispatchers.IO) { app.repository.activeSessionId() }
