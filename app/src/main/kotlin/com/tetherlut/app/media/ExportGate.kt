package com.tetherlut.app.media

import kotlinx.coroutines.sync.Mutex

/** Một lần xuất nặng (ảnh đơn hoặc ảnh ghép) tại một thời điểm cho cả app: ngân sách bộ nhớ tính lúc chạy. */
object ExportGate {
    val mutex = Mutex()
}
