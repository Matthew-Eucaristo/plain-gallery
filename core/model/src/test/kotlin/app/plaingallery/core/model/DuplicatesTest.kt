package app.plaingallery.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicatesTest {
    private fun photo(id: Long, size: Long = 1000, w: Int = 4000, h: Int = 3000, source: MediaSource = MediaSource.Camera, addedAt: Long = id) =
        testMedia(id, source = source).copy(sizeBytes = size, width = w, height = h, addedAt = addedAt)

    @Test
    fun `candidates need the same type, size and resolution`() {
        val a = photo(1)
        val b = photo(2, source = MediaSource.WhatsApp)
        val otherSize = photo(3, size = 999)
        val otherResolution = photo(4, w = 3000, h = 4000)
        val video = photo(5).copy(kind = MediaKind.Video)
        val candidates = Duplicates.candidates(listOf(a, b, otherSize, otherResolution, video))
        assertEquals(listOf(listOf(a, b)), candidates)
    }

    @Test
    fun `trashed and unknown-size items are never candidates`() {
        val candidates = Duplicates.candidates(
            listOf(photo(1), photo(2).copy(isTrashed = true), photo(3, size = 0), photo(4, size = 0)),
        )
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `confirm splits candidates by content hash and drops unreadable files`() {
        val group = listOf(photo(1), photo(2), photo(3), photo(4), photo(5))
        val hashes = mapOf(1L to "x", 2L to "y", 3L to "x", 4L to "y", 5L to null)
        val result = Duplicates.confirm(listOf(group)) { hashes[it.id] }
        assertEquals(listOf(listOf(1L, 3L), listOf(2L, 4L)), result.map { g -> g.copies.map { it.id } })
    }

    @Test
    fun `a candidate whose bytes differ is not a duplicate`() {
        val result = Duplicates.confirm(listOf(listOf(photo(1), photo(2)))) { "hash${it.id}" }
        assertTrue(result.isEmpty())
    }

    @Test
    fun `groups saving the most space come first`() {
        val small = listOf(photo(1, size = 10), photo(2, size = 10), photo(3, size = 10))
        val big = listOf(photo(4, size = 100), photo(5, size = 100))
        val result = Duplicates.confirm(listOf(small, big)) { "s${it.sizeBytes}" }
        assertEquals(listOf(100L, 20L), result.map { it.savedBytes })
    }

    @Test
    fun `keep prefers Photos, then favorite, then camera, then first received`() {
        val received = photo(1, source = MediaSource.WhatsApp, addedAt = 100)
        val receivedFirst = photo(2, source = MediaSource.Download, addedAt = 50)
        val favoriteReceived = photo(3, source = MediaSource.Telegram, addedAt = 200).copy(isFavorite = true)
        val keptReceived = photo(4, source = MediaSource.WhatsApp, addedAt = 300).copy(isKept = true)
        val camera = photo(5, source = MediaSource.Camera, addedAt = 400)
        val other = photo(6, source = MediaSource.Other, addedAt = 10)
        val otherFavorite = photo(7, source = MediaSource.Other, addedAt = 500).copy(isFavorite = true)

        fun keep(vararg media: Media) = Duplicates.confirm(listOf(media.toList())) { "same" }.single().keep.id

        assertEquals(2L, keep(received, receivedFirst))
        assertEquals(3L, keep(received, receivedFirst, favoriteReceived))
        assertEquals(4L, keep(received, favoriteReceived, keptReceived))
        assertEquals(5L, keep(keptReceived, camera, other))
        assertEquals(7L, keep(camera, otherFavorite))
        assertEquals(6L, keep(other, keptReceived))
    }

    @Test
    fun `extras are every copy but the one kept`() {
        val group = Duplicates.confirm(listOf(listOf(photo(1), photo(2), photo(3)))) { "same" }.single()
        assertEquals(listOf(2L, 3L), group.extras().map { it.id })
        assertEquals(listOf(1L, 3L), group.extras(keepId = 2).map { it.id })
        // A choice that is no longer in the group falls back to the suggestion.
        assertEquals(listOf(2L, 3L), group.extras(keepId = 99).map { it.id })
        assertEquals(2000L, group.savedBytes)
    }
}
