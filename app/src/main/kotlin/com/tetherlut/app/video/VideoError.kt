package com.tetherlut.app.video

/** Lỗi dựng video có thông báo tiếng Việt cho người dùng. */
class VideoError(val messageVi: String) : Exception(messageVi)
