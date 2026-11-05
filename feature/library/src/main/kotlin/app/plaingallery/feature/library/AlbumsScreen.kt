package app.plaingallery.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plaingallery.core.model.Album
import app.plaingallery.core.model.Media
import app.plaingallery.core.model.MediaCollection
import app.plaingallery.core.model.MediaSource
import app.plaingallery.core.ui.LocalDataGraph
import app.plaingallery.core.ui.image.rememberThumbnailRequest
import coil3.compose.AsyncImage
import app.plaingallery.core.ui.R as UiR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumsScreen(
    onOpenCollection: (MediaCollection) -> Unit,
    onOpenPeople: () -> Unit,
    onOpenPerson: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    bottomPadding: Dp,
) {
    val graph = LocalDataGraph.current
    val library by graph.media.library.collectAsStateWithLifecycle()
    val albums = library?.albums.orEmpty()
    val faceGrouping by graph.settings.faceGrouping.collectAsStateWithLifecycle(initialValue = false)
    val faceProgress by graph.faces.progress.collectAsStateWithLifecycle()
    val people = library?.people.orEmpty()
    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_albums)) },
                actions = { SettingsButton(onOpenSettings) },
                scrollBehavior = scroll,
            )
        },
    ) { inner ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = inner.calculateTopPadding() + 8.dp,
                bottom = bottomPadding + 16.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "shortcuts", span = { GridItemSpan(maxLineSpan) }, contentType = "shortcuts") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Shortcut(R.string.title_favorites, rememberVectorPainter(Icons.Filled.Favorite), Modifier.weight(1f)) {
                            onOpenCollection(MediaCollection.Favorites)
                        }
                        Shortcut(R.string.title_videos, painterResource(UiR.drawable.ic_video), Modifier.weight(1f)) {
                            onOpenCollection(MediaCollection.Videos)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Shortcut(R.string.title_screenshots, painterResource(UiR.drawable.ic_screenshot), Modifier.weight(1f)) {
                            onOpenCollection(MediaCollection.Inbox(MediaSource.Screenshot))
                        }
                        Shortcut(R.string.title_trash, painterResource(UiR.drawable.ic_restore), Modifier.weight(1f)) {
                            onOpenCollection(MediaCollection.Trash)
                        }
                    }
                }
            }
            if (faceGrouping && (people.isNotEmpty() || faceProgress.running)) {
                item(key = "people", span = { GridItemSpan(maxLineSpan) }, contentType = "people") {
                    PeopleSection(people, faceProgress, onOpenPerson = { onOpenPerson(it.id) }, onSeeAll = onOpenPeople)
                }
            }
            val userAlbums = library?.userAlbums.orEmpty()
            if (userAlbums.isNotEmpty()) {
                item(key = "my-albums", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    Text(stringResource(R.string.my_albums), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                }
                items(userAlbums, key = { "user-${it.id}" }, contentType = { "album" }) { album ->
                    Tile(album.name, album.count, album.cover) { onOpenCollection(MediaCollection.UserAlbum(album.id)) }
                }
                item(key = "folders", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    Text(stringResource(R.string.folders), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                }
            }
            items(albums, key = { it.bucketId }, contentType = { "album" }) { album ->
                AlbumTile(album) { onOpenCollection(MediaCollection.Album(album.bucketId)) }
            }
        }
    }
}

@Composable
private fun Shortcut(title: Int, icon: Painter, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(22.dp))
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
private fun AlbumTile(album: Album, onClick: () -> Unit) = Tile(album.name, album.count, album.cover, onClick)

@Composable
private fun Tile(name: String, count: Int, cover: Media?, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            if (cover != null) {
                AsyncImage(
                    model = rememberThumbnailRequest(cover),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Text(
            name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(count.toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
