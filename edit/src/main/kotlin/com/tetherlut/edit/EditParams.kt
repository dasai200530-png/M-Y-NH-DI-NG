package com.tetherlut.edit

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class Adjust(val min: Float, val max: Float, val default: Float, val labelVi: String) {
    LUT_STRENGTH(0f, 100f, 100f, "Cường độ LUT"),
    EXPOSURE(-100f, 100f, 0f, "Phơi sáng"),
    CONTRAST(-100f, 100f, 0f, "Tương phản"),
    HIGHLIGHTS(-100f, 100f, 0f, "Vùng sáng"),
    SHADOWS(-100f, 100f, 0f, "Vùng tối"),
    TEMPERATURE(-100f, 100f, 0f, "Nhiệt độ màu"),
    TINT(-100f, 100f, 0f, "Tông màu"),
    SATURATION(-100f, 100f, 0f, "Độ bão hòa"),
    VIBRANCE(-100f, 100f, 0f, "Độ rực"),
    SHARPNESS(0f, 100f, 0f, "Độ nét"),
    NOISE_REDUCTION(0f, 100f, 0f, "Giảm nhiễu"),
}

@Serializable
sealed interface LutRef {
    @Serializable
    @SerialName("use")
    data class Use(val id: String) : LutRef

    @Serializable
    @SerialName("none")
    data object None : LutRef
}

/** One editing level. A null lutId / missing value means "inherit from the level above". */
@Serializable
data class EditLayer(
    val lutId: LutRef? = null,
    val values: Map<Adjust, Float> = emptyMap(),
) {
    fun with(adjust: Adjust, value: Float): EditLayer =
        if (value.isNaN()) this else copy(values = values + (adjust to value.coerceIn(adjust.min, adjust.max)))

    fun without(adjust: Adjust): EditLayer = copy(values = values - adjust)

    fun withLut(ref: LutRef?): EditLayer = copy(lutId = ref)

    val isEmpty: Boolean get() = lutId == null && values.isEmpty()
}

data class EditParams(val lutId: String?, val values: Map<Adjust, Float>) {
    operator fun get(a: Adjust): Float = values[a] ?: a.default

    companion object {
        val DEFAULT = EditParams(null, emptyMap())
    }
}

/** Later layers override earlier ones, per item. */
fun resolve(vararg layers: EditLayer): EditParams {
    var lutId: String? = null
    val values = mutableMapOf<Adjust, Float>()
    for (layer in layers) {
        when (val ref = layer.lutId) {
            is LutRef.Use -> lutId = ref.id
            LutRef.None -> lutId = null
            null -> Unit
        }
        values.putAll(layer.values)
    }
    return EditParams(lutId, values)
}

val EditJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
}
