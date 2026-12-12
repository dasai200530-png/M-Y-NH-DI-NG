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
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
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
 */
class DriveAuth(
    private val context: Context,
    private val stateFile: File,
    private val log: (String) -> Unit,
) : TokenSource {
    private val client get() = Identity.getAuthorizationClient(context)
    private val _signedIn = MutableStateFlow(readFlag("signedIn"))

    /** Đã đăng nhập (bền qua lần mở app); false khi token báo cần đăng nhập lại. */
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    /** Cần đăng nhập lại: từng đăng nhập nhưng lần lấy token gần nhất đòi người dùng thao tác. */
    private val _needsReauth = MutableStateFlow(readFlag("needsReauth"))
    val needsReauth: StateFlow<Boolean> = _needsReauth.asStateFlow()

    @Volatile private var lastToken: String? = null

    private val request: AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_FILE))).build()

    override suspend fun token(forceRefresh: Boolean): String {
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
        setSigned(true)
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
    fun completeSignIn(data: Intent?) {
        accept(client.getAuthorizationResultFromIntent(data))
    }

    /** Quên đăng nhập cục bộ; xóa token đệm của Google Play services nếu có. */
    suspend fun signOut() {
        clearCached()
        setSigned(false)
    }

    private fun accept(result: AuthorizationResult) {
        val token = result.accessToken
        if (token.isNullOrEmpty()) throw DriveError.NeedsSignIn()
        lastToken = token
        setSigned(true)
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

    private fun needsSignIn(): DriveError {
        if (_signedIn.value) persist(signed = false, reauth = true)
        return DriveError.NeedsSignIn()
    }

    private fun setSigned(value: Boolean) = persist(signed = value, reauth = false)

    private fun persist(signed: Boolean, reauth: Boolean) {
        if (_signedIn.value == signed && _needsReauth.value == reauth) return
        _signedIn.value = signed
        _needsReauth.value = reauth
        try {
            AtomicFiles.writeText(stateFile, "{\"signedIn\":$signed,\"needsReauth\":$reauth}")
        } catch (e: Exception) {
            log("Drive: không ghi được trạng thái đăng nhập: ${e.javaClass.simpleName}")
        }
    }

    private fun readFlag(key: String): Boolean = try {
        stateFile.exists() && (Json.parseToJsonElement(stateFile.readText()) as JsonObject)[key]
            ?.jsonPrimitive?.booleanOrNull == true
    } catch (e: Exception) {
        false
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
    addOnCanceledListener { cont.cancel() }
}
