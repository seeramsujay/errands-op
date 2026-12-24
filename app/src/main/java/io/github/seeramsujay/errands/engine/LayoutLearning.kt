package io.github.seeramsujay.errands.engine

import io.github.seeramsujay.errands.core.Constants
import io.github.seeramsujay.errands.model.StoreLayoutEdge
import io.github.seeramsujay.errands.model.VisitCheckoff
import kotlin.math.exp

/**
 * In-store walk-order learning. Raw precedence evidence is accumulated per
 * store (both directions of a pair may exist); the DAG is derived on read:
 * opposite directions cancel out, remaining cycles are broken with a greedy
 * feedback arc set, and Kahn's algorithm produces the walk order.
 */
object LayoutLearning {

    /** Fold one visit's check-off sequence into the store's existing evidence. Returns changed edges. */
    fun foldVisit(storeId: String, checkoffs: List<VisitCheckoff>, existing: List<StoreLayoutEdge>): List<StoreLayoutEdge> {
        // One timestamp per category (first pick), so five dairy items aren't five observations.
        val firstPick = HashMap<String, Long>()
        for (c in checkoffs) {
            val prev = firstPick[c.itemCategory]
            if (prev == null || c.checkoffTimestamp < prev) firstPick[c.itemCategory] = c.checkoffTimestamp
        }
        if (firstPick.size < 2) return emptyList()
        val seq = firstPick.entries.sortedBy { it.value }
        val edges = existing.associateBy { "${it.fromCategory}->${it.toCategory}" }.toMutableMap()
        val changed = LinkedHashMap<String, StoreLayoutEdge>()

        for (i in seq.indices) for (j in i + 1 until seq.size) {
            val a = seq[i]; val b = seq[j]
            val delta = (b.value - a.value) / 1000.0
            if (delta <= 0 || delta > Constants.WALK_MAX_DELTA_S) continue
            val w = exp(-delta / Constants.WALK_DECAY_SIGMA_S)
            val key = "${a.key}->${b.key}"
            val cur = edges[key]
            val next = if (cur == null) StoreLayoutEdge(storeId, a.key, b.key, w, 1)
            else cur.copy(
                forwardWeight = (cur.forwardWeight * cur.sampleSize + w) / (cur.sampleSize + 1),
                sampleSize = cur.sampleSize + 1,
            )
            edges[key] = next
            changed[key] = next
        }
        return changed.values.toList()
    }

    /** Net acyclic graph: stronger direction survives by its margin; weak edges dropped. */
    fun deriveDag(evidence: List<StoreLayoutEdge>): List<StoreLayoutEdge> {
        val byKey = evidence.associateBy { "${it.fromCategory}->${it.toCategory}" }
        val net = evidence.mapNotNull { e ->
            val margin = e.evidence - (byKey["${e.toCategory}->${e.fromCategory}"]?.evidence ?: 0.0)
            if (margin <= Constants.WALK_CONFIDENCE_THRESHOLD) null
            else StoreLayoutEdge(e.storeId, e.fromCategory, e.toCategory, margin, 1)
        }
        return breakCycles(net)
    }

    /** Greedy FAS: remove the least-evidence edge of each cycle found. */
    fun breakCycles(edges: List<StoreLayoutEdge>): List<StoreLayoutEdge> {
        val retained = edges.toMutableList()
        while (true) {
            val cycle = findCycle(retained) ?: break
            val weakest = cycle.zipWithNext()
                .map { (u, v) -> retained.first { it.fromCategory == u && it.toCategory == v } }
                .minByOrNull { it.evidence } ?: break
            retained.remove(weakest)
        }
        return retained
    }

    private fun findCycle(edges: List<StoreLayoutEdge>): List<String>? {
        val adj = edges.groupBy({ it.fromCategory }, { it.toCategory })
        val state = HashMap<String, Int>() // 1 visiting, 2 done
        val path = ArrayList<String>()
        fun dfs(u: String): List<String>? {
            state[u] = 1; path += u
            for (v in adj[u].orEmpty()) {
                when (state[v] ?: 0) {
                    1 -> return path.subList(path.indexOf(v), path.size).toList() + v
                    0 -> dfs(v)?.let { return it }
                }
            }
            path.removeAt(path.lastIndex); state[u] = 2
            return null
        }
        for (node in adj.keys) if ((state[node] ?: 0) == 0) dfs(node)?.let { return it }
        return null
    }

    /** Kahn's algorithm; among ready nodes the earliest in [nodes] goes first. */
    fun topoSort(nodes: List<String>, edges: List<StoreLayoutEdge>): List<String> {
        val priority = LinkedHashMap<String, Int>()
        nodes.forEachIndexed { i, n -> priority.putIfAbsent(n, i) }
        val inDeg = priority.keys.associateWith { 0 }.toMutableMap()
        val adj = priority.keys.associateWith { mutableListOf<String>() }
        for (e in edges) {
            if (e.fromCategory in inDeg && e.toCategory in inDeg) {
                adj.getValue(e.fromCategory) += e.toCategory
                inDeg[e.toCategory] = inDeg.getValue(e.toCategory) + 1
            }
        }
        val ready = java.util.PriorityQueue<String>(compareBy { priority.getValue(it) })
        priority.keys.filter { inDeg[it] == 0 }.forEach(ready::add)
        val sorted = ArrayList<String>()
        while (ready.isNotEmpty()) {
            val u = ready.poll()!!
            sorted += u
            for (v in adj.getValue(u)) {
                inDeg[v] = inDeg.getValue(v) - 1
                if (inDeg[v] == 0) ready += v
            }
        }
        priority.keys.filterNot { it in sorted }.forEach { sorted += it }
        return sorted
    }

    /** Walk order of [categories] (given in the user's list order) at a store. */
    fun walkOrder(categories: List<String>, evidence: List<StoreLayoutEdge>): List<String> {
        if (categories.size <= 1) return categories
        val wanted = categories.toSet()
        val relevant = evidence.filter { it.fromCategory in wanted && it.toCategory in wanted }
        return topoSort(categories, deriveDag(relevant))
    }
}
