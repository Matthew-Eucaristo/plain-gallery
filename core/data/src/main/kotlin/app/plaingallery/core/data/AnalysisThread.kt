package app.plaingallery.core.data

import app.plaingallery.core.model.Library
import java.util.concurrent.Executors
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map

/**
 * The one thread on-device analysis (faces, text) runs on, at the lowest priority: the indexers take
 * turns photo by photo instead of doubling the load on the phone, and the UI always comes first.
 */
internal val analysisDispatcher: ExecutorCoroutineDispatcher by lazy {
    Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "analysis").apply {
            priority = Thread.MIN_PRIORITY
            isDaemon = true
        }
    }.asCoroutineDispatcher()
}

/**
 * An indexer's work list, rebuilt only when the media list itself changes. Publishing faces or text also makes
 * a new [Library] (with the same items); walking every item again for that was wasted work.
 */
internal fun <W> Flow<Library?>.workList(build: (Library) -> W): Flow<W> =
    filterNotNull()
        .distinctUntilChanged { a, b -> a.items === b.items }
        .map(build)
        .distinctUntilChanged()
