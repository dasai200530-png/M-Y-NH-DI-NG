package com.tetherlut.edit.ai

import kotlinx.serialization.Serializable

@Serializable
data class AiConfig(
    val suggestModel: String = DEFAULT_SUGGEST_MODEL,
    val imageModel: String = DEFAULT_IMAGE_MODEL,
    val monthlyLimit: Int = 100,
) {
    /**
     * Blank model names fall back to the defaults; the monthly limit is clamped to 1..10000.
     * The old 2.5 defaults only work for keys that used them before, so they are moved to the current defaults.
     */
    fun sanitized(): AiConfig = AiConfig(
        suggestModel = suggestModel.trim().let { if (it.isEmpty() || it == LEGACY_SUGGEST_MODEL) DEFAULT_SUGGEST_MODEL else it },
        imageModel = imageModel.trim().let { if (it.isEmpty() || it == LEGACY_IMAGE_MODEL) DEFAULT_IMAGE_MODEL else it },
        monthlyLimit = monthlyLimit.coerceIn(1, 10000),
    )

    companion object {
        const val DEFAULT_SUGGEST_MODEL = "gemini-3.6-flash"
        const val DEFAULT_IMAGE_MODEL = "gemini-3.1-flash-lite-image"
        const val LEGACY_SUGGEST_MODEL = "gemini-2.5-flash"
        const val LEGACY_IMAGE_MODEL = "gemini-2.5-flash-image"
    }
}
