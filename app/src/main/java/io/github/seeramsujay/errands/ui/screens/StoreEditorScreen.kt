package io.github.seeramsujay.errands.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.seeramsujay.errands.core.Categories
import io.github.seeramsujay.errands.model.Store
import io.github.seeramsujay.errands.ui.LocalController
import io.github.seeramsujay.errands.ui.LocalNav
import io.github.seeramsujay.errands.ui.components.categoryLook
import io.github.seeramsujay.errands.ui.map.ErrandMap
import io.github.seeramsujay.errands.ui.map.LatLon
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import java.util.UUID
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StoreEditorScreen(storeId: String?) {
    val c = LocalController.current
    val nav = LocalNav.current
    val stores by c.stores.collectAsStateWithLifecycle()
    val fix by c.userFix.collectAsStateWithLifecycle()
    val settings by c.settings.collectAsStateWithLifecycle()
    val existing = remember(stores, storeId) { stores.firstOrNull { it.id == storeId } }

    var loaded by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var lat by rememberSaveable { mutableStateOf("") }
    var lon by rememberSaveable { mutableStateOf("") }
    var radius by rememberSaveable { mutableStateOf(50f) }
    var minutes by rememberSaveable { mutableStateOf(10f) }
    var allDay by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf(9 * 3600) }
    var close by rememberSaveable { mutableStateOf(21 * 3600) }
    var cats by rememberSaveable { mutableStateOf(listOf<String>()) }
    var picking by remember { mutableStateOf<Int?>(null) } // 0 open, 1 close
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(existing, loaded) {
        if (loaded) return@LaunchedEffect
        if (storeId != null && existing == null) return@LaunchedEffect // still loading
        val s = existing
        name = s?.name.orEmpty()
        lat = (s?.latitude ?: fix?.lat ?: settings.homeLat)?.toString().orEmpty()
        lon = (s?.longitude ?: fix?.lon ?: settings.homeLon)?.toString().orEmpty()
        radius = (s?.geofenceRadiusMeters ?: 50.0).toFloat()
        minutes = ((s?.avgCheckoutDelaySec ?: 600) / 60f)
        allDay = s?.isAlwaysOpen ?: false
        open = s?.openingTimeSec ?: (9 * 3600)
        close = s?.closingTimeSec ?: (21 * 3600)
        cats = s?.supportedCategories ?: emptyList()
        loaded = true
    }

    fun save() {
        val la = lat.toDoubleOrNull(); val lo = lon.toDoubleOrNull()
        error = when {
            name.isBlank() -> "Give the store a name."
            la == null || lo == null || la !in -90.0..90.0 || lo !in -180.0..180.0 -> "Tap the map to place the store."
            cats.isEmpty() -> "Pick at least one thing it sells."
            else -> null
        }
        if (error != null) return
        c.saveStore(
            Store(
                id = existing?.id ?: "store_" + UUID.randomUUID().toString().take(8),
                name = name.trim(),
                brand = existing?.brand,
                latitude = la!!, longitude = lo!!,
                geofenceRadiusMeters = radius.roundToInt().toDouble(),
                openingTimeSec = if (allDay) null else open,
                closingTimeSec = if (allDay) null else close,
                avgCheckoutDelaySec = minutes.roundToInt() * 60,
                supportedCategories = cats,
            )
        )
        nav.popBackStack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "New store" else "Edit store") },
                navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = { if (existing != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.Delete, "Delete store") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
            val pin = lat.toDoubleOrNull()?.let { la -> lon.toDoubleOrNull()?.let { lo -> LatLon(la, lo) } }
            var pinFit by remember { mutableStateOf(0) }
            Label("Location", if (pin == null) "Tap the map where the store is" else "Tap the map to move it · %.5f, %.5f".format(pin.lat, pin.lon))
            Box(Modifier.fillMaxWidth().height(280.dp).clip(MaterialTheme.shapes.large)) {
                ErrandMap(
                    modifier = Modifier.fillMaxSize(),
                    stores = stores.filter { it.id != storeId },
                    home = if (settings.homeIsSet) LatLon(settings.homeLat!!, settings.homeLon!!) else null,
                    me = fix?.let { LatLon(it.lat, it.lon) },
                    pin = pin,
                    pinRadiusMeters = radius.toDouble(),
                    fitKey = Pair(loaded, pinFit),
                    onMapClick = { lat = it.lat.toString(); lon = it.lon.toString() },
                )
            }
            FilledTonalButton(onClick = { fix?.let { lat = it.lat.toString(); lon = it.lon.toString(); pinFit++ } }, enabled = fix != null) {
                Icon(Icons.Rounded.MyLocation, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(if (fix != null) "I'm at this store — use my position" else "Turn on live GPS to use your position")
            }

            Label("Arrival radius · ${radius.roundToInt()} m", "You leave once you're ${(radius * 2).roundToInt()} m away")
            Slider(radius, { radius = it }, valueRange = 20f..200f, steps = 17)
            Label("Time spent · ${minutes.roundToInt()} min", "Shopping plus the queue")
            Slider(minutes, { minutes = it }, valueRange = 2f..90f)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Open 24 hours", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Switch(allDay, { allDay = it })
            }
            if (!allDay) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { picking = 0 }, modifier = Modifier.weight(1f)) { Text("Opens ${Store.hhmm(open)}") }
                    OutlinedButton(onClick = { picking = 1 }, modifier = Modifier.weight(1f)) { Text("Closes ${Store.hhmm(close)}") }
                }
                if (close < open) Text("Closes after midnight", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Text("Sells", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Categories.all.forEach { cat ->
                    val sel = cat.id in cats
                    FilterChip(
                        selected = sel,
                        onClick = { cats = if (sel) cats - cat.id else cats + cat.id },
                        label = { Text(cat.label) },
                        leadingIcon = { Icon(categoryLook(cat.id).icon, null, Modifier.size(18.dp)) },
                        shape = MaterialTheme.shapes.small,
                    )
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Button(onClick = ::save, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Save store") }
            Spacer(Modifier.height(24.dp))
        }
    }

    picking?.let { which ->
        val initial = if (which == 0) open else close
        val state = rememberTimePickerState(initial / 3600 % 24, initial % 3600 / 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { picking = null },
            confirmButton = {
                TextButton(onClick = {
                    val v = state.hour * 3600 + state.minute * 60
                    if (which == 0) open = v else close = v
                    picking = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picking = null }) { Text("Cancel") } },
            title = { Text(if (which == 0) "Opens at" else "Closes at") },
            text = { TimePicker(state) },
        )
    }
    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${existing.name}?") },
            text = { Text("Its learned aisle order and visit history go too. The current route is cleared.") },
            confirmButton = { TextButton(onClick = { c.deleteStore(existing.id); confirmDelete = false; nav.popBackStack() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Label(title: String, sub: String) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
