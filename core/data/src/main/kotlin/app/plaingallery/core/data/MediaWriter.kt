package app.plaingallery.core.data

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.core.net.toUri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import app.plaingallery.core.model.Media
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Builds the system requests that modify media the app does not own. Each returns an [IntentSender]
 * the UI launches; with "Manage media" granted (Android 12+) the system approves it without a dialog.
 */
class MediaWriter internal constructor(private val context: Context, scope: CoroutineScope) {
    private val resolver get() = context.contentResolver
    private val favoriteWrites = SerialQueue(scope) { Log.w("MediaWriter", "Favorite failed", it) }

    fun trash(items: List<Media>, trashed: Boolean): IntentSender =
        MediaStore.createTrashRequest(resolver, items.uris(), trashed).intentSender

    fun deleteForever(items: List<Media>): IntentSender =
        MediaStore.createDeleteRequest(resolver, items.uris()).intentSender

    fun favorite(items: List<Media>, favorite: Boolean): IntentSender =
        MediaStore.createFavoriteRequest(resolver, items.uris(), favorite).intentSender

    /**
     * Android 16+ with full media access can set favorites without a system dialog
     * ([MediaStore.markIsFavoriteStatus] needs READ_MEDIA_IMAGES / READ_MEDIA_VIDEO).
     */
    val canFavoriteDirectly: Boolean
        @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.BAKLAVA)
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && hasFullMediaAccess(context)

    /**
     * Sets favorites without a dialog (see [canFavoriteDirectly]). Calls run one at a time in call order, so a
     * quick favorite then unfavorite ends unfavorited; [onDone] runs in that order too, with false if the system
     * refused (the caller then falls back to [favorite]).
     */
    fun favoriteDirectly(items: List<Media>, favorite: Boolean, onDone: suspend (Boolean) -> Unit) {
        favoriteWrites.submit {
            val ok = withContext(Dispatchers.IO) { markFavorite(items, favorite) }
            onDone(ok)
        }
    }

    private fun markFavorite(items: List<Media>, favorite: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return false
        return try {
            MediaStore.markIsFavoriteStatus(resolver, items.uris(), favorite)
            true
        } catch (e: SecurityException) {
            Log.w("MediaWriter", "Favorite refused, asking instead", e)
            false
        } catch (e: IllegalArgumentException) {
            Log.w("MediaWriter", "Favorite failed, asking instead", e)
            false
        }
    }

    val canManageMedia: Boolean
        @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && MediaStore.canManageMedia(context)

    val supportsManageMedia: Boolean
        @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    @RequiresApi(Build.VERSION_CODES.S)
    fun manageMediaSettingsIntent(): Intent =
        Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, "package:${context.packageName}".toUri())

    private fun List<Media>.uris(): List<Uri> = map { it.contentUri }
}
