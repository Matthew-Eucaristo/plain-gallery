package app.plaingallery.core.ui.image

import android.content.ContentResolver
import android.net.Uri
import android.os.CancellationSignal
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalWindowInfo
import app.plaingallery.core.data.contentUri
import app.plaingallery.core.model.Media
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.asImage
import coil3.compose.LocalPlatformContext
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.size.Precision
import coil3.size.Scale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Thumbnails come from MediaStore's own cache: no decoding of the original, no extra disk cache. For videos
 * this is a frame; [width] × [height] is the box it fits in.
 */
data class MediaThumbnail(val uri: Uri, val cacheKey: String, val width: Int = THUMBNAIL_PX, val height: Int = THUMBNAIL_PX)

/** Large enough for 3 columns on a 1440 px wide screen; one size so every zoom level shares the cache. */
const val THUMBNAIL_PX = 384

fun Media.thumbnailKey(): String = "thumb:$id:$sizeBytes"

class MediaThumbnailFetcher(
    private val data: MediaThumbnail,
    private val resolver: ContentResolver,
) : Fetcher {
    override suspend fun fetch(): FetchResult = coroutineScope {
        // loadThumbnail blocks and ignores coroutine cancellation; the signal stops it when the cell scrolls
        // away mid-fling, instead of decoding dozens of thumbnails nobody will see.
        val signal = CancellationSignal()
        val load = async(Dispatchers.IO) { resolver.loadThumbnail(data.uri, Size(data.width, data.height), signal) }
        val bitmap = try {
            load.await()
        } catch (e: CancellationException) {
            signal.cancel()
            throw e
        }
        ImageFetchResult(image = bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory : Fetcher.Factory<MediaThumbnail> {
        override fun create(data: MediaThumbnail, options: Options, imageLoader: ImageLoader): Fetcher =
            MediaThumbnailFetcher(data, options.context.contentResolver)
    }
}

class MediaThumbnailKeyer : Keyer<MediaThumbnail> {
    override fun key(data: MediaThumbnail, options: Options): String = data.cacheKey
}

@Composable
fun rememberThumbnailRequest(media: Media): ImageRequest {
    val context = LocalPlatformContext.current
    return remember(media.id, media.sizeBytes) {
        val key = media.thumbnailKey()
        ImageRequest.Builder(context)
            .data(MediaThumbnail(media.contentUri, key))
            .memoryCacheKey(key)
            .size(THUMBNAIL_PX)
            .diskCachePolicy(CachePolicy.DISABLED)
            .build()
    }
}

/** Full-resolution request that shows the cached thumbnail instantly while the original decodes. */
@Composable
fun rememberFullImageRequest(media: Media): ImageRequest {
    val context = LocalPlatformContext.current
    return remember(media.id, media.sizeBytes) {
        ImageRequest.Builder(context)
            .data(media.contentUri)
            .placeholderMemoryCacheKey(media.thumbnailKey())
            .diskCachePolicy(CachePolicy.DISABLED)
            .build()
    }
}

/**
 * The photo (or, for a video, a frame) decoded to fit the screen instead of at full resolution: a 50 MP
 * original is about 200 MB as a bitmap. Shows the grid thumbnail while it loads. The key depends only on
 * the item and size, so a prefetch and the view it is for share one memory cache entry.
 */
@Composable
fun rememberScreenImageRequest(media: Media): ImageRequest {
    val context = LocalPlatformContext.current
    val window = LocalWindowInfo.current.containerSize
    return remember(media.id, media.sizeBytes, window) {
        screenImageRequest(context, media, window.width.coerceAtLeast(THUMBNAIL_PX), window.height.coerceAtLeast(THUMBNAIL_PX))
    }
}

private fun screenImageRequest(context: PlatformContext, media: Media, width: Int, height: Int): ImageRequest {
    val key = "screen:${media.id}:${media.sizeBytes}:${width}x$height"
    return ImageRequest.Builder(context)
        .data(if (media.isVideo) MediaThumbnail(media.contentUri, key, width, height) else media.contentUri)
        .memoryCacheKey(key)
        .placeholderMemoryCacheKey(media.thumbnailKey())
        .size(width, height)
        .scale(Scale.FIT)
        .precision(Precision.INEXACT)
        .diskCachePolicy(CachePolicy.DISABLED)
        .build()
}
