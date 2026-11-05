package app.plaingallery.core.model

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceClustererTest {
    private val random = Random(7)

    private fun unit(): FloatArray = FaceClusterer.normalize(FloatArray(128) { random.nextFloat() * 2 - 1 })

    /** A face of the person at [identity]: their direction plus noise, cosine ≈ 0.75 to the identity. */
    private fun face(identity: FloatArray, noise: Float = 0.9f): FloatArray {
        val n = unit()
        return FaceClusterer.normalize(FloatArray(128) { identity[it] + noise * n[it] })
    }

    @Test fun separatesPeopleAndGroupsTheirFaces() {
        val people = List(5) { unit() }
        val clusterer = FaceClusterer()
        val faces = people.indices.flatMap { p -> List(20) { p to face(people[p]) } }.shuffled(random)
        val assigned = faces.map { (p, e) -> p to clusterer.assign(e) }
        val moves = clusterer.merge()
        val final = assigned.map { (p, id) -> p to (moves[id] ?: id) }
        // Every group holds one person only.
        final.groupBy({ it.second }, { it.first }).values.forEach { assertEquals(1, it.toSet().size) }
        // And each person ends up (almost entirely) in one group.
        final.groupBy({ it.first }, { it.second }).values.forEach { ids ->
            val biggest = ids.groupingBy { it }.eachCount().values.max()
            assertTrue("person split: $ids", biggest >= 18)
        }
    }

    @Test fun mergeRespectsVetoAndPreference() {
        val person = unit()
        val clusterer = FaceClusterer(assignThreshold = 0.99f) // force one group per face
        val a = clusterer.assign(face(person, 0.3f))
        val b = clusterer.assign(face(person, 0.3f))
        assertNotEquals(a, b)
        assertTrue(clusterer.merge(canMerge = { _, _ -> false }).isEmpty())
        val moves = clusterer.merge(prefer = { _, _ -> b })
        assertEquals(mapOf(a to b), moves)
        assertEquals(2, clusterer.size(b))
    }

    @Test fun restoredGroupsKeepTheirIdsAndNewIdsDoNotCollide() {
        val clusterer = FaceClusterer()
        val person = unit()
        clusterer.add(42, face(person))
        assertEquals(42L, clusterer.assign(face(person)))
        val stranger = clusterer.assign(unit())
        assertTrue(stranger > 42)
        clusterer.remove(42, face(person))
        assertEquals(1, clusterer.size(42))
    }

    @Test fun joinMovesEveryFace() {
        val clusterer = FaceClusterer()
        clusterer.add(1, unit())
        clusterer.add(2, unit())
        clusterer.join(from = 2, into = 1)
        assertEquals(2, clusterer.size(1))
        assertEquals(1, clusterer.groupCount)
    }

    @Test fun reservedIdsAreNeverHandedToNewGroups() {
        // "Mama" was group 7; all her photos were deleted, so no face carries id 7 any more.
        val clusterer = FaceClusterer()
        clusterer.add(3, unit())
        clusterer.reserve(7)
        clusterer.reserve(2) // lower than ids in use: no effect
        val stranger = clusterer.assign(unit())
        assertTrue("got $stranger", stranger > 7)
        assertTrue(clusterer.newId() > stranger)
    }

    @Test fun reserveOnEmptyClustererSkipsTheId() {
        val clusterer = FaceClusterer()
        clusterer.reserve(1)
        assertNotEquals(1L, clusterer.assign(unit()))
    }

    @Test fun loadedStateIsNotMergedAgainUntilAGroupChanges() {
        val person = unit()
        val clusterer = FaceClusterer()
        // Two groups of the same person, as restored from the index (kept apart by an earlier decision).
        clusterer.add(1, face(person, 0.3f))
        clusterer.add(2, face(person, 0.3f))
        clusterer.markMerged()
        assertTrue(clusterer.merge().isEmpty())
        // A new face of group 2 makes it worth comparing again.
        clusterer.add(2, face(person, 0.3f))
        assertEquals(mapOf(1L to 2L), clusterer.merge())
        assertEquals(3, clusterer.size(2))
    }

    @Test fun mergeComparesChangedGroupsWithUnchangedOnes() {
        val people = List(3) { unit() }
        val clusterer = FaceClusterer(assignThreshold = 0.99f)
        val first = people.map { clusterer.assign(face(it, 0.3f)) }
        clusterer.merge()
        assertEquals(3, clusterer.groupCount)
        // A new, separate group of person 0: only it changed, and it finds its match among the old ones.
        clusterer.assign(face(people[0], 0.3f))
        assertEquals(4, clusterer.groupCount)
        val moves = clusterer.merge()
        assertEquals(1, moves.size)
        assertEquals(first[0], moves.values.single())
        assertEquals(3, clusterer.groupCount)
        assertTrue(clusterer.merge().isEmpty())
    }

    @Test fun vetoedPairIsComparedAgainNextTime() {
        val person = unit()
        val clusterer = FaceClusterer(assignThreshold = 0.99f)
        val a = clusterer.assign(face(person, 0.3f))
        val b = clusterer.assign(face(person, 0.3f))
        var allowed = false
        assertTrue(clusterer.merge(canMerge = { _, _ -> allowed }).isEmpty())
        allowed = true
        assertEquals(1, clusterer.merge(canMerge = { _, _ -> allowed }).size)
        assertEquals(1, clusterer.groupCount)
        assertTrue(clusterer.size(a) + clusterer.size(b) == 2)
    }
}
