package io.github.seeramsujay.errands.engine

import io.github.seeramsujay.errands.core.Categories
import io.github.seeramsujay.errands.core.Constants
import io.github.seeramsujay.errands.core.Haversine
import io.github.seeramsujay.errands.model.ActiveRoute
import io.github.seeramsujay.errands.model.ItemStorePreference
import io.github.seeramsujay.errands.model.RouteRecord
import io.github.seeramsujay.errands.model.RouteStop
import io.github.seeramsujay.errands.model.RouteStopRecord
import io.github.seeramsujay.errands.model.SolverStatus
import io.github.seeramsujay.errands.model.Store
import io.github.seeramsujay.errands.model.TodoItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class SolverRequest(
    val originLat: Double,
    val originLon: Double,
    val departure: Instant,
    val items: List<TodoItem>,
    val stores: List<Store>,
    val preferences: List<ItemStorePreference> = emptyList(),
    /** Model the trip home: perishables accrue thermal cost until then. */
    val returnToOrigin: Boolean = true,
    val zone: ZoneId = ZoneId.systemDefault(),
)

/**
 * Hybrid VRPTW solver.
 *
 * Items are grouped into tasks; each task must be served by exactly one of its
 * candidate stores. A label-setting DP over (tasks covered, last store) picks
 * stores and their order jointly, honouring opening hours, thermal decay of
 * perishables, learned store preferences and pins (a pinned item is never
 * served after anything listed below it). If no route meets every closing
 * time, windows become soft penalties and each violation is reported.
 */
class VrpSolver(private val matrixProvider: MatrixProvider) {

    suspend fun solve(request: SolverRequest): ActiveRoute {
        val active = request.items.filter { !it.isCompleted }.sortedBy { it.humanOrderIndex }
        if (active.isEmpty()) return emptyRoute(SolverStatus.OPTIMAL, "Nothing left to pick up.")
        if (request.stores.isEmpty()) {
            return emptyRoute(SolverStatus.INFEASIBLE, "No stores yet. Add a store to plan a route.")
        }
        val problem = buildProblem(request, active)
        val nodes = buildList {
            add(request.originLat to request.originLon)
            problem.stores.forEach { add(it.latitude to it.longitude) }
        }
        val matrix = matrixProvider.matrix(nodes)
        val plan = solvePlan(problem, matrix)
        return assemble(problem, matrix, plan)
    }

    private fun emptyRoute(status: String, warning: String) = ActiveRoute(
        RouteRecord(UUID.randomUUID().toString(), System.currentTimeMillis(), 0.0, 0.0, status, listOf(warning)),
        emptyList(),
    )

    private fun buildProblem(req: SolverRequest, items: List<TodoItem>): Problem {
        val warnings = mutableListOf<String>()
        val prefs = req.preferences.associate { "${it.itemCategory}|${it.storeId}" to it.confidenceScore }
        fun conf(category: String, storeId: String) = prefs["$category|$storeId"] ?: 0.5

        // 1. Tasks: pinned items alone; the rest grouped by (category, perishable)
        //    within the stretch between two pins so a group never straddles a pin.
        val taskItems = mutableListOf<MutableList<TodoItem>>()
        val taskPinned = mutableListOf<Boolean>()
        val groupIndex = HashMap<String, Int>()
        var segment = 0
        for (item in items) {
            if (item.isPinned) {
                taskItems += mutableListOf(item); taskPinned += true; segment++
                continue
            }
            val key = "$segment|${item.category}|${item.isPerishable}"
            val existing = groupIndex[key]
            if (existing != null) taskItems[existing] += item
            else {
                groupIndex[key] = taskItems.size
                taskItems += mutableListOf(item); taskPinned += false
            }
        }

        // 2. Candidate stores per task (disjunctive choice).
        val missing = linkedSetOf<String>()
        val taskCandidates = taskItems.map { group ->
            val category = group.first().category
            var candidates = req.stores.filter {
                category in it.supportedCategories || Categories.GENERIC in it.supportedCategories
            }
            if (candidates.isEmpty()) {
                missing += category
                candidates = req.stores
            }
            val best = candidates.maxOf { conf(category, it.id) }
            candidates = candidates.filter { conf(category, it.id) >= best - Constants.PREFERENCE_CUTOFF }
            fun dist(s: Store) = Haversine.distance(req.originLat, req.originLon, s.latitude, s.longitude)
            candidates
                .sortedWith(compareByDescending<Store> { conf(category, it.id) }.thenBy { dist(it) })
                .take(Constants.MAX_CANDIDATES_PER_TASK)
        }
        missing.forEach {
            warnings += "No store is set up for ${Categories.label(it).lowercase()}, so any store may be suggested."
        }

        val stores = mutableListOf<Store>()
        val storeIndex = HashMap<String, Int>()
        taskCandidates.flatten().forEach { s -> storeIndex.getOrPut(s.id) { stores += s; stores.size - 1 } }

        val tasks = taskItems.mapIndexed { t, group ->
            val first = group.first()
            var requiredBefore = 0
            for (p in 0 until t) {
                if (taskPinned[p] && taskItems[p].first().humanOrderIndex < first.humanOrderIndex) {
                    requiredBefore = requiredBefore or (1 shl p)
                }
            }
            Task(
                items = group,
                category = first.category,
                perishableCount = group.count { it.isPerishable },
                isPinned = taskPinned[t],
                requiredBefore = requiredBefore,
                candidates = taskCandidates[t].map { storeIndex.getValue(it.id) },
            )
        }
        val preferenceCost = Array(stores.size) { s ->
            DoubleArray(tasks.size) { t -> Constants.PREFERENCE_WEIGHT_S * (1 - conf(tasks[t].category, stores[s].id)) }
        }
        return Problem(tasks, stores, req.departure, req.returnToOrigin, preferenceCost, warnings, req.zone)
    }

    private fun assemble(p: Problem, m: Matrix, plan: Plan): ActiveRoute {
        if (plan.steps.isEmpty()) return emptyRoute(SolverStatus.INFEASIBLE, "Couldn't build a route for these items.")
        val routeId = UUID.randomUUID().toString()
        val warnings = p.warnings.toMutableList()
        val fmt = DateTimeFormatter.ofPattern("HH:mm").withZone(p.zone)
        val stops = mutableListOf<RouteStop>()
        var distance = 0.0
        var prev = 0

        plan.steps.forEachIndexed { i, step ->
            val store = p.stores[step.store]
            distance += m.distances[prev][step.store + 1]
            prev = step.store + 1
            val stopItems = p.tasks.indices
                .filter { step.covered and (1 shl it) != 0 }
                .flatMap { p.tasks[it].items }
                .sortedBy { it.humanOrderIndex }
            val arrival = p.departure.plusMillis((step.arrival * 1000).roundToLong())
            val start = arrival.plusMillis((step.wait * 1000).roundToLong())
            val leave = start.plusSeconds(store.avgCheckoutDelaySec.toLong())

            val message = when {
                step.late -> {
                    val w = store.windowAtOrAfter(arrival, p.zone)
                    (if (w == null) "${store.name} is closed by the time you arrive (${fmt.format(arrival)})."
                    else "${store.name} closes at ${fmt.format(w.close)} — arriving ${fmt.format(arrival)} leaves too little time.")
                        .also { warnings += it }
                }
                step.wait >= 300 -> "Arrive ${fmt.format(arrival)}, opens ${fmt.format(start)} · ${(step.wait / 60).roundToInt()} min wait"
                else -> null
            }
            stops += RouteStop(
                RouteStopRecord(
                    id = UUID.randomUUID().toString(),
                    routeId = routeId,
                    stopSequence = i + 1,
                    storeId = store.id,
                    estimatedArrival = arrival.toEpochMilli(),
                    estimatedDeparture = leave.toEpochMilli(),
                    itemIds = stopItems.map { it.id },
                    hasPerishable = stopItems.any { it.isPerishable },
                    isUserPinned = stopItems.any { it.isPinned },
                    violatesClosingTime = step.late,
                    waitSeconds = step.wait.roundToInt(),
                    warningMessage = message,
                ),
                store, stopItems,
            )
        }
        var duration = plan.steps.last().departure
        if (p.returnToOrigin) {
            distance += m.distances[prev][0]
            duration += m.durations[prev][0]
        }
        if (plan.relaxed && p.tasks.any { it.isPinned }) {
            warnings += "Your pinned order was kept even though it misses some opening hours."
        }
        val status = when {
            plan.relaxed -> SolverStatus.RELAXED
            plan.exact -> SolverStatus.OPTIMAL
            else -> SolverStatus.FEASIBLE
        }
        return ActiveRoute(
            RouteRecord(routeId, System.currentTimeMillis(), distance, duration, status, warnings),
            stops,
        )
    }

    companion object {
        internal fun solvePlan(p: Problem, m: Matrix): Plan {
            val search = Search(p, m)
            return if (p.tasks.size <= Constants.EXACT_MAX_TASKS) {
                search.exact(false)?.let { Plan(it, relaxed = false, exact = true) }
                    ?: Plan(search.exact(true).orEmpty(), relaxed = true, exact = true)
            } else {
                search.greedy(false)?.let { Plan(it, relaxed = false, exact = false) }
                    ?: Plan(search.greedy(true).orEmpty(), relaxed = true, exact = false)
            }
        }
    }
}

internal class Task(
    val items: List<TodoItem>,
    val category: String,
    val perishableCount: Int,
    val isPinned: Boolean,
    val requiredBefore: Int,
    val candidates: List<Int>,
)

internal class Problem(
    val tasks: List<Task>,
    val stores: List<Store>, // node index = store index + 1 (0 is origin)
    val departure: Instant,
    val returnToOrigin: Boolean,
    val preferenceCost: Array<DoubleArray>,
    val warnings: List<String>,
    val zone: ZoneId,
)

internal class Label(
    val parent: Label?,
    val store: Int, // -1 = origin
    val covered: Int,
    val arrival: Double,
    val wait: Double,
    val departure: Double,
    val cost: Double,
    val late: Boolean,
)

internal class Plan(val steps: List<Label>, val relaxed: Boolean, val exact: Boolean)

private class Search(val p: Problem, val m: Matrix) {
    val fullMask = (1 shl p.tasks.size) - 1
    val perishableMask = maskWhere { it.perishableCount > 0 }
    val servable = IntArray(p.stores.size) { s -> maskWhere { s in it.candidates } }
    val perishablesIn = IntArray(fullMask + 1).also { arr ->
        for (mask in 1..fullMask) {
            val low = Integer.numberOfTrailingZeros(mask)
            arr[mask] = arr[mask and (mask - 1)] + p.tasks[low].perishableCount
        }
    }.takeIf { p.tasks.size <= 20 }

    fun maskWhere(test: (Task) -> Boolean): Int {
        var mask = 0
        p.tasks.forEachIndexed { t, task -> if (test(task)) mask = mask or (1 shl t) }
        return mask
    }

    fun onBoard(mask: Int): Int = perishablesIn?.get(mask)
        ?: p.tasks.indices.sumOf { if (mask and (1 shl it) != 0) p.tasks[it].perishableCount else 0 }

    /** Drop tasks whose required pins are neither served nor served here, until stable. */
    fun respectPins(candidates: Int, mask: Int): Int {
        var t = candidates
        while (true) {
            var next = t
            for (i in p.tasks.indices) {
                if (next and (1 shl i) != 0 && p.tasks[i].requiredBefore and (mask or next).inv() != 0) {
                    next = next and (1 shl i).inv()
                }
            }
            if (next == t) return t
            t = next
        }
    }

    /** Buy everything the store can supply, or everything except perishables. */
    fun options(s: Int, mask: Int): List<Int> {
        val open = servable[s] and mask.inv()
        if (open == 0) return emptyList()
        val all = respectPins(open, mask)
        val dry = respectPins(open and perishableMask.inv(), mask)
        return buildList {
            if (all != 0) add(all)
            if (dry != 0 && dry != all) add(dry)
        }
    }

    fun extend(from: Label, mask: Int, s: Int, covered: Int, relaxed: Boolean): Label? {
        val store = p.stores[s]
        val travel = m.durations[from.store + 1][s + 1]
        val arrival = from.departure + travel
        val arrivalAbs = p.departure.plusMillis((arrival * 1000).roundToLong())
        val service = store.avgCheckoutDelaySec.toDouble()

        var wait = 0.0
        val overrun: Double
        val w = store.windowAtOrAfter(arrivalAbs, p.zone)
        if (w == null) {
            overrun = 3600.0
        } else {
            val start = if (arrivalAbs.isBefore(w.open)) w.open else arrivalAbs
            wait = (start.toEpochMilli() - arrivalAbs.toEpochMilli()) / 1000.0
            overrun = (start.toEpochMilli() - w.close.toEpochMilli()) / 1000.0 + service
        }
        val late = overrun > 0
        if (late) {
            if (!relaxed) return null
            wait = 0.0
        }
        val elapsed = travel + wait + service
        var cost = from.cost + elapsed + Constants.WAIT_BETA * wait +
            Constants.THERMAL_GAMMA * onBoard(mask) * elapsed
        for (t in p.tasks.indices) if (covered and (1 shl t) != 0) cost += p.preferenceCost[s][t]
        if (late) cost += Constants.LATE_PENALTY_PER_S * max(overrun, 60.0)
        return Label(from, s, covered, arrival, wait, arrival + wait + service, cost, late)
    }

    fun finalCost(l: Label): Double {
        if (!p.returnToOrigin) return l.cost
        val travel = m.durations[l.store + 1][0]
        return l.cost + travel + Constants.THERMAL_GAMMA * onBoard(fullMask) * travel
    }

    val start = Label(null, -1, 0, 0.0, 0.0, 0.0, 0.0, false)

    /** Masks only grow, so ascending mask order is a topological order. */
    fun exact(relaxed: Boolean): List<Label>? {
        val labels = arrayOfNulls<HashMap<Int, MutableList<Label>>>(fullMask + 1)
        labels[0] = hashMapOf(-1 to mutableListOf(start))
        for (mask in 0 until fullMask) {
            val byStore = labels[mask] ?: continue
            for (bucket in byStore.values) for (label in bucket) {
                for (s in p.stores.indices) {
                    if (s == label.store) continue
                    for (covered in options(s, mask)) {
                        val next = extend(label, mask, s, covered, relaxed) ?: continue
                        val target = labels[mask or covered] ?: HashMap<Int, MutableList<Label>>().also { labels[mask or covered] = it }
                        insertPareto(target.getOrPut(s) { mutableListOf() }, next)
                    }
                }
            }
        }
        val best = labels[fullMask]?.values?.flatten()?.minByOrNull { finalCost(it) } ?: return null
        return unwind(best)
    }

    fun insertPareto(bucket: MutableList<Label>, next: Label) {
        val eps = 1e-6
        if (bucket.any { it.departure <= next.departure + eps && it.cost <= next.cost + eps }) return
        bucket.removeAll { next.departure <= it.departure && next.cost <= it.cost }
        bucket += next
        if (bucket.size > Constants.MAX_LABELS_PER_STATE) {
            bucket.sortBy { it.cost }
            bucket.removeAt(bucket.lastIndex)
        }
    }

    /** Lowest cost per task served, repeatedly. Always progresses. */
    fun greedy(relaxed: Boolean): List<Label>? {
        var label = start
        var mask = 0
        while (mask != fullMask) {
            var best: Label? = null
            var bestScore = Double.POSITIVE_INFINITY
            for (s in p.stores.indices) {
                if (s == label.store) continue
                for (covered in options(s, mask)) {
                    val next = extend(label, mask, s, covered, relaxed) ?: continue
                    val score = (next.cost - label.cost) / Integer.bitCount(covered)
                    if (score < bestScore) { bestScore = score; best = next }
                }
            }
            label = best ?: return null
            mask = mask or label.covered
        }
        return unwind(label)
    }

    fun unwind(last: Label): List<Label> =
        generateSequence(last) { it.parent }.filter { it.store >= 0 }.toList().reversed()
}
