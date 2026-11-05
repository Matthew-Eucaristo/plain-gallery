package app.plaingallery.core.data

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.plaingallery.core.data.db.KeptEntity
import app.plaingallery.core.data.db.MediaDao
import app.plaingallery.core.data.db.MediaRow
import app.plaingallery.core.data.store.MediaStoreScanner
import app.plaingallery.core.data.store.SyncDiff
import app.plaingallery.core.model.Library
import app.plaingallery.core.model.Media
import app.plaingallery.core.model.MediaCollection
import app.plaingallery.core.model.MediaKind
import app.plaingallery.core.model.MediaSource
import app.plaingallery.core.model.People
import app.plaingallery.core.model.UserAlbum
import app.plaingallery.core.model.SearchQueryParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Single source of truth for the library.
 *
 * MediaStore → (incremental diff) → Room → [library]. The UI renders from Room immediately on start
 * and never waits for MediaStore. Writes are applied optimistically ([hide], [overrideFavorite]) so the
 * UI reacts on the next frame while the system processes the request.
 */
class MediaRepository internal constructor(
    private val dao: MediaDao,
    private val scanner: MediaStoreScanner,
    private val screenshotApps: ScreenshotApps,
    /** False under Android 14+ partial access, where MediaStore hides every photo that was not selected. */
    private val hasFullAccess: () -> Boolean,
    private val scope: CoroutineScope,
    people: StateFlow<People>,
    texts: StateFlow<Map<Long, String>>,
    albums: StateFlow<List<UserAlbum>>,
) {
    /** What the face index, text reading and user albums add on top of the media index. */
    private class Extras(val people: People, val texts: Map<Long, String>, val albums: List<UserAlbum>)

    private val hidden = MutableStateFlow<Set<Long>>(emptySet())

    private val _fullAccess = MutableStateFlow(hasFullAccess())

    /**
     * False under partial access. Face and text indexing pause then: they cannot read the photos that were
     * not selected, and must neither mark them as done nor forget their results.
     */
    val fullAccess: StateFlow<Boolean> = _fullAccess.asStateFlow()

    /** Under partial access, the ids MediaStore still shows; the other rows stay indexed but are not listed. */
    private val readable = MutableStateFlow<Set<Long>?>(null)
    private val favoriteOverrides = MutableStateFlow<Map<Long, Boolean>>(emptyMap())
    private val syncMutex = Mutex()
    private val syncRequests = Channel<Unit>(Channel.CONFLATED)
    private val keptWrites = SerialQueue(scope) { Log.w("MediaRepository", "Keep failed", it) }

    val searchParser = SearchQueryParser { LocalDate.now() }

    /** Null until the index has been read once. */
    val library: StateFlow<Library?> = combine(
        dao.observeAll().map(::toMedia),
        hidden,
        favoriteOverrides,
        readable,
        combine(people, texts, albums, ::Extras),
    ) { items, hidden, favorites, readable, extras ->
        val visible = if (hidden.isEmpty() && readable == null) items
        else items.filter { it.id !in hidden && (readable == null || it.id in readable) }
        Library(
            if (favorites.isEmpty()) visible
            else visible.map { media -> favorites[media.id]?.let { media.copy(isFavorite = it) } ?: media },
            extras.people,
            extras.texts,
            extras.albums,
        )
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, null)

    private val observer: ContentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = requestSync()
    }

    init {
        scope.launch {
            for (request in syncRequests) {
                // One failed pass (e.g. a full disk) must not end syncing for the rest of the process.
                try {
                    sync()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("MediaRepository", "Sync failed", e)
                }
                delay(SYNC_DEBOUNCE_MS)
            }
        }
    }

    fun items(collection: MediaCollection): Flow<List<Media>> =
        library.filterNotNull()
            .map { it.resolve(collection, searchParser::parse) }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)

    /** Synchronous view of the current snapshot, so a newly shown screen has content on its first frame. */
    fun snapshot(collection: MediaCollection): List<Media>? =
        library.value?.resolve(collection, searchParser::parse)

    /** Keep the index fresh while the app is visible; an idle observer costs nothing. */
    fun startObserving() {
        scanner.resolver.registerContentObserver(MediaStoreScanner.COLLECTION, true, observer)
        requestSync()
    }

    fun stopObserving() {
        scanner.resolver.unregisterContentObserver(observer)
    }

    /** The item with this MediaStore id, syncing once if it is newer than the index (e.g. just captured). */
    suspend fun find(id: Long): Media? {
        library.filterNotNull().first()[id]?.let { return it }
        try {
            sync()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("MediaRepository", "Sync failed", e)
            return null
        }
        return withTimeoutOrNull(FIND_TIMEOUT_MS) { library.filterNotNull().mapNotNull { it[id] }.first() }
    }

    fun requestSync() {
        syncRequests.trySend(Unit)
    }

    /** Throws if MediaStore cannot be read; nothing is deleted then. */
    suspend fun sync(): Unit = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            // Checked per pass: access can change while the app runs (Settings, "Select more photos").
            val full = hasFullAccess()
            // Indexing pauses before the library narrows, so it never reads hidden rows as deleted.
            if (!full) _fullAccess.value = false
            val local = dao.generations().associate { it.id to it.generation }
            if (local.isEmpty()) {
                // First run: one full query beats thousands of id lookups.
                val all = scanner.readAll()
                dao.apply(all, emptyList())
                showReadable(full, all.mapTo(HashSet()) { it.id })
                return@withContext
            }
            val current = scanner.generations()
            val diff = SyncDiff.between(local, current, fullAccess = full)
            if (!diff.isEmpty) dao.apply(scanner.read(diff.changed), diff.removed)
            showReadable(full, current.keys)
        }
    }

    /** Full access lists every row again before indexing resumes. */
    private fun showReadable(full: Boolean, ids: Set<Long>) {
        readable.value = if (full) null else ids
        if (full) _fullAccess.value = true
    }

    fun hide(ids: Collection<Long>) = hidden.update { it + ids }

    fun unhide(ids: Collection<Long>) = hidden.update { it - ids.toSet() }

    fun overrideFavorite(ids: Collection<Long>, favorite: Boolean?) = favoriteOverrides.update { current ->
        if (favorite == null) current - ids.toSet() else current + ids.associateWith { favorite }
    }

    /** Called after the system confirmed a trash/restore so the UI does not wait for the next sync. */
    suspend fun onTrashed(ids: List<Long>, trashed: Boolean) {
        dao.setTrashed(ids, trashed)
        unhide(ids)
    }

    suspend fun onFavorited(ids: List<Long>, favorite: Boolean) {
        dao.setFavorite(ids, favorite)
        overrideFavorite(ids, null)
    }

    /**
     * Moves incoming items to Photos. `kept` is user data: writes run in the process scope, so they finish
     * even if the screen that asked goes away, and strictly in call order (a fast Keep then Undo in Tidy).
     */
    fun keep(ids: List<Long>): Job {
        val now = System.currentTimeMillis()
        return keptWrites.submit { dao.keep(ids.map { KeptEntity(it, now) }) }
    }

    fun unkeep(ids: List<Long>): Job = keptWrites.submit { dao.unkeep(ids) }

    private fun toMedia(rows: List<MediaRow>): List<Media> {
        val rules = ZoneId.systemDefault().rules
        fun epochDay(millis: Long): Int {
            val offsetMs = rules.getOffset(Instant.ofEpochMilli(millis)).totalSeconds * 1000L
            return Math.floorDiv(millis + offsetMs, DAY_MS).toInt()
        }
        return rows.map { (m, isKept) ->
            Media(
                id = m.id,
                kind = if (m.isVideo) MediaKind.Video else MediaKind.Image,
                mimeType = m.mimeType,
                displayName = m.displayName,
                relativePath = m.relativePath,
                bucketId = m.bucketId,
                bucketName = m.bucketName,
                takenAt = m.takenAt,
                addedAt = m.addedAt,
                takenDay = epochDay(m.takenAt),
                addedDay = epochDay(m.addedAt),
                sizeBytes = m.sizeBytes,
                width = m.width,
                height = m.height,
                durationMs = m.durationMs,
                source = runCatching { MediaSource.valueOf(m.source) }.getOrDefault(MediaSource.Other),
                isFavorite = m.isFavorite,
                isTrashed = m.isTrashed,
                expiresAt = m.expiresAt,
                isKept = isKept,
                screenshotApp = if (m.source == MediaSource.Screenshot.name) screenshotApps.of(m.displayName) else null,
            )
        }
    }

    private companion object {
        const val DAY_MS = 86_400_000L
        const val SYNC_DEBOUNCE_MS = 400L
        const val FIND_TIMEOUT_MS = 1_000L
    }
}
