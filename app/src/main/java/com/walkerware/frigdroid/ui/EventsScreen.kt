package com.walkerware.frigdroid.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.walkerware.frigdroid.R
import com.walkerware.frigdroid.data.EventItem
import com.walkerware.frigdroid.data.FrigateClient
import com.walkerware.frigdroid.data.FrigateRepository
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val COMMON_LABELS = listOf(
    "person", "car", "bicycle", "motorcycle", "bus", "truck",
    "dog", "cat", "bird", "train", "boat", "airplane", "horse", "sheep", "cow",
)

private val TIME_FORMAT = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventsScreen(onOpenEvent: (Int, List<EventItem>) -> Unit, onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    val cameras by FrigateRepository.cameras.collectAsState()
    val loggedIn by FrigateRepository.loggedIn.collectAsState()
    var cameraFilter by remember { mutableStateOf<Set<String>>(emptySet()) }
    var labelFilter by remember { mutableStateOf<Set<String>>(emptySet()) }
    var events by remember { mutableStateOf<List<EventItem>>(emptyList()) }
    var offset by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var endReached by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var timeFilter by remember { mutableIntStateOf(0) } // 0 = all, 1 = 24h, 2 = week
    var searchQuery by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()

    LaunchedEffect(Unit) {
        FrigateRepository.refreshCameras()
    }

    fun load(reset: Boolean) {
        if (loading || (!reset && endReached)) return
        loading = true
        scope.launch {
            try {
                val nowSec = System.currentTimeMillis() / 1000.0
                val after = when (timeFilter) {
                    1 -> nowSec - 24 * 3600
                    2 -> nowSec - 7 * 24 * 3600
                    else -> null
                }
                val page = FrigateClient.fetchEvents(cameraFilter, labelFilter, if (reset) 0 else offset, afterEpochSec = after)
                if (reset) {
                    events = page
                    offset = page.size
                } else {
                    events = events + page
                    offset += page.size
                }
                endReached = page.size < 48
                error = null
            } catch (e: Exception) {
                error = e.message
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(cameraFilter, labelFilter, timeFilter) {
        endReached = false
        load(true)
    }

    val nearEnd by remember {
        derivedStateOf {
            val info = gridState.layoutInfo
            val total = info.totalItemsCount
            total > 0 && (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= total - 6
        }
    }
    LaunchedEffect(nearEnd) {
        if (nearEnd) load(false)
    }

    val visibleEvents = remember(events, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) events
        else events.filter {
            it.camera.lowercase().contains(q) || it.label.lowercase().contains(q) ||
                it.subLabel.lowercase().contains(q) || it.id.lowercase().contains(q)
        }
    }

    val labelOptions = remember(events) {
        (COMMON_LABELS + events.map { it.label }.filter { it.isNotEmpty() }).distinct()
    }

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Text(
            text = stringResource(R.string.tab_events),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
        )
        if (!loggedIn && cameras.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.events_not_connected), style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = onOpenSettings) { Text(stringResource(R.string.action_open_settings)) }
                }
            }
            return@Column
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 4.dp)) {
            item {
                FilterChip(
                    selected = cameraFilter.isEmpty(),
                    onClick = { cameraFilter = emptySet() },
                    label = { Text(stringResource(R.string.filter_all_cameras)) },
                )
            }
            items(cameras) { cam ->
                FilterChip(
                    selected = cam in cameraFilter,
                    onClick = { cameraFilter = if (cam in cameraFilter) cameraFilter - cam else cameraFilter + cam },
                    label = { Text(cam) },
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            item {
                FilterChip(
                    selected = labelFilter.isEmpty(),
                    onClick = { labelFilter = emptySet() },
                    label = { Text(stringResource(R.string.filter_all_objects)) },
                )
            }
            items(labelOptions) { label ->
                FilterChip(
                    selected = label in labelFilter,
                    onClick = { labelFilter = if (label in labelFilter) labelFilter - label else labelFilter + label },
                    label = { Text(label) },
                )
            }
        }
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            label = { Text(stringResource(R.string.events_search)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            item {
                FilterChip(
                    selected = timeFilter == 0,
                    onClick = { timeFilter = 0 },
                    label = { Text(stringResource(R.string.filter_time_all)) },
                )
            }
            item {
                FilterChip(
                    selected = timeFilter == 1,
                    onClick = { timeFilter = 1 },
                    label = { Text(stringResource(R.string.filter_time_24h)) },
                )
            }
            item {
                FilterChip(
                    selected = timeFilter == 2,
                    onClick = { timeFilter = 2 },
                    label = { Text(stringResource(R.string.filter_time_week)) },
                )
            }
        }
        when {
            error != null && events.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(error!!, style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = { load(true) }) { Text(stringResource(R.string.action_retry)) }
                }
            }
            events.isEmpty() && loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            visibleEvents.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.events_empty), style = MaterialTheme.typography.bodyLarge)
            }
            else -> LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(visibleEvents, key = { _, e -> e.id }) { index, event ->
                    Card(onClick = { onOpenEvent(index, visibleEvents) }) {
                        Column {
                            val request = ImageRequest.Builder(LocalContext.current)
                                .data(FrigateClient.thumbnailUrl(event.id))
                                .crossfade(true)
                                .build()
                            AsyncImage(
                                model = request,
                                contentDescription = event.label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f),
                            )
                            Text(
                                "${event.camera} · ${event.label}",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                maxLines = 1,
                            )
                            Text(
                                TIME_FORMAT.format(Date((event.startTime * 1000).toLong())),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (loading) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(3) }) {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        }
    }
}
