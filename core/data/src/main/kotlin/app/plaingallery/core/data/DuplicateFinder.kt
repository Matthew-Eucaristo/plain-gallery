package app.plaingallery.core.data

import android.content.ContentResolver
import android.util.Log
import app.plaingallery.core.model.DuplicateGroup
import app.plaingallery.core.model.Duplicates
import app.plaingallery.core.model.Media
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Finds byte-identical copies. Only items that [Duplicates.candidates] pairs up from the index are read;
 * their hashes are kept for the life of the process, so coming back (or trashing a copy) is instant.
 */
class DuplicateFinder internal constructor(private val resolver: ContentResolver) {
    private class Hash(val sizeBytes: Long, val value: String)

    private val hashes = ConcurrentHashMap<Long, Hash>()

    /** Groups of identical copies among [items]; [onProgress] gets (files read, files to read). */
    suspend fun find(items: List<Media>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<DuplicateGroup> =
        withContext(Dispatchers.IO) {
            val candidates = Duplicates.candidates(items)
            val total = candidates.sumOf { it.size }
            var done = 0
            for (group in candidates) {
                for (media in group) {
                    hash(media)
                    onProgress(++done, total)
                }
            }
            Duplicates.confirm(candidates) { media -> hashes[media.id]?.takeIf { it.sizeBytes == media.sizeBytes }?.value }
        }

    private suspend fun hash(media: Media) {
        hashes[media.id]?.let { if (it.sizeBytes == media.sizeBytes) return }
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            resolver.openInputStream(media.contentUri)?.use { input ->
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            } ?: return
        } catch (e: java.io.IOException) {
            Log.w("DuplicateFinder", "Could not read ${media.id}", e)
            return
        } catch (e: SecurityException) {
            Log.w("DuplicateFinder", "No access to ${media.id}", e)
            return
        }
        hashes[media.id] = Hash(media.sizeBytes, digest.digest().joinToString("") { "%02x".format(it) })
    }

    private companion object {
        const val BUFFER_BYTES = 256 * 1024
    }
}
