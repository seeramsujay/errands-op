package io.github.seeramsujay.errands.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.seeramsujay.errands.core.Categories
import io.github.seeramsujay.errands.core.Haversine
import io.github.seeramsujay.errands.engine.LayoutLearning
import io.github.seeramsujay.errands.model.Store
import io.github.seeramsujay.errands.ui.LocalController
import io.github.seeramsujay.errands.ui.LocalNav
import io.github.seeramsujay.errands.ui.Routes
import io.github.seeramsujay.errands.ui.components.CategoryBlob
import io.github.seeramsujay.errands.ui.components.EmptyState
import io.github.seeramsujay.errands.ui.components.Tag
import io.github.seeramsujay.errands.ui.components.formatDistance
import java.time.Instant

@Composable
fun StoresScreen(outer: PaddingValues) {
    val c = LocalController.current
    val nav = LocalNav.current
    val stores by c.stores.collectAsStateWithLifecycle()
    val settings by c.settings.collectAsStateWithLifecycle()
    val geo by c.geofenceStatus.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        LazyColumn(
            contentPadding = PaddingValues(bottom = outer.calculateBottomPadding() + 100.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp)) {
                    Text("Stores", style = MaterialTheme.typography.displaySmall)
                    Text("Where you shop, and the aisle order each one has learned", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (stores.isEmpty()) item {
                EmptyState(Icons.Rounded.Storefront, "No stores yet", "Add the shops and offices you visit so routes can be planned.")
            }
            items(stores, key = { it.id }) { store ->
                StoreCard(
                    store,
                    distance = if (settings.homeIsSet) Haversine.distance(settings.homeLat!!, settings.homeLon!!, store.latitude, store.longitude) else null,
                    here = geo.isInside && geo.store?.id == store.id,
                    expanded = expanded == store.id,
                    onExpand = { expanded = if (expanded == store.id) null else store.id },
                    onEdit = { nav.navigate(Routes.store(store.id)) },
                )
            }
        }
        ExtendedFloatingActionButton(
            onClick = { nav.navigate(Routes.store(null)) },
            icon = { Icon(Icons.Rounded.Add, null) },
            text = { Text("Add store") },
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = outer.calculateBottomPadding() + 16.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoreCard(store: Store, distance: Double?, here: Boolean, expanded: Boolean, onExpand: () -> Unit, onEdit: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val c = LocalController.current
    val open = remember(store) { store.isOpenAt(Instant.now()) }
    Surface(
        onClick = onExpand,
        shape = MaterialTheme.shapes.large,
        color = if (here) s.primaryContainer else s.surfaceContainerLow,
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(if (here) s.primary else s.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        store.name.take(1).uppercase(),
                        style = MaterialTheme.typography.titleLarge,
                        color = if (here) s.onPrimary else s.onSecondaryContainer,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(store.name, style = MaterialTheme.typography.titleMedium)
                    Text(listOfNotNull(distance?.let { "${formatDistance(it)} from home" }, store.formattedHours).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                }
                if (here) Tag("You're here", s.primary, s.onPrimary)
                else Tag(if (open) "Open" else "Closed", if (open) s.secondaryContainer else s.errorContainer, if (open) s.onSecondaryContainer else s.onErrorContainer)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                store.supportedCategories.take(7).forEach { CategoryBlob(it, size = 28.dp) }
                if (store.supportedCategories.size > 7) Text("+${store.supportedCategories.size - 7}", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = s.onSurfaceVariant)
            }
            AnimatedVisibility(expanded) {
                val edges by c.storeEdges(store.id).collectAsStateWithLifecycle(emptyList())
                val visits by c.storeVisitCount(store.id).collectAsStateWithLifecycle(0)
                Column(Modifier.padding(top = 16.dp)) {
                    Text("Learned walk order", style = MaterialTheme.typography.titleSmall, color = s.primary)
                    Spacer(Modifier.height(4.dp))
                    val dag = remember(edges) { LayoutLearning.deriveDag(edges) }
                    val nodes = remember(dag) { dag.flatMap { listOf(it.fromCategory, it.toCategory) }.distinct() }
                    if (dag.isEmpty()) {
                        Text(
                            "Nothing learned yet. Tick items off while you're inside and the aisle order builds up after each visit.",
                            style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant,
                        )
                    } else {
                        val order = remember(nodes, dag) { LayoutLearning.topoSort(nodes, dag) }
                        FlowRow(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                            order.forEachIndexed { i, cat ->
                                Tag(Categories.label(cat), s.surfaceContainerHighest, s.onSurface, icon = io.github.seeramsujay.errands.ui.components.categoryLook(cat).icon)
                                if (i < order.lastIndex) Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(14.dp), tint = s.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${dag.size} learned link${if (dag.size == 1) "" else "s"} · $visits visit${if (visits == 1) "" else "s"} recorded",
                            style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.FilledTonalButton(onClick = onEdit) {
                            Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Edit")
                        }
                        androidx.compose.material3.OutlinedButton(onClick = { c.enterStore(store) }, enabled = !here) { Text("I'm here") }
                    }
                }
            }
        }
    }
}
