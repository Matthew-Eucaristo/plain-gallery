package app.plaingallery.feature.viewer

import android.content.Context
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.compose.ContentFrame
import app.plaingallery.core.data.Codecs
import app.plaingallery.core.data.contentUri
import app.plaingallery.core.model.Media
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The video inside [media] if it is a JPEG motion photo, else null. Reads only the XMP header and the
 * first bytes of the video (to check it really is an MP4); the file is never copied or changed.
 */
internal suspend fun findMotionVideo(context: Context, media: Media): EmbeddedVideo? {
    if (media.isVideo || !media.mimeType.equals("image/jpeg", ignoreCase = true)) return null
    return withContext(Dispatchers.IO) {
        try {
            val pfd = context.contentResolver.openFileDescriptor(media.contentUri, "r") ?: return@withContext null
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                val length = pfd.statSize
                if (length <= 0) return@use null
                val xmp = JpegXmp.read(input.buffered(XMP_BUFFER_BYTES)) ?: return@use null
                val video = MotionPhoto.parse(xmp, length) ?: return@use null
                val header = ByteArray(8)
                input.channel.position(video.start)
                var read = 0
                while (read < header.size) {
                    val n = input.read(header, read, header.size - read)
                    if (n < 0) break
                    read += n
                }
                video.takeIf { MotionPhoto.isMp4(header) }
            }
        } catch (e: IOException) {
            Log.w("MotionPhoto", "Could not read ${media.id}", e)
            null
        } catch (e: SecurityException) {
            Log.w("MotionPhoto", "No access to ${media.id}", e)
            null
        }
    }
}

/**
 * Plays the embedded video of a motion photo once, over the photo, straight from its byte range in the
 * original file. Tapping toggles the viewer chrome like the photo does; [onEnded] fires when it is done.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun MotionVideo(media: Media, video: EmbeddedVideo, holder: ViewerPlayer, onTap: () -> Unit, onEnded: () -> Unit) {
    val context = LocalContext.current
    val player = holder.player
    val ended by rememberUpdatedState(onEnded)
    DisposableEffect(player, media.id, video) {
        // ViewerPlayer retries the first decoder failure with software decoders; a second one is final.
        var retried = holder.preferSoftware
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) ended()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!Codecs.isDecoderError(error.errorCode) || retried) ended() else retried = true
            }
        }
        val upstream = DefaultDataSource.Factory(context)
        val source = ProgressiveMediaSource.Factory { ByteRangeDataSource(upstream.createDataSource(), video) }
            .createMediaSource(MediaItem.fromUri(media.contentUri))
        player.addListener(listener)
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.setMediaSource(source)
        player.prepare()
        player.playWhenReady = true
        onDispose {
            player.removeListener(listener)
            player.stop()
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTap),
    ) {
        // No shutter: the photo underneath stays visible until the first video frame.
        ContentFrame(player = player, modifier = Modifier.fillMaxSize(), shutter = {})
    }
}

/** Presents [range] of the upstream file as a whole file, so the MP4 extractor sees just the video. */
@OptIn(UnstableApi::class)
private class ByteRangeDataSource(private val upstream: DataSource, private val range: EmbeddedVideo) : DataSource by upstream {
    override fun open(dataSpec: DataSpec): Long {
        val remaining = (range.length - dataSpec.position).coerceAtLeast(0)
        val length = if (dataSpec.length == C.LENGTH_UNSET.toLong()) remaining else minOf(dataSpec.length, remaining)
        return upstream.open(dataSpec.buildUpon().setPosition(range.start + dataSpec.position).setLength(length).build())
    }
}

private const val XMP_BUFFER_BYTES = 64 * 1024
