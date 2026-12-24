package io.github.seeramsujay.errands.ui.screens

import androidx.core.net.toUri
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.seeramsujay.errands.BuildConfigShim
import io.github.seeramsujay.errands.ThemeMode
import io.github.seeramsujay.errands.engine.LocationStart
import io.github.seeramsujay.errands.sync.HaState
import io.github.seeramsujay.errands.ui.LocalController
import io.github.seeramsujay.errands.ui.LocalNav
import io.github.seeramsujay.errands.ui.Routes
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Storefront
import io.github.seeramsujay.errands.ui.LocalSnackbar
import io.github.seeramsujay.errands.ui.components.PrefRow
import io.github.seeramsujay.errands.ui.components.SectionCard
import io.github.seeramsujay.errands.ui.components.StatusPill
import io.github.seeramsujay.errands.ui.components.haPill
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(outer: PaddingValues) {
    val c = LocalController.current
    val nav = LocalNav.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val settings by c.settings.collectAsStateWithLifecycle()
    val ha by c.haState.collectAsStateWithLifecycle()
    val failed by c.failedSyncCount.collectAsStateWithLifecycle()
    val pending by c.pendingSyncCount.collectAsStateWithLifecycle()
    val gps by c.gpsTracking.collectAsStateWithLifecycle()
    val fix by c.userFix.collectAsStateWithLifecycle()
    val stores by c.stores.collectAsStateWithLifecycle()
    val geo by c.geofenceStatus.collectAsStateWithLifecycle()

    var url by rememberSaveable { mutableStateOf("") }
    var token by rememberSaveable { mutableStateOf("") }
    var entity by rememberSaveable { mutableStateOf("") }
    var osrm by rememberSaveable { mutableStateOf("") }
    var simText by rememberSaveable { mutableStateOf("") }
    var simStore by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmSample by remember { mutableStateOf(false) }
    var confirmErase by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(settings) {
        if (!loaded && c.ready.value) {
            url = settings.haUrl; entity = settings.haEntity; osrm = settings.routingServer
            loaded = true
        }
    }

    fun say(m: String) { scope.launch { snackbar.showSnackbar(m) } }
    fun startGps() {
        when (c.startGps()) {
            LocationStart.STARTED -> say("Live GPS on")
            LocationStart.SERVICE_DISABLED -> say("Location is off on this phone")
            LocationStart.PERMISSION_DENIED -> say("Location permission denied")
            LocationStart.UNSUPPORTED -> say("No location hardware")
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = runCatching {
                val text = c.exportBackup()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
                }
            }.isSuccess
            say(if (ok) "Backup saved" else "Couldn't save the backup")
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            pendingImport = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                }
            }.getOrNull()
            if (pendingImport == null) say("Couldn't read that file")
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) startGps() else say("Location permission denied")
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars)
            .imePadding()
            .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = outer.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(start = 8.dp))

        SectionCard("Look & feel") {
            PrefRow("Theme", icon = Icons.Rounded.DarkMode)
            SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = settings.themeMode == m,
                        onClick = { c.setThemeMode(m) },
                        shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                    ) { Text(m.name.lowercase().replaceFirstChar { it.uppercase() }) }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PrefRow("Wallpaper colours", "Match the app to your wallpaper", Icons.Rounded.Palette, onClick = { c.setDynamicColor(!settings.dynamicColor) }) {
                    Switch(settings.dynamicColor, { c.setDynamicColor(it) })
                }
            }
            PrefRow("Pure black", "Pitch-black dark theme, easy on OLED", Icons.Rounded.Contrast, onClick = { c.setPureBlack(!settings.pureBlack) }) {
                Switch(settings.pureBlack, { c.setPureBlack(it) })
            }
        }

        SectionCard("Home Assistant") {
            PrefRow(
                "Sync with a to-do list",
                when (ha) {
                    HaState.CONNECTED -> "Connected · ${settings.haEntity}"
                    HaState.NOT_CONFIGURED -> "Your list stays on this phone until you connect"
                    HaState.ERROR -> c.ha.lastError ?: "Couldn't connect"
                    else -> settings.haUrl
                },
                Icons.Rounded.Cloud,
            ) { StatusPill(haPill(ha)) }
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(url, { url = it }, label = { Text("Server URL") }, placeholder = { Text("homeassistant.local:8123") },
                    singleLine = true, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(token, { token = it },
                    label = { Text(if (settings.hasHaToken) "Access token (saved — leave blank to keep)" else "Long-lived access token") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(entity, { entity = it }, label = { Text("To-do entity") }, placeholder = { Text("todo.shopping_list") },
                    singleLine = true, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
                Text("Create a token in Home Assistant → Profile → Security.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { c.haUrlProblem(url)?.let { say(it) } ?: run { c.saveHa(url, token, entity); token = "" } }, enabled = url.isNotBlank() && (token.isNotBlank() || settings.hasHaToken)) {
                        Text("Save & connect")
                    }
                    if (ha == HaState.CONNECTED || ha == HaState.CONNECTING) OutlinedButton(onClick = { c.disconnectHa() }) { Text("Disconnect") }
                    else if (settings.hasHaToken) TextButton(onClick = { c.forgetHa(); url = ""; say("Home Assistant forgotten") }) { Text("Forget") }
                }
            }
            if (failed > 0 || pending > 0) {
                Spacer(Modifier.height(4.dp))
                PrefRow(
                    if (failed > 0) "$failed change${if (failed == 1) "" else "s"} failed to sync" else "$pending change${if (pending == 1) "" else "s"} waiting to sync",
                    if (failed > 0) "Tap to try again" else "Sent when Home Assistant is reachable",
                    Icons.Rounded.SyncProblem,
                    onClick = if (failed > 0) ({ c.retryFailedSync() }) else null,
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        SectionCard("Location") {
            PrefRow("Live GPS", if (gps) fix?.let { "±${it.accuracy.toInt()} m · shopping mode starts when you arrive" } ?: "Waiting for a fix…" else "Detect store arrivals automatically", Icons.Rounded.GpsFixed,
                onClick = null) {
                Switch(gps, { on ->
                    if (!on) c.stopGps()
                    else {
                        val has = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (has) startGps() else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    }
                })
            }
            PrefRow(
                "Home",
                if (settings.homeIsSet) "%.5f, %.5f · routes start and end here".format(settings.homeLat, settings.homeLon) else "Not set — tap to pick it on the map",
                Icons.Rounded.Home,
                onClick = { nav.navigate(Routes.HOME) },
            )
            if (fix != null) {
                Row(Modifier.padding(start = 62.dp, bottom = 8.dp)) {
                    FilledTonalButton(onClick = { fix?.let { c.setHome(it.lat, it.lon); say("Home set to where you are") } }) { Text("Set home to here") }
                }
            }
        }

        SectionCard("Routing") {
            PrefRow("Road travel times", "Optional OSRM server. Without one, straight-line distance × 1.28 at city speed is used.", Icons.Rounded.Route)
            Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(osrm, { osrm = it }, label = { Text("OSRM server") }, placeholder = { Text("https://router.project-osrm.org") },
                    singleLine = true, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                FilledTonalButton(onClick = { c.setRoutingServer(osrm); say(if (osrm.isBlank()) "Using offline estimates" else "Routing server saved") }) { Text("Save") }
            }
            Spacer(Modifier.height(8.dp))
        }

        SectionCard("Playground") {
            PrefRow("Try it without leaving home", "Fake arrivals and Home Assistant items to see how the app reacts.", Icons.Rounded.Science)
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(stores, key = { it.id }) { s ->
                    FilterChip(selected = simStore == s.id, onClick = { simStore = s.id }, label = { Text(s.name) })
                }
            }
            val target = stores.firstOrNull { it.id == simStore }
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { target?.let { c.simulateDriveTo(it); say("GPS fix at ${it.name} — dwell for 2 min to enter") } }, enabled = target != null) { Text("GPS fix there") }
                Button(onClick = { target?.let { c.enterStore(it); say("Entered ${it.name}") } }, enabled = target != null) { Text("Enter now") }
            }
            if (geo.isInside) {
                Row(Modifier.padding(horizontal = 20.dp)) { OutlinedButton(onClick = { c.leaveStore() }) { Text("Leave ${geo.store?.name}") } }
            }
            HorizontalDivider(Modifier.padding(vertical = 10.dp, horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                OutlinedTextField(simText, { simText = it }, label = { Text("Item added in Home Assistant") }, singleLine = true,
                    shape = MaterialTheme.shapes.medium, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = { c.simulateHaAdd(simText); say("\"$simText\" arrived"); simText = "" }, enabled = simText.isNotBlank()) { Text("Add") }
            }
            Spacer(Modifier.height(4.dp))
            PrefRow("Load sample data", "A few demo stores and errands in Bangalore to explore with. Replaces your data.", Icons.Rounded.Storefront, onClick = { confirmSample = true })
        }

        SectionCard("Your data") {
            PrefRow("Back up", "Save errands, stores and learned aisle order to a file. Your Home Assistant token isn't included.", Icons.Rounded.Download,
                onClick = { exporter.launch("errands-backup-${java.time.LocalDate.now()}.json") })
            PrefRow("Restore", "Replace everything here with a backup file.", Icons.Rounded.Upload,
                onClick = { importer.launch(arrayOf("application/json", "text/plain", "*/*")) })
            PrefRow("Erase all data", "Delete every errand, store and everything learned. Settings stay.", Icons.Rounded.DeleteForever,
                onClick = { confirmErase = true })
        }

        SectionCard("About") {
            val open = { url: String -> runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, url.toUri())) } }
            PrefRow("Errands ${BuildConfigShim.versionName(context)}", "A shopping list that plans the trip. Open source under the MIT licence.", Icons.Rounded.Info,
                onClick = { open("https://github.com/seeramsujay/errands-op") })
            PrefRow("Map data", "© OpenStreetMap contributors · tiles by OpenFreeMap", Icons.Rounded.Map,
                onClick = { open("https://www.openstreetmap.org/copyright") })
            PrefRow("Outfit typeface", "SIL Open Font License 1.1", Icons.Rounded.TextFields)
        }
    }

    if (confirmSample) {
        AlertDialog(
            onDismissRequest = { confirmSample = false },
            title = { Text("Load sample data?") },
            text = { Text("Your errands, stores and everything learned are replaced by the demo. Back up first if you want to keep them.") },
            confirmButton = { TextButton(onClick = { c.loadSampleData(); confirmSample = false }) { Text("Load") } },
            dismissButton = { TextButton(onClick = { confirmSample = false }) { Text("Cancel") } },
        )
    }
    if (confirmErase) {
        AlertDialog(
            onDismissRequest = { confirmErase = false },
            title = { Text("Erase all data?") },
            text = { Text("Every errand, store and learned aisle order is deleted. This can't be undone.") },
            confirmButton = { TextButton(onClick = { c.eraseAllData(); confirmErase = false }) { Text("Erase", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmErase = false }) { Text("Cancel") } },
        )
    }
    pendingImport?.let { text ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Restore this backup?") },
            text = { Text("Everything currently in the app is replaced by the backup.") },
            confirmButton = { TextButton(onClick = { scope.launch { c.importBackup(text) }; pendingImport = null }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("Cancel") } },
        )
    }
}
