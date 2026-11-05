package app.plaingallery.feature.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plaingallery.core.model.DuplicateGroup
import app.plaingallery.core.model.Media
import app.plaingallery.core.ui.EmptyState
import app.plaingallery.core.ui.LocalDataGraph
import app.plaingallery.core.ui.actions.rememberMediaActions
import app.plaingallery.core.ui.browser.rememberTrashWithUndo
import app.plaingallery.core.ui.format.formatBytes
import app.plaingallery.core.ui.format.sourceLabel
import app.plaingallery.core.ui.image.rememberThumbnailRequest
import coil3.compose.AsyncImage
import app.plaingallery.core.ui.R as UiR

/**
 * Byte-identical copies, one group per file. One copy of each is suggested to keep (tap another to keep
 * that instead); the rest go to the system Trash in one step, with Undo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicatesScreen(onBack: () -> Unit) {
    val graph = LocalDataGraph.current
    val library by graph.media.library.collectAsStateWithLifecycle()
    val items = library?.items
    var progress by remember { mutableFloatStateOf(0f) }
    // Re-checked whenever the media list changes (e.g. after trashing); hashes are cached, so that is quick.
    val groups by produceState<List<DuplicateGroup>?>(null, items) {
        if (items != null) value = graph.duplicates.find(items) { done, total -> progress = done.toFloat() / total }
    }
    val keepIds = remember { mutableStateMapOf<String, Long>() }
    val snackbar = remember { SnackbarHostState() }
    val trash = rememberTrashWithUndo(rememberMediaActions(), snackbar)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.duplicates_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(UiR.string.action_back)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        val current = groups
        when {
            current == null -> Column(
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxSize().padding(inner).padding(32.dp),
            ) {
                Text(stringResource(R.string.duplicates_checking), style = MaterialTheme.typography.bodyLarge)
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }
            current.isEmpty() -> Box(Modifier.padding(inner)) {
                EmptyState(stringResource(R.string.duplicates_none), body = stringResource(R.string.duplicates_none_body))
            }
            else -> {
                val extras = current.flatMap { it.extras(keepIds[it.key] ?: it.keep.id) }
                LazyColumn(
                    contentPadding = PaddingValues(top = inner.calculateTopPadding(), bottom = inner.calculateBottomPadding() + 16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item(key = "summary") {
                        Summary(extras, onTrash = { trash(extras) })
                    }
                    items(current, key = { it.key }) { group ->
                        GroupRow(group, keepId = keepIds[group.key] ?: group.keep.id, onKeep = { keepIds[group.key] = it })
                    }
                }
            }
        }
    }
}

@Composable
private fun Summary(extras: List<Media>, onTrash: () -> Unit) {
    val bytes = extras.sumOf { it.sizeBytes }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                pluralStringResource(R.plurals.duplicates_extra, extras.size, extras.size, formatBytes(bytes)),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(R.string.duplicates_hint), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onTrash, enabled = extras.isNotEmpty()) {
                Text(pluralStringResource(R.plurals.duplicates_trash, extras.size, extras.size))
            }
        }
    }
}

@Composable
private fun GroupRow(group: DuplicateGroup, keepId: Long, onKeep: (Long) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            pluralStringResource(R.plurals.duplicates_copies, group.copies.size, group.copies.size, formatBytes(group.keep.sizeBytes)),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            group.copies.forEach { media -> Copy(media, kept = media.id == keepId, onClick = { onKeep(media.id) }) }
        }
    }
}

@Composable
private fun Copy(media: Media, kept: Boolean, onClick: () -> Unit) {
    val label = sourceLabel(media)
    val state = stringResource(if (kept) R.string.duplicates_keep else R.string.duplicates_to_trash)
    val shape = RoundedCornerShape(12.dp)
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .width(COPY_SIZE)
            .selectable(selected = kept, onClick = onClick, role = Role.RadioButton)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                stateDescription = state
            },
    ) {
        Box(
            Modifier
                .size(COPY_SIZE)
                .clip(shape)
                .then(if (kept) Modifier.border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), shape) else Modifier),
        ) {
            AsyncImage(
                model = rememberThumbnailRequest(media),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(if (kept) 1f else 0.55f),
            )
            if (media.isVideo) {
                Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(32.dp))
            }
            if (kept) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(bottomEnd = 12.dp),
                    modifier = Modifier.align(Alignment.TopStart),
                ) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Check, null, Modifier.size(16.dp))
                        Text(state, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
        }
        Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private val COPY_SIZE = 112.dp
