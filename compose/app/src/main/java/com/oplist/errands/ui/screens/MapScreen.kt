package com.oplist.errands.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oplist.errands.core.Haversine
import com.oplist.errands.engine.GeofenceEngine
import com.oplist.errands.engine.GeofencePhase
import com.oplist.errands.model.Store
import com.oplist.errands.ui.LocalController
import com.oplist.errands.ui.LocalNav
import com.oplist.errands.ui.Routes
import com.oplist.errands.ui.components.formatDistance
import kotlin.math.cos
import kotlin.math.hypot

private val ranges = listOf(1000.0 to "1 km", 3000.0 to "3 km", 8000.0 to "8 km")

/** Radar view around your position (or home): stores, geofence rings and the planned route. */
@Composable
fun MapScreen(outer: PaddingValues) {
    val c = LocalController.current
    val nav = LocalNav.current
    val stores by c.stores.collectAsStateWithLifecycle()
    val route by c.route.collectAsStateWithLifecycle()
    val fix by c.userFix.collectAsStateWithLifecycle()
    val settings by c.settings.collectAsStateWithLifecycle()
    val geo by c.geofenceStatus.collectAsStateWithLifecycle()

    var rangeIdx by rememberSaveable { mutableStateOf(1) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = stores.firstOrNull { it.id == selectedId }

    val centerLat = fix?.lat ?: settings.homeLat
    val centerLon = fix?.lon ?: settings.homeLon
    val radius = ranges[rangeIdx].first

    val s = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val sweep by rememberInfiniteTransition(label = "sweep").animateFloat(
        0f, 360f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "angle",
    )
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1800), RepeatMode.Restart), label = "pulse",
    )

    // metres → canvas offset (equirectangular is fine at city scale)
    fun project(lat: Double, lon: Double, half: Float): Offset {
        val dy = (lat - centerLat) * 111_320.0
        val dx = (lon - centerLon) * 111_320.0 * cos(Math.toRadians(centerLat))
        val k = half / radius
        return Offset(half + (dx * k).toFloat(), half - (dy * k).toFloat())
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(s.surface)
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(bottom = outer.calculateBottomPadding() + 16.dp),
    ) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp)) {
            Text("Radar", style = MaterialTheme.typography.displaySmall)
            Text(
                if (fix != null) "Centred on your position" else "Centred on home · turn on live GPS in Settings",
                style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(s.surfaceContainerHigh, s.surfaceContainerLowest)))
        ) {
            Canvas(
                Modifier.fillMaxSize().pointerInput(stores, radius, centerLat, centerLon) {
                    detectTapGestures { tap ->
                        val half = size.width / 2f
                        selectedId = stores
                            .map { it to project(it.latitude, it.longitude, half) }
                            .minByOrNull { (_, p) -> hypot(p.x - tap.x, p.y - tap.y) }
                            ?.takeIf { (_, p) -> hypot(p.x - tap.x, p.y - tap.y) < 36.dp.toPx() }
                            ?.first?.id
                    }
                }
            ) {
                val half = size.width / 2f
                val center = Offset(half, half)
                // range rings
                for (i in 1..4) drawCircle(s.outlineVariant.copy(alpha = 0.5f), half * i / 4f, center, style = Stroke(1.dp.toPx()))
                drawLine(s.outlineVariant.copy(alpha = 0.35f), Offset(half, 0f), Offset(half, size.height))
                drawLine(s.outlineVariant.copy(alpha = 0.35f), Offset(0f, half), Offset(size.width, half))
                // sweep
                rotate(sweep, center) {
                    drawCircle(
                        Brush.sweepGradient(
                            0f to Color.Transparent, 0.82f to Color.Transparent, 1f to s.primary.copy(alpha = 0.28f),
                            center = center,
                        ),
                        half, center,
                    )
                }
                // route
                route?.stops?.mapNotNull { it.store }?.takeIf { it.isNotEmpty() }?.let { rs ->
                    val path = Path().apply {
                        val home = project(settings.homeLat, settings.homeLon, half)
                        moveTo(home.x, home.y)
                        rs.forEach { st -> project(st.latitude, st.longitude, half).let { lineTo(it.x, it.y) } }
                        lineTo(home.x, home.y)
                    }
                    drawPath(path, s.tertiary, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
                }
                // home
                project(settings.homeLat, settings.homeLon, half).let { h ->
                    drawCircle(s.secondary, 7.dp.toPx(), h)
                    drawCircle(s.surface, 3.dp.toPx(), h)
                }
                // stores
                val metresToPx = half / radius
                stores.forEach { st ->
                    val p = project(st.latitude, st.longitude, half)
                    val inner = (GeofenceEngine.inner(st) * metresToPx).toFloat()
                    val outerR = (GeofenceEngine.outer(st) * metresToPx).toFloat()
                    val active = geo.store?.id == st.id
                    val sel = st.id == selectedId
                    if (outerR > 3f) {
                        drawCircle(s.primary.copy(alpha = 0.08f), outerR, p)
                        drawCircle(s.primary.copy(alpha = 0.4f), outerR, p, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))))
                        drawCircle(s.primary.copy(alpha = 0.16f), inner, p)
                    }
                    val dot = if (active) s.primary else if (sel) s.tertiary else s.onSurface
                    drawCircle(dot, (if (sel || active) 9 else 6).dp.toPx(), p)
                    val stopNo = route?.stops?.firstOrNull { it.record.storeId == st.id }?.sequence
                    val label = (stopNo?.let { "$it · " } ?: "") + st.name
                    val layout = measurer.measure(label, TextStyle(fontSize = 11.sp, color = s.onSurface))
                    val lx = (p.x - layout.size.width / 2f).coerceIn(4.dp.toPx(), (size.width - layout.size.width - 4.dp.toPx()).coerceAtLeast(4.dp.toPx()))
                    val ly = (p.y + 10.dp.toPx()).coerceAtMost(size.height - layout.size.height - 4.dp.toPx())
                    drawText(layout, topLeft = Offset(lx, ly))
                }
                // you
                fix?.let {
                    val p = project(it.lat, it.lon, half)
                    drawCircle(s.primary.copy(alpha = (1 - pulse) * 0.35f), 8.dp.toPx() + 22.dp.toPx() * pulse, p)
                    drawCircle(Color.White, 8.dp.toPx(), p)
                    drawCircle(s.primary, 6.dp.toPx(), p)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
            ranges.forEachIndexed { i, (_, label) ->
                SegmentedButton(
                    selected = rangeIdx == i,
                    onClick = { rangeIdx = i },
                    shape = SegmentedButtonDefaults.itemShape(i, ranges.size),
                ) { Text(label) }
            }
        }
        Spacer(Modifier.height(16.dp))
        Surface(shape = MaterialTheme.shapes.large, color = s.surfaceContainer, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val phaseText = when (geo.phase) {
                    GeofencePhase.OUTSIDE -> "On the move"
                    GeofencePhase.PENDING_ENTRY -> "Arriving at ${geo.store?.name} · ${geo.dwellSeconds}s"
                    GeofencePhase.INSIDE -> "Inside ${geo.store?.name}"
                    GeofencePhase.PENDING_EXIT -> "Leaving ${geo.store?.name}…"
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.MyLocation, null, tint = s.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(phaseText, style = MaterialTheme.typography.titleMedium)
                }
                fix?.let { Text("GPS ±${it.accuracy.toInt()} m", style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant) }
                if (geo.isInside) {
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = { nav.navigate(Routes.IN_STORE) }) { Text("Open shopping mode") }
                }
            }
        }
        selected?.let { st -> SelectedStoreCard(st, centerLat, centerLon) }
        if (selected == null) {
            Text(
                "Tap a store on the radar for details.",
                style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun SelectedStoreCard(store: Store, lat: Double, lon: Double) {
    val c = LocalController.current
    val nav = LocalNav.current
    val s = MaterialTheme.colorScheme
    val open = remember(store) { store.isOpenAt(java.time.Instant.now()) }
    Surface(shape = MaterialTheme.shapes.large, color = s.surfaceContainerHigh, modifier = Modifier.padding(16.dp).fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Storefront, null, tint = s.primary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(store.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${formatDistance(Haversine.distance(lat, lon, store.latitude, store.longitude))} away · ${if (open) "Open" else "Closed"} · ${store.formattedHours}",
                        style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { c.simulateDriveTo(store) }) {
                    Icon(Icons.Rounded.NearMe, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Pretend I'm here")
                }
                Button(onClick = { c.enterStore(store); nav.navigate(Routes.IN_STORE) }) { Text("Shop now") }
            }
        }
    }
}
