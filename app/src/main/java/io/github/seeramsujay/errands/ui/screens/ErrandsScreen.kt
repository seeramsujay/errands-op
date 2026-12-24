package io.github.seeramsujay.errands.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.seeramsujay.errands.core.Categories
import io.github.seeramsujay.errands.model.ActiveRoute
import io.github.seeramsujay.errands.model.TodoItem
import io.github.seeramsujay.errands.ui.LocalController
import io.github.seeramsujay.errands.ui.LocalNav
import io.github.seeramsujay.errands.ui.LocalSnackbar
import io.github.seeramsujay.errands.ui.Routes
import io.github.seeramsujay.errands.ui.components.CategoryBlob
import io.github.seeramsujay.errands.ui.components.EmptyState
import io.github.seeramsujay.errands.ui.components.RoundCheck
import io.github.seeramsujay.errands.ui.components.StatusPill
import io.github.seeramsujay.errands.ui.components.Tag
import io.github.seeramsujay.errands.ui.components.formatDuration
import io.github.seeramsujay.errands.ui.components.haPill
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.time.LocalTime

private enum class Filter(val label: String) { ALL("All"), TODO("To do"), COLD("Cold"), PINNED("Pinned"), DONE("Done") }

@Composable
fun ErrandsScreen(outer: PaddingValues) {
    val c = LocalController.current
    val nav = LocalNav.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    val items by c.items.collectAsStateWithLifecycle()
    val route by c.route.collectAsStateWithLifecycle()
    val ha by c.haState.collectAsStateWithLifecycle()
    val geo by c.geofenceStatus.collectAsStateWithLifecycle()
    val solving by c.isSolving.collectAsStateWithLifecycle()

    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var editing by remember { mutableStateOf<TodoItem?>(null) }
    var adding by remember { mutableStateOf(false) }

    val visible = remember(items, filter) {
        when (filter) {
            Filter.ALL -> items
            Filter.TODO -> items.filter { !it.isCompleted }
            Filter.COLD -> items.filter { it.isPerishable }
            Filter.PINNED -> items.filter { it.isPinned }
            Filter.DONE -> items.filter { it.isCompleted }
        }
    }
    // Local copy so drags feel instant; committed to the DB when the drag ends.
    val local = remember { mutableStateListOf<TodoItem>() }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(visible) { if (!dragging) { local.clear(); local.addAll(visible) } }
    var dragStartIds by remember { mutableStateOf<List<String>>(emptyList()) }

    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val f = local.indexOfFirst { it.id == from.key }
        val t = local.indexOfFirst { it.id == to.key }
        if (f >= 0 && t >= 0) {
            local.add(t, local.removeAt(f))
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }

    val stores by c.stores.collectAsStateWithLifecycle()
    // "Stop n" badges come from the current route, not from the items themselves.
    val stopOf = remember(route) {
        route?.stops?.flatMap { s -> s.record.itemIds.map { it to s.sequence } }?.toMap().orEmpty()
    }
    val pending = items.count { !it.isCompleted }
    val cold = items.count { !it.isCompleted && it.isPerishable }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = outer.calculateBottomPadding() + 112.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "header") {
                Header(
                    pending = pending, cold = cold,
                    pill = { StatusPill(haPill(ha), onClick = { nav.navigate(Routes.SETTINGS) }) },
                )
            }
            item(key = "banners") {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AnimatedVisibility(geo.isInside && geo.store != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        InStoreBanner(geo.store?.name.orEmpty()) { nav.navigate(Routes.IN_STORE) }
                    }
                    AnimatedVisibility(geo.phase == io.github.seeramsujay.errands.engine.GeofencePhase.PENDING_ENTRY, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        DwellCard(geo.store?.name.orEmpty(), geo.dwellSeconds)
                    }
                    if (stores.isEmpty()) {
                        SetupCard(
                            onAddStore = { nav.navigate(Routes.store(null)) },
                            onSample = { c.loadSampleData() },
                        )
                    }
                    route?.takeIf { it.stops.isNotEmpty() && pending > 0 }?.let { r ->
                        RouteSummaryCard(r) { nav.navigate(Routes.ROUTE) }
                    }
                }
            }
            item(key = "filters") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(Filter.entries.toList()) { f ->
                        val count = when (f) {
                            Filter.ALL -> items.size
                            Filter.TODO -> pending
                            Filter.COLD -> items.count { it.isPerishable }
                            Filter.PINNED -> items.count { it.isPinned }
                            Filter.DONE -> items.size - pending
                        }
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = { Text("${f.label}  $count") },
                            shape = RoundedCornerShape(50),
                        )
                    }
                    if (items.any { it.isCompleted }) item {
                        FilterChip(
                            selected = false,
                            onClick = { c.clearCompleted() },
                            label = { Text("Clear done") },
                            leadingIcon = { Icon(Icons.Rounded.DeleteSweep, null, Modifier.size(18.dp)) },
                            shape = RoundedCornerShape(50),
                        )
                    }
                }
            }
            if (local.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        Icons.Rounded.CheckCircle,
                        if (filter == Filter.ALL) "All clear" else "Nothing here",
                        if (filter == Filter.ALL) "Add what you need and tap \"I'm going out\" to plan the trip." else "No errands match this filter.",
                    )
                }
            }
            items(local, key = { it.id }) { item ->
                ReorderableItem(reorder, key = item.id) { isDragging ->
                    val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp, label = "lift")
                    ErrandRow(
                        item = item,
                        stop = stopOf[item.id],
                        isDragging = isDragging,
                        elevation = elevation.value,
                        onToggle = {
                            haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                            c.toggleCompleted(item.id)
                        },
                        onPin = { c.togglePin(item.id) },
                        onEdit = { editing = item },
                        onDelete = {
                            c.deleteItem(item.id)
                            scope.launch {
                                val res = snackbar.showSnackbar("Deleted \"${item.summary}\"", "Undo", duration = SnackbarDuration.Short)
                                if (res == SnackbarResult.ActionPerformed) c.restoreItem(item)
                            }
                        },
                        handle = {
                            Icon(
                                Icons.Rounded.DragIndicator, "Reorder",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .draggableHandle(
                                        onDragStarted = {
                                            dragging = true
                                            dragStartIds = local.map { it.id }
                                            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                        },
                                        onDragStopped = {
                                            dragging = false
                                            val movedId = item.id
                                            val from = dragStartIds.indexOf(movedId)
                                            val to = local.indexOfFirst { it.id == movedId }
                                            if (from >= 0 && to >= 0 && from != to) c.reorder(dragStartIds, from, to)
                                            haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                        },
                                    )
                                    .padding(12.dp),
                            )
                        },
                    )
                }
            }
        }

        // Floating actions
        Row(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = outer.calculateBottomPadding() + 16.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FloatingActionButton(
                onClick = { adding = true },
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(20.dp),
            ) { Icon(Icons.Rounded.Add, "Add errand") }
            ExtendedFloatingActionButton(
                onClick = {
                    if (solving) return@ExtendedFloatingActionButton
                    scope.launch {
                        if (c.solveRoute() != null) nav.navigate(Routes.ROUTE)
                    }
                },
                expanded = true,
                icon = {
                    if (solving) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = MaterialTheme.colorScheme.onPrimary)
                    else Icon(Icons.Rounded.Navigation, null)
                },
                text = { Text(if (solving) "Planning…" else "I'm going out", fontWeight = FontWeight.SemiBold) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(24.dp),
            )
        }
    }

    if (adding) {
        ItemEditorSheet(null, onDismiss = { adding = false }) { d -> c.addItem(d.summary, d.description, d.category, d.perishable) }
    }
    editing?.let { e ->
        ItemEditorSheet(e, onDismiss = { editing = null }) { d -> c.editItem(e.id, d.summary, d.description, d.category, d.perishable) }
    }
}

@Composable
private fun Header(pending: Int, cold: Int, pill: @Composable () -> Unit) {
    val greeting = when (LocalTime.now().hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Night owl run?"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 24.dp, end = 16.dp, top = 20.dp, bottom = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(greeting, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            pill()
        }
        Spacer(Modifier.height(4.dp))
        Text("Errands", style = MaterialTheme.typography.displayMedium)
        Spacer(Modifier.height(4.dp))
        val summary = when {
            pending == 0 -> "Nothing left to pick up"
            cold > 0 -> "$pending to pick up · $cold to keep cold"
            else -> "$pending to pick up"
        }
        Text(summary, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SetupCard(onAddStore: () -> Unit, onSample: () -> Unit) {
    val s = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = s.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text("Add the places you shop", style = MaterialTheme.typography.titleMedium, color = s.onSecondaryContainer)
            Spacer(Modifier.height(4.dp))
            Text(
                "Routes are planned across your stores, so add a few first — or look around with sample data.",
                style = MaterialTheme.typography.bodyMedium, color = s.onSecondaryContainer.copy(alpha = 0.85f),
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button(onClick = onAddStore) { Text("Add a store") }
                androidx.compose.material3.TextButton(onClick = onSample) { Text("Try sample data") }
            }
        }
    }
}

@Composable
private fun InStoreBanner(store: String, onOpen: () -> Unit) {
    val s = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(Brush.linearGradient(listOf(s.primaryContainer, s.tertiaryContainer)))
            .clickable(onClick = onOpen)
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(s.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.ShoppingBag, null, tint = s.onPrimary)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("You're at $store", style = MaterialTheme.typography.titleMedium, color = s.onPrimaryContainer)
                Text("Shop in your usual aisle order", style = MaterialTheme.typography.bodyMedium, color = s.onPrimaryContainer.copy(alpha = 0.8f))
            }
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = s.onPrimaryContainer)
        }
    }
}

@Composable
private fun DwellCard(store: String, seconds: Int) {
    val total = io.github.seeramsujay.errands.core.Constants.ENTRY_DWELL_SECONDS
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Text("Arriving at $store…", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))
            androidx.compose.material3.LinearProgressIndicator(
                progress = { seconds / total.toFloat() },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
            )
            Spacer(Modifier.height(6.dp))
            Text("Shopping mode starts in ${total - seconds}s", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f))
        }
    }
}

@Composable
private fun RouteSummaryCard(route: ActiveRoute, onOpen: () -> Unit) {
    val s = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.large,
        color = s.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(s.tertiaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Route, null, tint = s.onTertiaryContainer)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Planned route", style = MaterialTheme.typography.titleSmall)
                Text(
                    "${route.stops.size} stops · ${formatDuration(route.record.totalDurationSeconds)}" +
                        if (route.warnings.isNotEmpty()) " · ${route.warnings.size} heads-up" else "",
                    style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = s.onSurfaceVariant)
        }
    }
}

@Composable
private fun ErrandRow(
    item: TodoItem,
    stop: Int?,
    isDragging: Boolean,
    elevation: Float,
    onToggle: () -> Unit,
    onPin: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    handle: @Composable () -> Unit,
) {
    val s = MaterialTheme.colorScheme
    val dismiss = rememberSwipeToDismissBoxState()
    LaunchedEffect(dismiss.currentValue) {
        when (dismiss.currentValue) {
            SwipeToDismissBoxValue.EndToStart -> onDelete()
            SwipeToDismissBoxValue.StartToEnd -> { onToggle(); dismiss.snapTo(SwipeToDismissBoxValue.Settled) }
            else -> Unit
        }
    }
    val container by animateColorAsState(if (isDragging) s.surfaceContainerHighest else s.surfaceContainerLow, label = "row")

    SwipeToDismissBox(
        state = dismiss,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        backgroundContent = {
            val toDelete = dismiss.targetValue == SwipeToDismissBoxValue.EndToStart
            val toDone = dismiss.targetValue == SwipeToDismissBoxValue.StartToEnd
            val bg = when { toDelete -> s.errorContainer; toDone -> s.primaryContainer; else -> s.surfaceContainer }
            Box(
                Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).background(bg).padding(horizontal = 24.dp),
                contentAlignment = if (toDelete) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                if (toDelete) Icon(Icons.Rounded.Delete, null, tint = s.onErrorContainer)
                if (toDone) Icon(Icons.Rounded.CheckCircle, null, tint = s.onPrimaryContainer)
            }
        },
    ) {
        Surface(
            onClick = onEdit,
            shape = MaterialTheme.shapes.large,
            color = container,
            shadowElevation = elevation.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(start = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundCheck(item.isCompleted, onToggle)
                Spacer(Modifier.width(4.dp))
                CategoryBlob(item.category, dim = item.isCompleted, size = 40.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f).alpha(if (item.isCompleted) 0.55f else 1f)) {
                    Text(
                        item.summary,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        textDecoration = if (item.isCompleted) TextDecoration.LineThrough else null,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    val sub = item.description ?: Categories.label(item.category)
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val showTags = (stop != null && !item.isCompleted) || item.isPerishable
                    if (showTags) {
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            stop?.takeIf { !item.isCompleted }?.let {
                                Tag("Stop $it", s.primaryContainer, s.onPrimaryContainer, icon = Icons.Rounded.Route)
                            }
                            if (item.isPerishable) Tag("Cold", s.tertiaryContainer, s.onTertiaryContainer, icon = Icons.Rounded.AcUnit)
                        }
                    }
                }
                IconButton(onClick = onPin) {
                    Icon(
                        if (item.isPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                        if (item.isPinned) "Unpin" else "Pin order",
                        tint = if (item.isPinned) s.primary else s.onSurfaceVariant.copy(alpha = 0.5f),
                    )
                }
                handle()
            }
        }
    }
}
