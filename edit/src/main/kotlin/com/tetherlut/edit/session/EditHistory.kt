package com.tetherlut.edit.session

import com.tetherlut.edit.EditLayer
import kotlinx.serialization.Serializable

private const val MAX_STATES = 200

@Serializable
data class EditHistory(val states: List<EditLayer> = emptyList(), val index: Int = -1) {
    val canUndo: Boolean get() = index > 0
    val canRedo: Boolean get() = index < states.size - 1

    /** Adds a state after the current one, dropping any redo branch and the oldest states beyond the cap. */
    fun push(layer: EditLayer): EditHistory {
        val kept = states.take(index + 1) + layer
        val trimmed = if (kept.size > MAX_STATES) kept.drop(kept.size - MAX_STATES) else kept
        return EditHistory(trimmed, trimmed.size - 1)
    }

    fun undo(): Pair<EditHistory, EditLayer>? =
        if (canUndo) copy(index = index - 1).let { it to states[it.index] } else null

    fun redo(): Pair<EditHistory, EditLayer>? =
        if (canRedo) copy(index = index + 1).let { it to states[it.index] } else null
}
