package com.tetherlut.edit.session

import com.tetherlut.edit.AdjustGroup
import com.tetherlut.edit.ai.SuggestionOption
import com.tetherlut.edit.effects.LocalMask
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.RestoreDot
import com.tetherlut.edit.resolve

object SessionOps {
    fun resolvedParams(s: Session, photoId: String): EditParams =
        resolve(s.recipeLayer, sceneOf(s, photoId).layer, s.photos.getValue(photoId).layer)

    fun sceneOf(s: Session, photoId: String): Scene = s.scenes.first { photoId in it.photoIds }

    fun isEdited(photo: Photo): Boolean = !photo.layer.isEmpty

    fun edit(s: Session, target: EditTarget, photoId: String, change: (EditLayer) -> EditLayer): Session =
        when (target) {
            EditTarget.SESSION -> s.copy(recipeLayer = change(s.recipeLayer))
            EditTarget.SCENE -> {
                val id = sceneOf(s, photoId).id
                s.copy(scenes = s.scenes.map { if (it.id == id) it.copy(layer = change(it.layer)) else it })
            }
            EditTarget.PHOTO -> {
                val p = s.photos.getValue(photoId)
                val h = p.history
                val base = if (h.states.isEmpty() || h.states.getOrNull(h.index) != p.layer) h.push(p.layer) else h
                val updated = change(p.layer)
                NextPhoto.touched(s, s.withPhoto(p.copy(layer = updated, history = base.push(updated))), photoId)
            }
        }

    const val MAX_PUSHES = 64
    const val MAX_RESTORES = 256

    /** Adds a push stroke as one history entry; returns [s] unchanged once [MAX_PUSHES] strokes exist. */
    fun addPush(s: Session, photoId: String, stroke: PushStroke): Session {
        if (s.photos.getValue(photoId).layer.pushes.size >= MAX_PUSHES) return s
        return edit(s, EditTarget.PHOTO, photoId) { it.copy(pushes = it.pushes + stroke) }
    }

    /** Adds restore dots as one history entry, keeping at most [MAX_RESTORES] (extra dots are dropped). */
    fun addRestores(s: Session, photoId: String, dots: List<RestoreDot>): Session {
        val cur = s.photos.getValue(photoId).layer.restores
        val merged = (cur + dots).take(MAX_RESTORES)
        if (merged == cur) return s
        return edit(s, EditTarget.PHOTO, photoId) { it.copy(restores = merged) }
    }

    /**
     * Sửa các vùng chỉnh của ảnh thành một mục lịch sử, bắt đầu từ các vùng đang thấy (vùng của combo cả buổi thì chép
     * xuống ảnh). Xóa hết thì ảnh này không còn vùng nào, dù combo cả buổi có.
     */
    fun editLocals(s: Session, photoId: String, f: (List<LocalMask>) -> List<LocalMask>): Session {
        val now = resolvedParams(s, photoId).locals
        val next = f(now)
        if (next == now) return s
        val above = resolve(s.recipeLayer, sceneOf(s, photoId).layer).locals
        return edit(s, EditTarget.PHOTO, photoId) { it.copy(locals = next, ownLocals = next.isEmpty() && above.isNotEmpty()) }
    }

    fun addPatch(s: Session, photoId: String, ref: PatchRef): Session =
        edit(s, EditTarget.PHOTO, photoId) { it.copy(patches = it.patches + ref) }

    fun removePatch(s: Session, photoId: String, id: String): Session {
        if (s.photos.getValue(photoId).layer.patches.none { it.id == id }) return s
        return edit(s, EditTarget.PHOTO, photoId) { l -> l.copy(patches = l.patches.filter { it.id != id }) }
    }

    private val SUGGESTION_GROUPS = setOf(AdjustGroup.COLOR, AdjustGroup.BEAUTY, AdjustGroup.EFFECT)

    /**
     * Applies an AI suggestion to the photo layer as ONE history entry. It starts from the CURRENT layer, so patches,
     * strokes, faces, people and legStart added since the suggestions were fetched survive. Every photo-level value of
     * the COLOR/BEAUTY/EFFECT groups is dropped and replaced by [option]'s values (so option B after A does not
     * stack); the LUT is [option]'s if it has one, else [base]'s (the layer when the suggestions were fetched).
     */
    fun applySuggestion(s: Session, photoId: String, base: EditLayer, option: SuggestionOption): Session =
        edit(s, EditTarget.PHOTO, photoId) { cur ->
            var layer = cur.copy(values = cur.values.filterKeys { it.group !in SUGGESTION_GROUPS }, lutId = base.lutId)
            option.values.forEach { (a, v) -> layer = layer.with(a, v) }
            option.lutId?.let { layer = layer.withLut(LutRef.Use(it)) }
            layer
        }

    /**
     * "Bỏ gợi ý": puts [base]'s COLOR/BEAUTY/EFFECT values and LUT back on the CURRENT layer (one history entry),
     * keeping patches, strokes and the rest added since. No-op when nothing would change.
     */
    fun discardSuggestion(s: Session, photoId: String, base: EditLayer): Session {
        val cur = s.photos.getValue(photoId).layer
        val values = cur.values.filterKeys { it.group !in SUGGESTION_GROUPS } +
            base.values.filterKeys { it.group in SUGGESTION_GROUPS }
        val restored = cur.copy(values = values, lutId = base.lutId)
        if (restored == cur) return s
        return edit(s, EditTarget.PHOTO, photoId) { restored }
    }

    fun undo(s: Session, photoId: String): Session {
        val p = s.photos[photoId] ?: return s
        val (history, layer) = p.history.undo() ?: return s
        return NextPhoto.touched(s, s.withPhoto(p.copy(layer = layer, history = history)), photoId)
    }

    fun redo(s: Session, photoId: String): Session {
        val p = s.photos[photoId] ?: return s
        val (history, layer) = p.history.redo() ?: return s
        return NextPhoto.touched(s, s.withPhoto(p.copy(layer = layer, history = history)), photoId)
    }

    /**
     * Moves the photo's own values and LUT up into its scene layer (photo layer overrides). Per-face overrides stay
     * on the photo (face indices only mean something within one photo), so a photo with them stays edited. The same
     * holds for per-person values, legStart (R8), push strokes, restore dots, patches, the crop and local masks.
     */
    fun applyPhotoToScene(s: Session, photoId: String): Session {
        val p = s.photos.getValue(photoId)
        val scene = sceneOf(s, photoId)
        val merged = EditLayer(
            lutId = p.layer.lutId ?: scene.layer.lutId,
            values = scene.layer.values + p.layer.values,
            legStart = scene.layer.legStart,
        )
        return s.copy(
            scenes = s.scenes.map { if (it.id == scene.id) it.copy(layer = merged) else it },
            photos = s.photos + (photoId to p.copy(
                layer = EditLayer(
                    faces = p.layer.faces,
                    legStart = p.layer.legStart,   // photo geometry like faces (R8); LEG_LENGTHEN's value still moves up
                    people = p.layer.people,
                    pushes = p.layer.pushes,
                    restores = p.layer.restores,
                    patches = p.layer.patches,
                    crop = p.layer.crop,       // khung cắt và vùng chỉnh cục bộ là của riêng tấm ảnh
                    locals = p.layer.locals,
                    ownLocals = p.layer.ownLocals,
                    fromCombo = p.layer.fromCombo,
                ),
            )),
        )
    }

    fun applyRecipe(s: Session, name: String?, layer: EditLayer): Session =
        s.copy(recipeName = name, recipeLayer = layer)

    fun mergeScenes(s: Session, keepId: String, mergeId: String): Session {
        if (keepId == mergeId) return s
        val keep = s.scenes.firstOrNull { it.id == keepId } ?: return s
        val merge = s.scenes.firstOrNull { it.id == mergeId } ?: return s
        val ids = SceneRules.sortedIds(keep.photoIds + merge.photoIds, s.photos)
        return s.copy(
            scenes = s.scenes.filter { it.id != mergeId }.map { if (it.id == keepId) it.copy(photoIds = ids) else it },
        )
    }

    fun splitScene(s: Session, sceneId: String, atPhotoId: String, newId: () -> String): Session {
        val i = s.scenes.indexOfFirst { it.id == sceneId }
        if (i < 0) return s
        val scene = s.scenes[i]
        val at = scene.photoIds.indexOf(atPhotoId)
        if (at <= 0) return s
        val head = scene.copy(photoIds = scene.photoIds.take(at))
        val tail = Scene(
            id = newId(),
            name = "Cảnh ${s.scenes.size + 1}",
            layer = scene.layer,
            photoIds = scene.photoIds.drop(at),
        )
        return s.copy(scenes = s.scenes.take(i) + head + tail + s.scenes.drop(i + 1))
    }

    fun renameScene(s: Session, sceneId: String, name: String): Session =
        s.copy(scenes = s.scenes.map { if (it.id == sceneId) it.copy(name = name) else it })

    fun removePhotos(s: Session, ids: Set<String>): Session =
        s.copy(
            scenes = s.scenes
                .map { it.copy(photoIds = it.photoIds.filter { id -> id !in ids }) }
                .filter { it.photoIds.isNotEmpty() },
            photos = s.photos - ids,
            collages = s.collages.map { c ->
                if (c.slots.values.none { it.photoId in ids }) c
                else c.copy(slots = c.slots.filterValues { it.photoId !in ids })
            },
        )

    fun addCollage(s: Session, c: Collage): Session = s.copy(collages = s.collages + c)

    fun updateCollage(s: Session, id: String, change: (Collage) -> Collage): Session =
        s.copy(collages = s.collages.map { if (it.id == id) change(it) else it })

    fun removeCollage(s: Session, id: String): Session = s.copy(collages = s.collages.filter { it.id != id })

    fun addVideo(s: Session, v: VideoClip): Session = s.copy(videos = s.videos + v)

    /** Removes the entry only; the gallery file stays. */
    fun removeVideo(s: Session, id: String): Session = s.copy(videos = s.videos.filter { it.id != id })

    /** Removes every reference to a deleted LUT so those levels inherit again (history states included). */
    fun clearLutEverywhere(s: Session, lutId: String): Session {
        fun EditLayer.clear(): EditLayer = if (this.lutId == LutRef.Use(lutId)) withLut(null) else this
        return s.copy(
            recipeLayer = s.recipeLayer.clear(),
            nextLut = s.nextLut.takeIf { it != LutRef.Use(lutId) },
            scenes = s.scenes.map { it.copy(layer = it.layer.clear()) },
            photos = s.photos.mapValues { (_, p) ->
                p.copy(
                    layer = p.layer.clear(),
                    history = p.history.copy(states = p.history.states.map { it.clear() }),
                )
            },
        )
    }

    private fun Session.withPhoto(p: Photo): Session = copy(photos = photos + (p.id to p))
}
