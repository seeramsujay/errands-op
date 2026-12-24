package io.github.seeramsujay.errands.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.net.toUri
import io.github.seeramsujay.errands.core.Haversine
import io.github.seeramsujay.errands.engine.GeofencePhase
import io.github.seeramsujay.errands.model.Store
import io.github.seeramsujay.errands.ui.LocalController
import io.github.seeramsujay.errands.ui.LocalNav
import io.github.seeramsujay.errands.ui.Routes
import io.github.seeramsujay.errands.ui.components.formatDistance
import io.github.seeramsujay.errands.ui.map.ErrandMap
import io.github.seeramsujay.errands.ui.map.LatLon

/** Street map with your stores, their arrival rings, the planned route, home and you. */
@Composable
fun MapScreen(outer: PaddingValues) {
    val c = LocalController.current
    val nav = LocalNav.current
    val stores by c.stores.collectAsStateWithLifecycle()
    val route by c.route.collectAsStateWithLifecycle()
    val fix by c.userFix.collectAsStateWithLifecycle()
    val settings by c.settings.collectAsStateWithLifecycle()
    val geo by c.geofenceStatus.collectAsStateWithLifecycle()

    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var refit by remember { mutableIntStateOf(0) }
    var sheetPx by remember { mutableIntStateOf(0) }
    val selected = stores.firstOrNull { it.id == selectedId }
    val home = if (settings.homeIsSet) LatLon(settings.homeLat!!, settings.homeLon!!) else null
    val me = fix?.let { LatLon(it.lat, it.lon) }
    val routeStores = route?.stops?.mapNotNull { it.store }.orEmpty()
    val numbers = route?.stops?.associate { it.record.storeId to it.sequence }.orEmpty()

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        ErrandMap(
            modifier = Modifier.fillMaxSize(),
            stores = stores, route = routeStores, stopNumbers = numbers,
            home = home, me = me,
            selectedStoreId = selectedId, activeStoreId = geo.store?.id,
            fitKey = Triple(refit, stores.size, home),
            bottomInsetPx = sheetPx,
            topInsetPx = WindowInsets.statusBars.getTop(androidx.compose.ui.platform.LocalDensity.current),
            onStoreClick = { selectedId = it },
            onMapClick = { selectedId = null },
        )

        // Top status pill
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
            shadowElevation = 4.dp,
            modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(16.dp).align(Alignment.TopStart),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.MyLocation, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    when (geo.phase) {
                        GeofencePhase.OUTSIDE -> if (fix != null) "Live · ±${fix!!.accuracy.toInt()} m" else "GPS off"
                        GeofencePhase.PENDING_ENTRY -> "Arriving at ${geo.store?.name} · ${geo.dwellSeconds}s"
                        GeofencePhase.INSIDE -> "Inside ${geo.store?.name}"
                        GeofencePhase.PENDING_EXIT -> "Leaving ${geo.store?.name}…"
                    },
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                // The map runs under the nav bar: keep its logo/attribution above this.
                .onSizeChanged { sheetPx = it.height }
                .padding(bottom = outer.calculateBottomPadding())
                .padding(16.dp),
            horizontalAlignment = Alignment.End,
        ) {
            SmallFloatingActionButton(
                onClick = { refit++ },
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) { Icon(Icons.Rounded.CenterFocusStrong, "Show everything") }
            Spacer(Modifier.height(12.dp))
            AnimatedContent(selected to (stores.isEmpty() && home == null), label = "sheet") { (sel, empty) ->
                when {
                    sel != null -> StoreSheet(sel, me ?: home, isHere = geo.isInside && geo.store?.id == sel.id, onClose = { selectedId = null })
                    empty -> HintSheet("Nothing on the map yet", "Add a store, or set your home in Settings, and it shows up here.") {
                        nav.navigate(Routes.store(null))
                    }
                    geo.isInside -> HintSheet("You're at ${geo.store?.name}", "Your list is sorted in this store's aisle order.", "Shop now") {
                        nav.navigate(Routes.IN_STORE)
                    }
                    else -> Spacer(Modifier.height(0.dp))
                }
            }
        }
    }
}

@Composable
private fun HintSheet(title: String, body: String, action: String = "Add a store", onAction: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
private fun StoreSheet(store: Store, from: LatLon?, isHere: Boolean, onClose: () -> Unit) {
    val c = LocalController.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val s = MaterialTheme.colorScheme
    val open = remember(store) { store.isOpenAt(java.time.Instant.now()) }
    Surface(shape = MaterialTheme.shapes.large, color = s.surfaceContainerHigh, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(s.secondaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Storefront, null, tint = s.onSecondaryContainer)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(store.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOfNotNull(
                            from?.let { formatDistance(Haversine.distance(it.lat, it.lon, store.latitude, store.longitude)) + " away" },
                            if (open) "Open" else "Closed",
                            store.formattedHours,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close") }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { openDirections(context, store) }) {
                    Icon(Icons.Rounded.Directions, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Directions")
                }
                if (isHere) Button(onClick = { nav.navigate(Routes.IN_STORE) }) { Text("Shop now") }
                else Button(onClick = { c.enterStore(store); nav.navigate(Routes.IN_STORE) }) {
                    Icon(Icons.Rounded.NearMe, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("I'm here")
                }
            }
        }
    }
}

fun openDirections(context: android.content.Context, store: Store) {
    val uri = "geo:${store.latitude},${store.longitude}?q=${store.latitude},${store.longitude}(${android.net.Uri.encode(store.name)})".toUri()
    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)) }
}
