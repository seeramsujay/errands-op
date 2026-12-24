package io.github.seeramsujay.errands

import io.github.seeramsujay.errands.core.Categories
import io.github.seeramsujay.errands.core.GeoPoint
import io.github.seeramsujay.errands.core.Geohash
import io.github.seeramsujay.errands.core.HlcTimestamp
import io.github.seeramsujay.errands.core.HybridLogicalClock
import io.github.seeramsujay.errands.engine.GeofenceEngine
import io.github.seeramsujay.errands.engine.GeofenceHost
import io.github.seeramsujay.errands.engine.GeofencePhase
import io.github.seeramsujay.errands.engine.HaversineMatrix
import io.github.seeramsujay.errands.engine.LayoutLearning
import io.github.seeramsujay.errands.engine.SolverRequest
import io.github.seeramsujay.errands.engine.VrpSolver
import io.github.seeramsujay.errands.model.SolverStatus
import io.github.seeramsujay.errands.model.Store
import io.github.seeramsujay.errands.model.StoreLayoutEdge
import io.github.seeramsujay.errands.model.StoreVisit
import io.github.seeramsujay.errands.model.TodoItem
import io.github.seeramsujay.errands.model.VisitCheckoff
import io.github.seeramsujay.errands.sync.HaClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

private val zone: ZoneId = ZoneOffset.UTC
private fun at(h: Int, m: Int = 0) = LocalDateTime.of(2026, 6, 1, h, m).atZone(zone).toInstant()

private fun item(id: String, cat: String, order: Int, cold: Boolean = false, pinned: Boolean = false) =
    TodoItem(id, "todo.x", null, id, null, cat, cold, humanOrderIndex = order, isPinned = pinned, createdAt = 0, updatedAt = 0)

private fun store(id: String, lat: Double, lon: Double, cats: List<String>, open: Int? = 8 * 3600, close: Int? = 22 * 3600, service: Int = 600) =
    Store(id, id, null, lat, lon, 40.0, open, close, service, cats)

class CoreTest {
    @Test fun hlcIsMonotonicAndSortsAsString() {
        var t = 1000L
        val clock = HybridLogicalClock("a") { t }
        val a = clock.now(); val b = clock.now()
        t = 999
        val c = clock.now()
        assertTrue(a < b && b < c)
        assertTrue(a.toString() < b.toString() && b.toString() < c.toString())
        assertEquals(b, HlcTimestamp.parse(b.toString()))
    }

    @Test fun hlcUpdateJumpsPastRemote() {
        val clock = HybridLogicalClock("a") { 10L }
        val r = clock.update(HlcTimestamp(50, 3, "b"))
        assertEquals(50, r.physical); assertEquals(4, r.counter)
    }

    @Test fun classifierUsesWholeWords() {
        assertEquals("frozen", Categories.classify("Vanilla ice cream").id)
        assertEquals("dairy", Categories.classify("2 litres milk").id)
        assertTrue(Categories.classify("coffee creamer").id != "dairy") // "creamer" isn't "cream"
        assertEquals("hardware", Categories.classify("AA batteries").id)
        assertEquals("generic", Categories.classify("birthday card").id)
    }

    @Test fun geohashRoundTrip() {
        val h = Geohash.encode(12.9716, 77.5946)
        assertEquals(6, h.length)
        val (lat, lon) = Geohash.decode(h)
        assertEquals(12.9716, lat, 0.01); assertEquals(77.5946, lon, 0.01)
    }

    @Test fun storeHoursIncludingOvernight() {
        val day = store("s", 0.0, 0.0, listOf("generic"), 9 * 3600, 21 * 3600)
        assertTrue(day.isOpenAt(at(10), zone))
        assertTrue(!day.isOpenAt(at(8), zone))
        assertEquals(at(9), day.windowAtOrAfter(at(8), zone)!!.open)
        assertNull(day.windowAtOrAfter(at(22), zone))

        val night = store("n", 0.0, 0.0, listOf("generic"), 18 * 3600, 2 * 3600)
        assertTrue(night.isOpenAt(at(1), zone))
        assertTrue(night.isOpenAt(at(23), zone))
        assertTrue(!night.isOpenAt(at(12), zone))
    }

    @Test fun haWebsocketUri() {
        assertEquals("ws://homeassistant.local:8123/api/websocket", HaClient.websocketUri("homeassistant.local:8123"))
        assertEquals("ws://192.168.1.5:8123/api/websocket", HaClient.websocketUri("http://192.168.1.5:8123/"))
        assertEquals("wss://x.ui.nabu.casa/api/websocket", HaClient.websocketUri("https://x.ui.nabu.casa"))
        assertEquals("ws://ha:8123/api/websocket", HaClient.websocketUri("ha"))
    }
}

class SolverTest {
    private val solver = VrpSolver(HaversineMatrix)
    private val grocery = store("grocery", 12.971, 77.594, listOf("dairy", "frozen", "groceries"))
    private val pharmacy = store("pharmacy", 12.965, 77.589, listOf("pharmacy"))
    private val hardware = store("hardware", 12.985, 77.610, listOf("hardware"))

    private fun solve(items: List<TodoItem>, stores: List<Store>, depart: Int = 10) = runBlocking {
        solver.solve(SolverRequest(12.9698, 77.5986, at(depart), items, stores, zone = zone))
    }

    @Test fun coversEveryItemExactlyOnce() {
        val items = listOf(item("milk", "dairy", 0), item("pills", "pharmacy", 1), item("nails", "hardware", 2), item("rice", "groceries", 3))
        val r = solve(items, listOf(grocery, pharmacy, hardware))
        assertEquals(SolverStatus.OPTIMAL, r.status)
        val covered = r.stops.flatMap { s -> s.items.map { it.id } }
        assertEquals(items.map { it.id }.sorted(), covered.sorted())
        assertEquals(3, r.stops.size)
    }

    @Test fun perishablesComeLast() {
        val items = listOf(item("icecream", "frozen", 0, cold = true), item("pills", "pharmacy", 1), item("nails", "hardware", 2))
        val r = solve(items, listOf(grocery, pharmacy, hardware))
        assertEquals("grocery", r.stops.last().record.storeId)
    }

    @Test fun pinsAreRespected() {
        // A pinned item is never served after anything pinned below it in the list.
        val items = listOf(item("pills", "pharmacy", 0, pinned = true), item("nails", "hardware", 1, pinned = true))
        val r = solve(items, listOf(pharmacy, hardware))
        assertEquals(listOf("pharmacy", "hardware"), r.stops.map { it.record.storeId })
    }

    @Test fun closedStoreIsReportedNotDropped() {
        val office = store("office", 12.959, 77.575, listOf("admin_errand"), 10 * 3600, 17 * 3600, 1800)
        val r = solve(listOf(item("passport", "admin_errand", 0)), listOf(office), depart = 18)
        assertEquals(SolverStatus.RELAXED, r.status)
        assertTrue(r.stops.single().record.violatesClosingTime)
        assertTrue(r.warnings.isNotEmpty())
    }

    @Test fun waitsForOpening() {
        val r = solve(listOf(item("pills", "pharmacy", 0)), listOf(pharmacy), depart = 7)
        assertTrue(r.stops.single().record.waitSeconds > 0)
        assertEquals(SolverStatus.OPTIMAL, r.status)
    }

    @Test fun largeListsUseHeuristic() {
        val cats = Categories.all.map { it.id }.filter { it != "generic" }
        val items = cats.mapIndexed { i, c -> item("i$i", c, i) }
        val everything = store("mall", 12.97, 77.6, listOf("generic"))
        val r = solve(items, listOf(everything, grocery))
        assertEquals(SolverStatus.FEASIBLE, r.status)
        assertEquals(items.size, r.stops.sumOf { it.items.size })
    }

    @Test fun emptyCases() {
        assertEquals(SolverStatus.INFEASIBLE, solve(listOf(item("a", "dairy", 0)), emptyList()).status)
        assertEquals(0, solve(emptyList(), listOf(grocery)).stops.size)
    }
}

class LayoutTest {
    private fun co(cat: String, t: Long) = VisitCheckoff(cat, "v", cat, cat, t * 1000)

    @Test fun learnsOrderFromVisits() {
        var edges = emptyList<StoreLayoutEdge>()
        repeat(3) {
            val changed = LayoutLearning.foldVisit("s", listOf(co("produce", 0), co("dairy", 60), co("frozen", 120)), edges)
            edges = (edges.associateBy { it.fromCategory + it.toCategory } + changed.associateBy { it.fromCategory + it.toCategory }).values.toList()
        }
        assertEquals(listOf("produce", "dairy", "frozen"), LayoutLearning.walkOrder(listOf("frozen", "dairy", "produce"), edges))
    }

    @Test fun cyclesAreBrokenAtWeakestEdge() {
        val e = listOf(
            StoreLayoutEdge("s", "a", "b", 0.9, 5),
            StoreLayoutEdge("s", "b", "c", 0.9, 5),
            StoreLayoutEdge("s", "c", "a", 0.2, 1),
        )
        val dag = LayoutLearning.deriveDag(e)
        assertEquals(2, dag.size)
        assertEquals(listOf("a", "b", "c"), LayoutLearning.topoSort(listOf("c", "b", "a"), dag))
    }

    @Test fun unlearnedKeepsListOrder() {
        assertEquals(listOf("x", "y", "z"), LayoutLearning.walkOrder(listOf("x", "y", "z"), emptyList()))
    }
}

class GeofenceTest {
    private val s = store("shop", 12.9716, 77.5946, listOf("generic"))
    private class Host(val stores: List<Store>) : GeofenceHost {
        val visits = mutableListOf<StoreVisit>()
        var finished: StoreVisit? = null
        override suspend fun stores() = stores
        override suspend fun store(id: String) = stores.firstOrNull { it.id == id }
        override suspend fun activeVisit() = visits.lastOrNull { it.exitTimestamp == null }
        override suspend fun saveVisit(visit: StoreVisit) { visits += visit }
        override suspend fun finishVisit(visit: StoreVisit) { finished = visit }
    }

    @Test fun dwellThenExitGrace() = runBlocking {
        val host = Host(listOf(s))
        var now = 0L
        val g = GeofenceEngine(host, scope = null, clock = { now })
        g.onFix(GeoPoint(s.latitude, s.longitude, 5.0, 0))
        assertEquals(GeofencePhase.PENDING_ENTRY, g.status.value.phase)
        g.tick(60_000)
        assertEquals(GeofencePhase.PENDING_ENTRY, g.status.value.phase)
        g.tick(121_000)
        assertEquals(GeofencePhase.INSIDE, g.status.value.phase)
        assertNotNull(g.status.value.visit)

        // ~200 m away: start exit grace; come back: cancelled.
        g.onFix(GeoPoint(s.latitude + 0.002, s.longitude, 5.0, 130_000))
        g.onFix(GeoPoint(s.latitude + 0.002, s.longitude, 5.0, 135_000))
        assertEquals(GeofencePhase.PENDING_EXIT, g.status.value.phase)
        g.tick(400_000)
        assertEquals(GeofencePhase.OUTSIDE, g.status.value.phase)
        assertNotNull(host.finished)
    }

    @Test fun noisyFixesIgnored() = runBlocking {
        val g = GeofenceEngine(Host(listOf(s)))
        g.onFix(GeoPoint(s.latitude, s.longitude, 80.0, 0))
        assertEquals(GeofencePhase.OUTSIDE, g.status.value.phase)
    }
}
