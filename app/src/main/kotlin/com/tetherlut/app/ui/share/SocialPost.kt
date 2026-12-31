package com.tetherlut.app.ui.share

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.tetherlut.app.TetherApp

/**
 * Các app để đăng. [packages] thử lần lượt (TikTok có hai bản theo vùng). Tên gói phải khớp `queries` trong manifest, nếu
 * không Android giấu app đó đi.
 */
enum class SocialApp(val labelVi: String, val packages: List<String>, val photo: Boolean = true, val video: Boolean = true) {
    FACEBOOK("Facebook", listOf("com.facebook.katana")),
    INSTAGRAM("Instagram", listOf("com.instagram.android")),
    TIKTOK("TikTok", listOf("com.ss.android.ugc.trill", "com.zhiliaoapp.musically")),
    ZALO("Zalo", listOf("com.zing.zalo")),
    THREADS("Threads", listOf("com.instagram.barcelona")),
    MESSENGER("Messenger", listOf("com.facebook.orca")),
    YOUTUBE("YouTube", listOf("com.google.android.youtube"), photo = false),
    ;

    fun takes(media: PostMedia): Boolean = if (media.video) video else photo
}

/** Thứ sẽ đăng: các tệp đã lưu trong thư viện máy, toàn ảnh hoặc toàn video. */
data class PostMedia(val uris: List<String>, val video: Boolean = false) {
    val labelVi: String get() = if (video) "video" else if (uris.size == 1) "ảnh" else "${uris.size} ảnh"
}

/**
 * Đăng lên mạng xã hội: mở thẳng app với ảnh hay video đã nạp sẵn, chú thích chép vào bộ nhớ tạm để dán. Không giữ tài
 * khoản hay mật khẩu nào; nút Đăng cuối cùng vẫn do người dùng bấm trong app đó.
 */
object SocialPost {
    private const val FILE = "social_post"
    private const val KEY_CAPTION = "caption"
    private const val MAX_CAPTION = 2200

    /** App có trên máy và nhận được [media], kèm gói sẽ mở. */
    fun installed(context: Context, media: PostMedia): List<Pair<SocialApp, String>> = SocialApp.entries.filter { it.takes(media) }
        .mapNotNull { a -> a.packages.firstOrNull { has(context, it) }?.let { a to it } }

    private fun has(context: Context, pkg: String): Boolean = try {
        context.packageManager.getApplicationInfo(pkg, 0).enabled
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun icon(context: Context, pkg: String): Bitmap? =
        runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(144, 144) }.getOrNull()

    /** Chú thích lần trước, để khỏi gõ lại hashtag. */
    fun lastCaption(context: Context): String = prefs(context).getString(KEY_CAPTION, "").orEmpty()

    /** Mở app [pkg] ([name] để báo lỗi), hoặc bảng chọn của Android khi null. */
    fun post(context: Context, app: TetherApp, media: PostMedia, caption: String, name: String?, pkg: String?) {
        if (media.uris.isEmpty()) return
        val text = caption.trim().take(MAX_CAPTION)
        prefs(context).edit().putString(KEY_CAPTION, text).apply()
        if (text.isNotEmpty()) {
            runCatching { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Chú thích", text)) }
            // Android 13 trở lên tự báo đã chép.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Toast.makeText(context, "Đã chép chú thích, dán vào ô viết bài", Toast.LENGTH_LONG).show()
            }
        }
        val send = SendIntents.media(media.uris, if (media.video) "video/*" else "image/*", text)
        if (pkg != null) {
            try {
                context.startActivity(send.setPackage(pkg))
                app.log("UI: mở $name để đăng ${media.uris.size} mục")
                return
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(context, "$name không nhận ${media.labelVi} theo cách này, chọn app khác", Toast.LENGTH_LONG).show()
            } catch (e: SecurityException) {
                app.log("UI: mở $name để đăng lỗi ${e.javaClass.simpleName}")
            }
            send.setPackage(null)
        }
        SendIntents.choose(context, app, send, "Đăng ${media.labelVi}")
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}

/** Bảng "Đăng": chú thích rồi chọn app. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SocialPostSheet(app: TetherApp, media: PostMedia, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val apps = remember(media) { SocialPost.installed(context, media).map { (a, pkg) -> PostChoice(a.labelVi, pkg, SocialPost.icon(context, pkg)) } }
    var caption by remember { mutableStateOf(SocialPost.lastCaption(context)) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SocialPostForm(media, caption, { caption = it }, apps) { choice ->
            SocialPost.post(context, app, media, caption, choice?.name, choice?.pkg)
            onDismiss()
        }
    }
}

internal class PostChoice(val name: String, val pkg: String, val icon: Bitmap?)

/** Phần trong của bảng Đăng; tách ra để thử được ngoài cửa sổ nổi. [onPick] null = bảng chọn của Android. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SocialPostForm(media: PostMedia, caption: String, onCaption: (String) -> Unit, apps: List<PostChoice>, onPick: (PostChoice?) -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Đăng ${media.labelVi}", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            caption, onCaption,
            label = { Text("Chú thích, hashtag") },
            minLines = 2, maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (a in apps) AppButton(a.name, { onPick(a) }) {
                if (a.icon != null) Image(a.icon.asImageBitmap(), null, Modifier.size(48.dp))
                else Text(a.name.take(1), style = MaterialTheme.typography.titleLarge)
            }
            AppButton("App khác", { onPick(null) }) { Icon(Icons.Filled.MoreHoriz, null, Modifier.size(32.dp)) }
        }
        if (apps.isEmpty()) Text("Máy chưa cài app mạng xã hội nào quen thuộc, bấm App khác để xem hết.", style = MaterialTheme.typography.bodySmall)
        Text(
            "App mở ra với ${media.labelVi} có sẵn, chú thích đã chép: giữ vào ô viết bài, chọn Dán, rồi bấm Đăng. " +
                "TetherLUT không đăng thay và không biết tài khoản của bạn.",
            style = MaterialTheme.typography.bodySmall, color = quiet,
        )
        if (!media.video && media.uris.size > 10) {
            Text("Instagram và TikTok có thể chỉ nhận một phần khi gửi quá nhiều ảnh một lúc.", style = MaterialTheme.typography.bodySmall, color = quiet)
        }
    }
}

@Composable
private fun AppButton(name: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Column(
        Modifier.width(76.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { icon() }
        Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
