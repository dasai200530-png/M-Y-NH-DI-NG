package com.tetherlut.edit.session

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

private const val MIN = 60_000L
private val GAP = 10 * MIN

internal fun photo(id: String, timeMs: Long) = Photo(
    id = id, file = "$id.jpg", displayName = "$id.jpg", source = PhotoSource.CAMERA,
    captureTimeMs = timeMs, addedAtMs = 0L,
)

private fun idGen(): () -> String {
    var n = 0
    return { "s${++n}" }
}

private fun Session.groups(): List<List<String>> = scenes.map { it.photoIds }

class SceneRulesTest {
    private fun empty() = Session(id = "x", name = "x", createdAtMs = 0L)

    private fun addAll(s: Session, vararg ps: Photo, gen: () -> String = idGen()): Session =
        ps.fold(s) { acc, p -> SceneRules.addPhoto(acc, p, GAP, gen) }

    @Test
    fun splitsByGapAndNamesScenes() {
        val s = addAll(empty(), photo("a", 0), photo("b", 5 * MIN), photo("c", 30 * MIN))
        assertEquals(listOf(listOf("a", "b"), listOf("c")), s.groups())
        assertEquals(listOf("Cảnh 1", "Cảnh 2"), s.scenes.map { it.name })
        assertEquals(3, s.photos.size)
    }

    @Test
    fun photoWithinGapJoinsExistingScene() {
        val gen = idGen()
        var s = addAll(empty(), photo("a", 0), photo("b", 5 * MIN), photo("c", 30 * MIN), gen = gen)
        s = SceneRules.addPhoto(s, photo("d", 12 * MIN), GAP, gen)
        assertEquals(listOf(listOf("a", "b", "d"), listOf("c")), s.groups())
    }

    @Test
    fun earlierPhotoCreatesSceneAtFront() {
        val s = addAll(empty(), photo("a", 100 * MIN), photo("b", 130 * MIN), photo("z", 0))
        assertEquals(listOf(listOf("z"), listOf("a"), listOf("b")), s.groups())
    }

    @Test
    fun manuallyMergedScenesStayMerged() {
        val gen = idGen()
        var s = addAll(empty(), photo("a", 0), photo("b", 30 * MIN), gen = gen)
        s = SessionOps.mergeScenes(s, s.scenes[0].id, s.scenes[1].id)
        s = SceneRules.addPhoto(s, photo("c", 15 * MIN), GAP, gen)
        assertEquals(1, s.scenes.size)
        assertEquals(listOf("a", "c", "b"), s.scenes[0].photoIds)
    }

    @Test
    fun picksSceneWithNearestPhotoWhenSeveralMatch() {
        val gen = idGen()
        var s = addAll(empty(), photo("a", 0), photo("b", 18 * MIN), gen = gen)
        // m at 10 min is inside both scene ranges; 10 min from a, 8 min from b.
        s = SceneRules.addPhoto(s, photo("m", 10 * MIN), GAP, gen)
        assertEquals(listOf(listOf("a"), listOf("m", "b")), s.groups())
    }

    @Test
    fun orderDoesNotMatterForSeparatedClusters() {
        val photos = (0 until 4).flatMap { c ->
            (0 until 5).map { i -> photo("p$c$i", c * 60 * MIN + i * MIN) }
        }
        val inOrder = addAll(empty(), *photos.toTypedArray())
        val shuffled = addAll(empty(), *photos.shuffled(Random(42)).toTypedArray())
        assertEquals(inOrder.groups(), shuffled.groups())
        assertEquals(4, shuffled.scenes.size)
    }

    @Test
    fun samePhotoTimeOrdersById() {
        val s = addAll(empty(), photo("b", 0), photo("a", 0))
        assertEquals(listOf("a", "b"), s.scenes.single().photoIds)
    }
}
