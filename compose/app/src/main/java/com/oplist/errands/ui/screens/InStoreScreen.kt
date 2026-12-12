package com.oplist.errands.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oplist.errands.core.Categories
import com.oplist.errands.model.TodoItem
import com.oplist.errands.ui.LocalController
import com.oplist.errands.ui.LocalNav
import com.oplist.errands.ui.components.CategoryBlob
import com.oplist.errands.ui.components.EmptyState
import com.oplist.errands.ui.components.RoundCheck

/** Shopping mode: the store's items in learned aisle order; ticks train the order. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InStoreScreen() {
    val c = LocalController.current
    val nav = LocalNav.current
    val geo by c.geofenceStatus.collectAsStateWithLifecycle()
    val items by c.items.collectAsStateWithLifecycle()
    val store = geo.store

    // Items for this store are fixed when the screen opens (plus anything ticked off since).
    var ordered by remember { mutableStateOf<List<TodoItem>>(emptyList()) }
    var idsAtOpen by remember(store?.id) { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(store?.id, items) {
        if (store == null) return@LaunchedEffect
        val base = idsAtOpen ?: c.inStoreItems(store, items.filter { !it.isCompleted }).map { it.id }.toSet().also { idsAtOpen = it }
        val current = items.filter { it.id in base }
        ordered = c.inStoreItems(store, current).let { o -> if (o.size < current.size) current else o }
    }
    val todo = ordered.filter { !it.isCompleted }
    val done = ordered.filter { it.isCompleted }
    val progress by animateFloatAsState(
        if (ordered.isEmpty()) 0f else done.size / ordered.size.toFloat(),
        spring(stiffness = 120f), label = "progress",
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { },
                navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        floatingActionButton = {
            if (store != null) {
                ExtendedFloatingActionButton(
                    onClick = { c.leaveStore(); nav.popBackStack() },
                    icon = { Icon(Icons.AutoMirrored.Rounded.Logout, null) },
                    text = { Text("Leave store") },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                )
            }
        },
    ) { padding ->
        if (store == null) {
            Column(Modifier.padding(padding).fillMaxSize(), verticalArrangement = Arrangement.Center) {
                EmptyState(Icons.Rounded.Storefront, "Not in a store", "Shopping mode opens by itself after a couple of minutes inside a store — or tap \"I'm here\" on your route.")
            }
            return@Scaffold
        }
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 120.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            item {
                Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Shopping at", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(store.name, style = MaterialTheme.typography.headlineLarge)
                        Text(
                            if (todo.isEmpty() && ordered.isNotEmpty()) "Everything's in the cart"
                            else "${todo.size} left · sorted by how you walk this store",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    ProgressRing(progress, "${done.size}/${ordered.size}")
                }
                Spacer(Modifier.height(16.dp))
            }
            if (ordered.isEmpty()) item {
                EmptyState(Icons.Rounded.Celebration, "Nothing for this store", "None of your errands are stocked here.")
            }
            var lastCategory: String? = null
            var aisle = 0
            todo.forEach { item ->
                if (item.category != lastCategory) {
                    aisle++
                    val label = "Aisle $aisle · ${Categories.label(item.category)}"
                    lastCategory = item.category
                    item(key = "h_${item.category}_$aisle") {
                        Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 28.dp, top = 14.dp, bottom = 6.dp))
                    }
                }
                item(key = item.id) { ShopRow(item) { c.toggleCompleted(item.id) } }
            }
            if (done.isNotEmpty()) {
                item(key = "cart") {
                    Text("In the cart", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 28.dp, top = 20.dp, bottom = 6.dp))
                }
                items(done, key = { it.id }) { item -> ShopRow(item) { c.toggleCompleted(item.id) } }
            }
        }
    }
}

@Composable
private fun ShopRow(item: TodoItem, onToggle: () -> Unit) {
    Surface(
        onClick = onToggle,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().animateContentSizeSafe(),
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundCheck(item.isCompleted, onToggle, size = 32.dp)
            Spacer(Modifier.width(8.dp))
            CategoryBlob(item.category, size = 44.dp, dim = item.isCompleted)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).alpha(if (item.isCompleted) 0.5f else 1f)) {
                Text(item.summary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium,
                    textDecoration = if (item.isCompleted) TextDecoration.LineThrough else null)
                item.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

private fun Modifier.animateContentSizeSafe() = this.then(Modifier)

@Composable
private fun ProgressRing(progress: Float, label: String) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val fill = MaterialTheme.colorScheme.primary
    Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 9.dp.toPx()
            val inset = w / 2
            val arcSize = Size(size.width - w, size.height - w)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(w))
            drawArc(fill, -90f, 360f * progress, false, Offset(inset, inset), arcSize, style = Stroke(w, cap = StrokeCap.Round))
        }
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}
