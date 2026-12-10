package com.tetherlut.edit.session

import com.tetherlut.edit.EditLayer
import kotlinx.serialization.Serializable

@Serializable
enum class PhotoSource { CAMERA, LIBRARY }

@Serializable
data class SavedInfo(val uri: String, val renderKey: String, val savedAtMs: Long)

@Serializable
data class Photo(
    val id: String,
    /** Relative to the session directory. */
    val file: String,
    val displayName: String,
    val source: PhotoSource,
    val captureTimeMs: Long,
    val addedAtMs: Long,
    val rawFileName: String? = null,
    val layer: EditLayer = EditLayer(),
    val history: EditHistory = EditHistory(),
    val saved: SavedInfo? = null,
)

@Serializable
data class Scene(
    val id: String,
    val name: String,
    val layer: EditLayer = EditLayer(),
    val photoIds: List<String>,
)

@Serializable
data class Session(
    val id: String,
    val name: String,
    val createdAtMs: Long,
    val recipeName: String? = null,
    val recipeLayer: EditLayer = EditLayer(),
    val scenes: List<Scene> = emptyList(),
    val photos: Map<String, Photo> = emptyMap(),
)

enum class EditTarget { SESSION, SCENE, PHOTO }
