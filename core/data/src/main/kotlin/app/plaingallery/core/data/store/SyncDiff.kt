package app.plaingallery.core.data.store

/** What changed between the local index and MediaStore, keyed by `_ID` → `GENERATION_MODIFIED`. */
internal data class SyncDiff(val changed: List<Long>, val removed: List<Long>) {
    val isEmpty: Boolean get() = changed.isEmpty() && removed.isEmpty()

    companion object {
        /**
         * With partial access ([fullAccess] false: Android 14+ "Select photos") MediaStore shows only the
         * selected items, so a missing row says nothing about the file: nothing is removed, or every photo
         * not selected would lose its index entry, faces and text.
         */
        fun between(local: Map<Long, Long>, remote: Map<Long, Long>, fullAccess: Boolean = true): SyncDiff = SyncDiff(
            changed = remote.mapNotNull { (id, generation) -> id.takeIf { local[id] != generation } },
            removed = if (fullAccess) local.keys.filter { it !in remote } else emptyList(),
        )
    }
}
