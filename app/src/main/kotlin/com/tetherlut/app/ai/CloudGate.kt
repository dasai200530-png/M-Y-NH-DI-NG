package com.tetherlut.app.ai

import com.tetherlut.edit.ai.UsageCounter
import kotlinx.coroutines.flow.StateFlow

sealed interface GateResult {
    data object Ok : GateResult
    data object NoKey : GateResult
    data object Offline : GateResult
    data class OverLimit(val used: Int, val limit: Int) : GateResult
}

/** Quyết định nút cloud có bấm được không. Thứ tự: chưa có khóa → mất mạng → chạm giới hạn tháng. */
class CloudGate(
    private val secret: SecretStore,
    private val store: AiStore,
    private val online: StateFlow<Boolean>,
    private val today: () -> String,
) {
    fun check(): GateResult {
        if (secret.read().isNullOrBlank()) return GateResult.NoKey
        if (!online.value) return GateResult.Offline
        val limit = store.config().monthlyLimit
        val day = today()
        val used = UsageCounter.view(store.usage.value, day).monthCount
        return if (UsageCounter.overLimit(store.usage.value, day, limit)) GateResult.OverLimit(used, limit) else GateResult.Ok
    }

    /** Lý do làm mờ nút; `null` khi nút bấm được (kể cả khi chạm giới hạn: khi đó hỏi lại thay vì làm mờ). */
    fun disabledReason(): String? = when (check()) {
        GateResult.NoKey -> "Chưa nhập khóa API Gemini (Cài đặt → AI)"
        GateResult.Offline -> "Không có mạng"
        else -> null
    }
}
