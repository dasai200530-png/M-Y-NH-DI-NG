package com.tetherlut.edit.ai

import kotlinx.serialization.Serializable

@Serializable
data class AiConfig(
    val suggestModel: String = DEFAULT_SUGGEST_MODEL,
    val imageModel: String = DEFAULT_IMAGE_MODEL,
    val monthlyLimit: Int = 100,
) {
    /** Blank model names fall back to the defaults; the monthly limit is clamped to 1..10000. */
    fun sanitized(): AiConfig = AiConfig(
        suggestModel = suggestModel.trim().ifEmpty { DEFAULT_SUGGEST_MODEL },
        imageModel = imageModel.trim().ifEmpty { DEFAULT_IMAGE_MODEL },
        monthlyLimit = monthlyLimit.coerceIn(1, 10000),
    )

    companion object {
        const val DEFAULT_SUGGEST_MODEL = "gemini-2.5-flash"
        const val DEFAULT_IMAGE_MODEL = "gemini-2.5-flash-image"
    }
}
