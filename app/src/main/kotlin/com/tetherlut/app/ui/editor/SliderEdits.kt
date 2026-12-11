package com.tetherlut.app.ui.editor

import com.tetherlut.edit.Adjust

/**
 * Máy trạng thái ghi chỉnh của các thanh kéo (R2: một mục lịch sử cho mỗi thao tác), không dùng kiểu Android.
 * Mỗi thao tác được khóa theo (khuôn mặt hoặc null = "Tất cả", mục chỉnh) (R4).
 *
 * Thứ tự callback thật (detector của AdjustSlider nghe ở pass Initial, trước Slider ở pass Main):
 * - chạm xuống → [pressed];
 * - nhả một lần chạm đứng yên → [tapReleased], rồi Slider gọi [change] (nhảy tới chỗ chạm) và [finish];
 * - kéo → [change]… rồi [finish];
 * - lần nhả thứ hai của chạm 2 lần → [reset] (detector consume lần nhả nên Slider thường không gọi gì thêm;
 *   nếu vẫn gọi [change]/[finish] thì bị bỏ qua tới lần [pressed] sau).
 *
 * Một lần chạm đơn được ghi trễ ([Action.CommitLater]): người gọi đợi quá thời gian chạm 2 lần rồi gọi [fire].
 * Nếu đó là lần chạm đầu của chạm 2 lần, [reset] hủy nó, nên chạm 2 lần không để lại giá trị người dùng không chọn.
 */
class SliderEdits {
    sealed interface Action {
        data class Commit(val adjust: Adjust, val value: Float, val subject: Int? = null) : Action
        data class CommitLater(val token: Int, val adjust: Adjust, val value: Float, val subject: Int? = null) : Action
        data class Reset(val adjust: Adjust, val subject: Int? = null) : Action
    }

    private data class Pending(val adjust: Adjust, val value: Float, val subject: Int?)

    private var pending: Pending? = null
    private var tap = false
    private var ignoring = false
    private var delayed: Action.CommitLater? = null
    private var nextToken = 0

    fun pressed() {
        pending = null
        tap = false
        ignoring = false
    }

    fun tapReleased() {
        tap = true
    }

    /** false = bị bỏ qua (Slider đổi giá trị sau khi đã chạm 2 lần trong cùng thao tác): không cập nhật xem trước. */
    fun change(a: Adjust, v: Float, subject: Int? = null): Boolean {
        if (ignoring) return false
        pending = Pending(a, v, subject)
        return true
    }

    fun finish(): List<Action> {
        val p = pending
        val wasTap = tap
        pending = null
        tap = false
        if (ignoring || p == null) return emptyList()
        val out = flush()
        return if (wasTap) {
            val d = Action.CommitLater(++nextToken, p.adjust, p.value, p.subject)
            delayed = d
            out + d
        } else {
            out + Action.Commit(p.adjust, p.value, p.subject)
        }
    }

    fun reset(a: Adjust, subject: Int? = null): List<Action> {
        pending = null
        tap = false
        ignoring = true
        val d = delayed
        val before = if (d != null && d.adjust == a && d.subject == subject) {
            delayed = null // Lần chạm đầu của chạm 2 lần: không ghi.
            emptyList()
        } else {
            flush()
        }
        return before + Action.Reset(a, subject)
    }

    /** Hết thời gian chờ của [token]: trả lần ghi trễ nếu nó vẫn đang chờ. */
    fun fire(token: Int): List<Action> {
        val d = delayed?.takeIf { it.token == token } ?: return emptyList()
        delayed = null
        return listOf(Action.Commit(d.adjust, d.value, d.subject))
    }

    /** Ghi ngay lần chạm đang chờ (trước một thay đổi khác, khi chuyển ảnh/khuôn mặt hoặc rời màn hình). */
    fun flush(): List<Action> {
        val d = delayed ?: return emptyList()
        delayed = null
        return listOf(Action.Commit(d.adjust, d.value, d.subject))
    }
}
