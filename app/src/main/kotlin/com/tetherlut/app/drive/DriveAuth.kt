package com.tetherlut.app.drive

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.drive.DriveError
import com.tetherlut.edit.drive.TokenSource
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Xác thực Google Drive bằng Google Identity `AuthorizationClient` (scope `drive.file`).
 * Token chỉ nằm trong bộ nhớ và header `Authorization`; không bao giờ ghi log hay vào thông báo lỗi.
 *
 * `AuthorizationClient` ở play-services-auth 21.3.0 không có `clearToken`/`revokeAccess`: làm mới token dùng
 * `GoogleAuthUtil.clearToken`, còn đăng xuất chỉ quên trạng thái cục bộ (quyền còn trong tài khoản Google).
 *
 * Mọi đọc/ghi `auth.json` chạy trên IO (đọc ban đầu ở nền; các StateFlow bắt đầu false rồi cập nhật), ghi tuần tự
 * qua [mutex]. Chỉ [beginSignIn]/[completeSignIn] thành công mới đặt "đã đăng nhập"; [token] không tự đăng nhập lại.
 */
class DriveAuth(
    private val context: Context,
    private val stateFile: File,
    private val log: (String) -> Unit,
) : TokenSource {
    private val client get() = Identity.getAuthorizationClient(context)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val state = MutableStateFlow(AuthState())
    private val mutex = Mutex()
    private val loaded = ioScope.async { mutex.withLock { state.value = readState() } }

    /** Đã đăng nhập (bền qua lần mở app). */
    val signedIn: StateFlow<Boolean> = state.map { it.signedIn }.stateIn(ioScope, SharingStarted.Eagerly, false)

    /** Cần đăng nhập lại: từng đăng nhập nhưng Google đòi người dùng thao tác. */
    val needsReauth: StateFlow<Boolean> = state.map { it.needsReauth }.stateIn(ioScope, SharingStarted.Eagerly, false)

    @Volatile private var lastToken: String? = null

    private val request: AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_FILE))).build()

    override suspend fun token(forceRefresh: Boolean): String {
        loaded.await()
        if (!state.value.mayRequestToken()) throw DriveError.NeedsSignIn()
        if (forceRefresh) clearCached()
        val result = try {
            client.authorize(request).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            log("Drive: lấy token lỗi ApiException mã ${e.statusCode}")
            throw if (e.statusCode in NETWORK_CODES) DriveError.Network() else needsSignIn()
        } catch (e: Exception) {
            log("Drive: lấy token lỗi ${e.javaClass.simpleName}")
            throw DriveError.Network()
        }
        val token = result.accessToken
        if (result.hasResolution() || token.isNullOrEmpty()) throw needsSignIn()
        lastToken = token
        return token
    }

    /** null = đã có quyền (đã đánh dấu đăng nhập); khác null = mở PendingIntent để người dùng đồng ý. */
    suspend fun beginSignIn(): PendingIntent? {
        val result = client.authorize(request).await()
        if (result.hasResolution()) return result.pendingIntent
        accept(result)
        return null
    }

    /** Xử lý kết quả của PendingIntent; ném [ApiException] khi lỗi (mã 10 = chưa đăng ký app). */
    suspend fun completeSignIn(data: Intent?) {
        accept(client.getAuthorizationResultFromIntent(data))
    }

    /** Chờ `auth.json` nạp xong (và [signedIn]/[needsReauth] đã phản ánh nó) trước khi quyết định theo trạng thái đăng nhập. */
    suspend fun awaitLoaded() {
        loaded.await()
        // Đọc lại state.value trong điều kiện: nếu trạng thái đổi giữa chừng, vẫn chờ tới giá trị mới nhất, không treo.
        signedIn.first { it == state.value.signedIn }
        needsReauth.first { it == state.value.needsReauth }
    }

    /** Drive báo 401 vẫn còn sau khi làm mới token: ghi bền "cần đăng nhập lại" cho đến khi người dùng đăng nhập lại. */
    suspend fun markNeedsReauth() {
        update { it.afterNeedsSignIn() }
    }

    /** Quên đăng nhập cục bộ; xóa token đệm của Google Play services nếu có. */
    suspend fun signOut() {
        clearCached()
        update { it.afterSignOut() }
    }

    private suspend fun accept(result: AuthorizationResult) {
        val token = result.accessToken
        if (token.isNullOrEmpty()) throw DriveError.NeedsSignIn()
        lastToken = token
        update { it.afterSignIn() }
    }

    private suspend fun clearCached() {
        val t = lastToken ?: return
        lastToken = null
        withContext(Dispatchers.IO) {
            try {
                GoogleAuthUtil.clearToken(context, t)
            } catch (e: Exception) {
                log("Drive: clearToken lỗi ${e.javaClass.simpleName}")
            }
        }
    }

    private suspend fun needsSignIn(): DriveError {
        update { it.afterNeedsSignIn() }
        return DriveError.NeedsSignIn()
    }

    /** Đổi trạng thái và ghi `auth.json` (IO, tuần tự: lần ghi cuối thắng). */
    private suspend fun update(change: (AuthState) -> AuthState) {
        loaded.await()
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val next = change(state.value)
                if (next == state.value) return@withLock
                state.value = next
                try {
                    AtomicFiles.writeText(
                        stateFile,
                        "{\"signedIn\":${next.signedIn},\"needsReauth\":${next.needsReauth}}",
                    )
                } catch (e: Exception) {
                    log("Drive: không ghi được trạng thái đăng nhập: ${e.javaClass.simpleName}")
                }
            }
        }
    }

    private fun readState(): AuthState = try {
        if (!stateFile.exists()) {
            AuthState()
        } else {
            val o = Json.parseToJsonElement(stateFile.readText()) as JsonObject
            AuthState(
                signedIn = o["signedIn"]?.jsonPrimitive?.booleanOrNull == true,
                needsReauth = o["needsReauth"]?.jsonPrimitive?.booleanOrNull == true,
            )
        }
    } catch (e: Exception) {
        AuthState()
    }

    companion object {
        const val DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"

        /** `CommonStatusCodes.DEVELOPER_ERROR`: app chưa đăng ký OAuth client (tên gói + SHA-1). */
        const val DEVELOPER_ERROR = 10

        // NETWORK_ERROR 7, INTERNAL_ERROR 8, TIMEOUT 15, CANCELED 16 (tạm thời): thử lại được, không đòi đăng nhập.
        private val NETWORK_CODES = setOf(7, 8, 15, 16)
    }
}

/** Bọc [Task] của Google Play services thành hàm treo (không thêm kotlinx-coroutines-play-services). */
private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { if (cont.isActive) cont.resume(it) }
    addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    // Task bị Google hủy không phải là hủy coroutine của người gọi: báo như lỗi mạng tạm thời.
    addOnCanceledListener { if (cont.isActive) cont.resumeWithException(IOException("task cancelled")) }
}
