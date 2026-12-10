package com.tetherlut.edit.session

import kotlin.math.abs

object SceneRules {
    /**
     * Puts [photo] into the scene whose time span, widened by [gapMs] on both sides, contains its capture time
     * (nearest photo wins when several match), otherwise into a new scene at the chronological position.
     * Existing scenes are never merged or split here.
     */
    fun addPhoto(session: Session, photo: Photo, gapMs: Long, newId: () -> String): Session {
        val photos = session.photos + (photo.id to photo)
        val t = photo.captureTimeMs

        var bestIndex = -1
        var bestDistance = Long.MAX_VALUE
        session.scenes.forEachIndexed { i, scene ->
            val times = scene.photoIds.mapNotNull { session.photos[it]?.captureTimeMs }
            if (times.isEmpty()) return@forEachIndexed
            if (t < times.min() - gapMs || t > times.max() + gapMs) return@forEachIndexed
            val d = times.minOf { abs(it - t) }
            if (d < bestDistance) {
                bestDistance = d
                bestIndex = i
            }
        }

        if (bestIndex >= 0) {
            val scenes = session.scenes.toMutableList()
            val scene = scenes[bestIndex]
            scenes[bestIndex] = scene.copy(photoIds = sortedIds(scene.photoIds + photo.id, photos))
            return session.copy(scenes = scenes, photos = photos)
        }

        val newScene = Scene(id = newId(), name = "Cảnh ${session.scenes.size + 1}", photoIds = listOf(photo.id))
        val insertAt = session.scenes.indexOfFirst { scene ->
            val start = scene.photoIds.mapNotNull { session.photos[it]?.captureTimeMs }.minOrNull()
            start != null && start > t
        }.let { if (it < 0) session.scenes.size else it }
        val scenes = session.scenes.toMutableList().apply { add(insertAt, newScene) }
        return session.copy(scenes = scenes, photos = photos)
    }

    internal fun sortedIds(ids: List<String>, photos: Map<String, Photo>): List<String> =
        ids.sortedWith(compareBy({ photos[it]?.captureTimeMs ?: Long.MAX_VALUE }, { it }))
}
