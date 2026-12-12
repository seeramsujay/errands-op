package com.oplist.errands.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oplist.errands.model.RouteStop
import com.oplist.errands.model.SolverStatus
import com.oplist.errands.ui.LocalController
import com.oplist.errands.ui.LocalNav
import com.oplist.errands.ui.Routes
import com.oplist.errands.ui.components.CategoryBlob
import com.oplist.errands.ui.components.EmptyState
import com.oplist.errands.ui.components.Tag
import com.oplist.errands.ui.components.formatDistance
import com.oplist.errands.ui.components.formatDuration
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val hhmm = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteScreen() {
    val c = LocalController.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val route by c.route.collectAsStateWithLifecycle()
    val solving by c.isSolving.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val context = LocalContext.current

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Your route") },
                navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { scope.launch { c.solveRoute() } }, enabled = !solving) { Icon(Icons.Rounded.Refresh, "Re-plan") }
                    IconButton(onClick = { c.clearRoute(); nav.popBackStack() }) { Icon(Icons.Rounded.Close, "Clear route") }
                },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.largeTopAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        val r = route
        if (r == null || r.stops.isEmpty()) {
            Column(Modifier.padding(padding).fillMaxSize(), verticalArrangement = Arrangement.Center) {
                EmptyState(Icons.Rounded.Storefront, "No route", r?.warnings?.firstOrNull() ?: "Tap \"I'm going out\" on your list to plan one.")
            }
            return@Scaffold
        }
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 32.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            item {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat("Stops", r.stops.size.toString(), Modifier.weight(1f))
                    Stat("Distance", formatDistance(r.record.totalDistanceMeters), Modifier.weight(1f))
                    Stat("Time", formatDuration(r.record.totalDurationSeconds), Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                val (label, explain) = when (r.status) {
                    SolverStatus.OPTIMAL -> "Best route" to "Checked every combination of stores and order."
                    SolverStatus.FEASIBLE -> "Good route" to "Long list, so a fast heuristic planned this one."
                    SolverStatus.RELAXED -> "Tight on time" to "Not every store can be reached before it closes."
                    else -> "No route" to ""
                }
                Text(
                    "$label · $explain",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                if (r.warnings.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            r.warnings.forEach { w ->
                                Row {
                                    Icon(Icons.Rounded.WarningAmber, null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(w, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                TimelineNode(
                    first = true, last = false,
                    marker = { MarkerIcon(Icons.Rounded.Home) },
                ) {
                    Text("Leave now", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 14.dp))
                }
            }
            itemsIndexed(r.stops, key = { _, s -> s.record.id }) { _, stop ->
                TimelineNode(first = false, last = false, marker = { MarkerNumber(stop.sequence, stop.record.violatesClosingTime) }) {
                    StopCard(
                        stop,
                        onNavigate = {
                            stop.store?.let { s ->
                                val uri = Uri.parse("geo:${s.latitude},${s.longitude}?q=${s.latitude},${s.longitude}(${Uri.encode(s.name)})")
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                            }
                        },
                        onArrive = {
                            stop.store?.let { c.enterStore(it) }
                            nav.navigate(Routes.IN_STORE)
                        },
                    )
                }
            }
            item {
                TimelineNode(first = false, last = true, marker = { MarkerIcon(Icons.Rounded.Home) }) {
                    val end = r.stops.firstOrNull()?.let { java.time.Instant.ofEpochMilli(r.record.generatedAt).plusSeconds(r.record.totalDurationSeconds.toLong()) }
                    Text(
                        "Home" + (end?.let { " · around ${hhmm.format(it)}" } ?: ""),
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier) {
        Column(Modifier.padding(14.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TimelineNode(first: Boolean, last: Boolean, marker: @Composable () -> Unit, content: @Composable () -> Unit) {
    val line = MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.padding(horizontal = 16.dp).height(IntrinsicSize.Min)) {
        Box(Modifier.width(44.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            Canvas(Modifier.fillMaxSize()) {
                val x = size.width / 2
                val top = if (first) 24.dp.toPx() else 0f
                val bottom = if (last) 24.dp.toPx() else size.height
                drawLine(line, Offset(x, top), Offset(x, bottom), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, 10.dp.toPx())))
            }
            Box(Modifier.padding(top = 6.dp)) { marker() }
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).padding(bottom = 12.dp)) { content() }
    }
}

@Composable
private fun MarkerIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun MarkerNumber(n: Int, late: Boolean) {
    val s = MaterialTheme.colorScheme
    Box(
        Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(if (late) s.error else s.primary),
        contentAlignment = Alignment.Center,
    ) {
        Text("$n", style = MaterialTheme.typography.titleMedium, color = if (late) s.onError else s.onPrimary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StopCard(stop: RouteStop, onNavigate: () -> Unit, onArrive: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val store = stop.store
    Surface(shape = MaterialTheme.shapes.large, color = s.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(store?.name ?: "Removed store", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Arrive ${hhmm.format(stop.arrival)} · leave ${hhmm.format(stop.departure)}",
                        style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant,
                    )
                }
                Text(store?.formattedHours.orEmpty(), style = MaterialTheme.typography.labelMedium, color = s.onSurfaceVariant)
            }
            val tags = buildList {
                if (stop.record.hasPerishable) add(Triple("Cold items", Icons.Rounded.AcUnit, 0))
                if (stop.record.isUserPinned) add(Triple("Pinned", Icons.Rounded.PushPin, 1))
                if (stop.record.waitSeconds >= 300) add(Triple("${stop.record.waitSeconds / 60} min wait", Icons.Rounded.HourglassTop, 2))
            }
            if (tags.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.forEach { (t, icon, kind) ->
                        val (bg, fg) = when (kind) {
                            0 -> s.tertiaryContainer to s.onTertiaryContainer
                            1 -> s.primaryContainer to s.onPrimaryContainer
                            else -> s.secondaryContainer to s.onSecondaryContainer
                        }
                        Tag(t, bg, fg, icon)
                    }
                }
            }
            stop.record.warningMessage?.takeIf { stop.record.violatesClosingTime }?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = s.error)
            }
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                stop.items.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CategoryBlob(item.category, size = 30.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(item.summary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onNavigate, contentPadding = PaddingValues(horizontal = 16.dp)) {
                    Icon(Icons.Rounded.Directions, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Directions")
                }
                Button(onClick = onArrive, contentPadding = PaddingValues(horizontal = 16.dp)) { Text("I'm here") }
            }
        }
    }
}
