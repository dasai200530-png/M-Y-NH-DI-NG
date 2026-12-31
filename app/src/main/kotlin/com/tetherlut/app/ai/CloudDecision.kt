package com.tetherlut.app.ai

/** Quyết định trước một lần gọi cloud, từ kết quả [GateResult] (thuần, kiểm thử trên JVM). */
sealed interface CloudDecision {
    data object Proceed : CloudDecision

    /** Chạm giới hạn tháng: hỏi "Vẫn gọi?" trước. */
    data class Ask(val used: Int, val limit: Int) : CloudDecision

    /** Không gọi được (chưa có khóa / mất mạng); [reason] là lời báo tiếng Việt. */
    data class Block(val reason: String) : CloudDecision

    companion object {
        fun of(g: GateResult, confirmedLimit: Boolean): CloudDecision = when (g) {
            GateResult.Ok -> Proceed
            GateResult.NoKey -> Block(SuggestionRunner.GATE_NO_KEY)
            GateResult.Offline -> Block(SuggestionRunner.GATE_OFFLINE)
            is GateResult.OverLimit -> if (confirmedLimit) Proceed else Ask(g.used, g.limit)
        }
    }
}
