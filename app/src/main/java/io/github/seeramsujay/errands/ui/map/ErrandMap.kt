package io.github.seeramsujay.errands.ui.map

import android.annotation.SuppressLint
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.seeramsujay.errands.engine.GeofenceEngine
import io.github.seeramsujay.errands.model.Store
import io.github.seeramsujay.errands.ui.theme.isDark
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.switchCase
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.fillOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textAnchor
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textOffset
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.cos
import kotlin.math.sin

/** OpenFreeMap: free OpenStreetMap vector tiles, no API key. */
private const val LIGHT_STYLE = "https://tiles.openfreemap.org/styles/positron"
private const val DARK_STYLE = "https://tiles.openfreemap.org/styles/dark"

data class LatLon(val lat: Double, val lon: Double)

/**
 * Street map (MapLibre) showing stores with their arrival/exit rings, the
 * planned route, home and your position. Optionally a draggable-by-tap pin
 * for picking a location.
 */
@SuppressLint("ClickableViewAccessibility") // touch listener only re-routes drags; clicks are untouched
@Composable
fun ErrandMap(
    modifier: Modifier = Modifier,
    stores: List<Store> = emptyList(),
    route: List<Store> = emptyList(),
    stopNumbers: Map<String, Int> = emptyMap(),
    home: LatLon? = null,
    me: LatLon? = null,
    selectedStoreId: String? = null,
    activeStoreId: String? = null,
    pin: LatLon? = null,
    pinRadiusMeters: Double? = null,
    /** The camera re-fits whenever this changes. */
    fitKey: Any? = Unit,
    bottomInsetPx: Int = 0,
    topInsetPx: Int = 0,
    onStoreClick: ((String) -> Unit)? = null,
    onMapClick: ((LatLon) -> Unit)? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scheme = MaterialTheme.colorScheme
    val styleUrl = if (scheme.isDark) DARK_STYLE else LIGHT_STYLE
    val colors = MapColors(
        primary = scheme.primary, onPrimary = scheme.onPrimary, tertiary = scheme.tertiary,
        secondary = scheme.secondary, error = scheme.error, surface = scheme.surface, onSurface = scheme.onSurface,
    )

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            // Inside a scrolling screen, drags belong to the map, not the page.
            setOnTouchListener { v, e ->
                if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
                false
            }
        }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val storeClick by rememberUpdatedState(onStoreClick)
    val mapClick by rememberUpdatedState(onMapClick)

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        // Catch up if we joined an already-started lifecycle.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStart()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onPause(); mapView.onStop(); mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { m ->
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.cameraPosition = CameraPosition.Builder().target(LatLng(20.0, 0.0)).zoom(1.2).build()
            m.addOnMapClickListener { latLng ->
                val screen = m.projection.toScreenLocation(latLng)
                val hit = m.queryRenderedFeatures(screen, "store-dot", "store-label", "store-num")
                    .firstNotNullOfOrNull { it.getStringProperty("id") }
                val onStore = storeClick
                val onMap = mapClick
                when {
                    hit != null && onStore != null -> { onStore(hit); true }
                    onMap != null -> { onMap(LatLon(latLng.latitude, latLng.longitude)); true }
                    else -> false
                }
            }
            map = m
        }
    }

    LaunchedEffect(map, styleUrl) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromUri(styleUrl)) { s -> addLayers(s, colors); style = s }
    }

    // Data → sources
    LaunchedEffect(style, stores, route, stopNumbers, home, me, selectedStoreId, activeStoreId, pin, pinRadiusMeters, colors) {
        val s = style ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>("fences")?.setGeoJson(fences(stores, pin, pinRadiusMeters))
        s.getSourceAs<GeoJsonSource>("route")?.setGeoJson(routeLine(home, route))
        s.getSourceAs<GeoJsonSource>("points")?.setGeoJson(points(stores, stopNumbers, home, me, selectedStoreId, activeStoreId, pin))
    }

    LaunchedEffect(map, topInsetPx) {
        val m = map ?: return@LaunchedEffect
        val margin = with(density) { 8f * this.density }.toInt()
        // Logo and the OpenStreetMap attribution button sit at the top-right,
        // clear of the bottom sheets; the (i) button opens the credits.
        m.uiSettings.logoGravity = android.view.Gravity.TOP or android.view.Gravity.END
        m.uiSettings.attributionGravity = android.view.Gravity.TOP or android.view.Gravity.END
        m.uiSettings.setLogoMargins(0, topInsetPx + margin, margin * 6, 0)
        m.uiSettings.setAttributionMargins(0, topInsetPx + margin, margin, 0)
    }

    // Camera
    LaunchedEffect(map, fitKey) {
        val m = map ?: return@LaunchedEffect
        val pts = buildList {
            pin?.let { add(it) }
            if (pin == null) {
                stores.forEach { add(LatLon(it.latitude, it.longitude)) }
                home?.let { add(it) }
                me?.let { add(it) }
            }
        }
        val pad = with(density) { 64f * this.density }.toInt()
        when {
            pts.isEmpty() -> Unit
            pts.size == 1 || pts.distinct().size == 1 ->
                m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(pts[0].lat, pts[0].lon), 15.5))
            else -> {
                val b = LatLngBounds.Builder().apply { pts.forEach { include(LatLng(it.lat, it.lon)) } }.build()
                m.moveCamera(CameraUpdateFactory.newLatLngBounds(b, pad, pad, pad, pad + bottomInsetPx))
                if (m.cameraPosition.zoom > 16) m.moveCamera(CameraUpdateFactory.zoomTo(16.0))
            }
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private data class MapColors(
    val primary: Color, val onPrimary: Color, val tertiary: Color, val secondary: Color,
    val error: Color, val surface: Color, val onSurface: Color,
)

private fun Color.hex() = String.format("#%06X", 0xFFFFFF and toArgb())

private fun addLayers(s: Style, c: MapColors) {
    s.addSource(GeoJsonSource("fences"))
    s.addSource(GeoJsonSource("route"))
    s.addSource(GeoJsonSource("points"))

    s.addLayer(FillLayer("fence-fill", "fences").withFilter(eq(get("ring"), literal("inner"))).withProperties(
        fillColor(switchCase(eq(get("kind"), literal("pin")), literal(c.error.hex()), literal(c.primary.hex()))),
        fillOpacity(0.16f),
    ))
    s.addLayer(LineLayer("fence-line", "fences").withProperties(
        lineColor(switchCase(eq(get("kind"), literal("pin")), literal(c.error.hex()), literal(c.primary.hex()))),
        lineWidth(1.5f),
        lineOpacity(0.7f),
        lineDasharray(arrayOf(2f, 2f)),
    ))
    s.addLayer(LineLayer("route-line", "route").withProperties(
        lineColor(c.tertiary.hex()), lineWidth(5f), lineOpacity(0.85f),
        lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        lineDasharray(arrayOf(0.1f, 2f)),
    ))

    val kind = get("kind")
    s.addLayer(CircleLayer("me-halo", "points").withFilter(eq(kind, literal("me"))).withProperties(
        circleRadius(22f), circleColor(c.primary.hex()), circleOpacity(0.18f),
    ))
    s.addLayer(CircleLayer("store-dot", "points").withFilter(eq(kind, literal("store"))).withProperties(
        circleRadius(switchCase(eq(get("selected"), literal(true)), literal(14f), has("num"), literal(12f), literal(8f))),
        circleColor(switchCase(
            eq(get("active"), literal(true)), literal(c.primary.hex()),
            eq(get("selected"), literal(true)), literal(c.tertiary.hex()),
            has("num"), literal(c.primary.hex()),
            literal(c.onSurface.hex()),
        )),
        circleStrokeColor(c.surface.hex()), circleStrokeWidth(2.5f),
    ))
    s.addLayer(CircleLayer("point-dot", "points").withFilter(Expression.any(eq(kind, literal("home")), eq(kind, literal("me")), eq(kind, literal("pin")))).withProperties(
        circleRadius(switchCase(eq(kind, literal("pin")), literal(10f), literal(8f))),
        circleColor(switchCase(eq(kind, literal("home")), literal(c.secondary.hex()), eq(kind, literal("pin")), literal(c.error.hex()), literal(c.primary.hex()))),
        circleStrokeColor("#FFFFFF"), circleStrokeWidth(3f),
    ))
    s.addLayer(SymbolLayer("store-num", "points").withFilter(Expression.all(eq(kind, literal("store")), has("num"))).withProperties(
        textField(get("num")), textFont(arrayOf("Noto Sans Bold")), textSize(12f),
        textColor(c.onPrimary.hex()), textAllowOverlap(true), textIgnorePlacement(true),
    ))
    s.addLayer(SymbolLayer("home-label", "points").withFilter(eq(kind, literal("home"))).withProperties(
        textField(get("label")), textFont(arrayOf("Noto Sans Bold")), textSize(12f),
        textColor(c.secondary.hex()), textHaloColor(c.surface.hex()), textHaloWidth(1.6f),
        textAnchor(Property.TEXT_ANCHOR_TOP), textOffset(arrayOf(0f, 1.1f)), textAllowOverlap(true),
    ))
    s.addLayer(SymbolLayer("store-label", "points").withFilter(eq(kind, literal("store"))).withProperties(
        textField(get("label")), textFont(arrayOf("Noto Sans Bold")), textSize(12f),
        textColor(c.onSurface.hex()), textHaloColor(c.surface.hex()), textHaloWidth(1.6f),
        textAnchor(Property.TEXT_ANCHOR_TOP), textOffset(arrayOf(0f, 1.3f)),
    ))
}

private fun circle(center: LatLon, meters: Double, steps: Int = 48): Polygon {
    val ring = (0..steps).map { i ->
        val a = 2 * Math.PI * i / steps
        val dLat = meters * cos(a) / 111_320.0
        val dLon = meters * sin(a) / (111_320.0 * cos(Math.toRadians(center.lat)))
        Point.fromLngLat(center.lon + dLon, center.lat + dLat)
    }
    return Polygon.fromLngLats(listOf(ring))
}

private fun fences(stores: List<Store>, pin: LatLon?, pinRadius: Double?): FeatureCollection {
    val features = mutableListOf<Feature>()
    stores.forEach { s ->
        val c = LatLon(s.latitude, s.longitude)
        features += Feature.fromGeometry(circle(c, GeofenceEngine.inner(s))).apply { addStringProperty("ring", "inner"); addStringProperty("kind", "store") }
        features += Feature.fromGeometry(circle(c, GeofenceEngine.outer(s))).apply { addStringProperty("ring", "outer"); addStringProperty("kind", "store") }
    }
    if (pin != null && pinRadius != null) {
        features += Feature.fromGeometry(circle(pin, pinRadius)).apply { addStringProperty("ring", "inner"); addStringProperty("kind", "pin") }
        features += Feature.fromGeometry(circle(pin, pinRadius * 2)).apply { addStringProperty("ring", "outer"); addStringProperty("kind", "pin") }
    }
    return FeatureCollection.fromFeatures(features)
}

private fun routeLine(home: LatLon?, route: List<Store>): FeatureCollection {
    if (route.isEmpty()) return FeatureCollection.fromFeatures(emptyList())
    val pts = buildList {
        home?.let { add(Point.fromLngLat(it.lon, it.lat)) }
        route.forEach { add(Point.fromLngLat(it.longitude, it.latitude)) }
        home?.let { add(Point.fromLngLat(it.lon, it.lat)) }
    }
    if (pts.size < 2) return FeatureCollection.fromFeatures(emptyList())
    return FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(pts)))
}

private fun points(
    stores: List<Store>, numbers: Map<String, Int>, home: LatLon?, me: LatLon?,
    selected: String?, active: String?, pin: LatLon?,
): FeatureCollection {
    val f = mutableListOf<Feature>()
    stores.forEach { s ->
        f += Feature.fromGeometry(Point.fromLngLat(s.longitude, s.latitude)).apply {
            addStringProperty("kind", "store")
            addStringProperty("id", s.id)
            addStringProperty("label", s.name)
            numbers[s.id]?.let { addStringProperty("num", it.toString()) }
            addBooleanProperty("selected", s.id == selected)
            addBooleanProperty("active", s.id == active)
        }
    }
    home?.let { f += Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)).apply { addStringProperty("kind", "home"); addStringProperty("label", "Home") } }
    me?.let { f += Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)).apply { addStringProperty("kind", "me") } }
    pin?.let { f += Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)).apply { addStringProperty("kind", "pin") } }
    return FeatureCollection.fromFeatures(f)
}
