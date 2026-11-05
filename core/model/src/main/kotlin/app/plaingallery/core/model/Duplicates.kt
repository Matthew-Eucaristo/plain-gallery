package app.plaingallery.core.model

/**
 * Byte-identical copies of one file, best copy to keep first (see [Duplicates.keepOrder]).
 * [key] is the content hash, stable while the copies exist.
 */
data class DuplicateGroup(val key: String, val copies: List<Media>) {
    /** The suggested copy to keep. */
    val keep: Media get() = copies.first()

    /** Every copy except [keepId] (or the suggested one): what goes to Trash. */
    fun extras(keepId: Long = keep.id): List<Media> =
        if (copies.any { it.id == keepId }) copies.filter { it.id != keepId } else copies.drop(1)

    /** Space freed by trashing the extras (all copies have the same size). */
    val savedBytes: Long get() = keep.sizeBytes * (copies.size - 1)
}

/**
 * Finding identical files in two steps: [candidates] groups the index cheaply by type, size and
 * resolution (no file is read); only those candidates are hashed, and [confirm] keeps the groups
 * whose bytes really match.
 */
object Duplicates {
    private data class Key(val kind: MediaKind, val size: Long, val width: Int, val height: Int)

    /** Live items that could be copies of each other. Items without a known size are never candidates. */
    fun candidates(items: List<Media>): List<List<Media>> {
        val groups = HashMap<Key, MutableList<Media>>()
        for (media in items) {
            if (media.isTrashed || media.sizeBytes <= 0) continue
            groups.getOrPut(Key(media.kind, media.sizeBytes, media.width, media.height)) { ArrayList(2) } += media
        }
        return groups.values.filter { it.size > 1 }
    }

    /**
     * Groups of byte-identical copies among [candidates], by [hash] (null when a file could not be read:
     * it is left out). Largest savings first.
     */
    fun confirm(candidates: List<List<Media>>, hash: (Media) -> String?): List<DuplicateGroup> =
        candidates.flatMap { group ->
            group.mapNotNull { media -> hash(media)?.let { it to media } }
                .groupBy({ it.first }, { it.second })
                .filterValues { it.size > 1 }
                .map { (key, copies) -> DuplicateGroup(key, copies.sortedWith(keepOrder)) }
        }.sortedWith(compareByDescending<DuplicateGroup> { it.savedBytes }.thenBy { it.keep.id })

    /**
     * Which copy to keep: one in Photos (camera library or kept on purpose), then a favorite, then one
     * from the camera, then the first received.
     */
    val keepOrder: Comparator<Media> =
        compareByDescending<Media> { it.isMemory }
            .thenByDescending { it.isFavorite }
            .thenByDescending { it.source == MediaSource.Camera }
            .thenBy { it.addedAt }
            .thenBy { it.id }
}
