package io.github.seeramsujay.errands.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.seeramsujay.errands.ui.LocalController
import io.github.seeramsujay.errands.ui.LocalNav
import io.github.seeramsujay.errands.ui.map.ErrandMap
import io.github.seeramsujay.errands.ui.map.LatLon

/** Full-screen map to set your home: tap where you live. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomePickerScreen() {
    val c = LocalController.current
    val nav = LocalNav.current
    val settings by c.settings.collectAsStateWithLifecycle()
    val stores by c.stores.collectAsStateWithLifecycle()
    val fix by c.userFix.collectAsStateWithLifecycle()
    var pin by remember {
        mutableStateOf(
            if (settings.homeIsSet) LatLon(settings.homeLat!!, settings.homeLon!!) else fix?.let { LatLon(it.lat, it.lon) }
        )
    }
    var refit by remember { mutableIntStateOf(0) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Set home") },
                navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            ErrandMap(
                modifier = Modifier.fillMaxSize(),
                stores = stores,
                pin = pin,
                fitKey = refit,
                onMapClick = { pin = it },
            )
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 6.dp,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        pin?.let { "%.5f, %.5f".format(it.lat, it.lon) } ?: "Tap the map where you live",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text("Routes start and end here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { fix?.let { pin = LatLon(it.lat, it.lon); refit++ } }, enabled = fix != null) {
                            Icon(Icons.Rounded.MyLocation, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Where I am")
                        }
                        Button(onClick = { pin?.let { c.setHome(it.lat, it.lon) }; nav.popBackStack() }, enabled = pin != null) { Text("Save home") }
                    }
                }
            }
        }
    }
}
