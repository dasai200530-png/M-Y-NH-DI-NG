package com.tetherlut.app.drive

/**
 * Trạng thái đăng nhập Drive (thuần, kiểm thử được). Chỉ đăng nhập thật (Settings) mới đặt `signedIn = true`;
 * lấy token ở nền không bao giờ tự đăng nhập lại, nên đăng xuất không bị hoàn tác.
 */
data class AuthState(val signedIn: Boolean = false, val needsReauth: Boolean = false) {
    /** Có được hỏi Google lấy token (nền) không: chỉ khi đang đăng nhập. */
    fun mayRequestToken(): Boolean = signedIn

    fun afterSignIn() = AuthState(signedIn = true, needsReauth = false)

    fun afterSignOut() = AuthState(signedIn = false, needsReauth = false)

    /** Google đòi người dùng thao tác: từ đăng nhập → "cần đăng nhập lại"; còn lại giữ nguyên. */
    fun afterNeedsSignIn() = if (signedIn) AuthState(signedIn = false, needsReauth = true) else this
}
