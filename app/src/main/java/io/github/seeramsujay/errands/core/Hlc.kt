package io.github.seeramsujay.errands.core

import kotlin.random.Random

/** Hybrid Logical Clock timestamp: `<physical_ms>:<counter>:<node_id>`. */
data class HlcTimestamp(val physical: Long, val counter: Int, val nodeId: String) : Comparable<HlcTimestamp> {
    override fun compareTo(other: HlcTimestamp): Int =
        compareValuesBy(this, other, { it.physical }, { it.counter }, { it.nodeId })

    /** Zero-padded so lexicographic order matches [compareTo] (used for SQL ORDER BY). */
    override fun toString(): String =
        "${physical.toString().padStart(15, '0')}:${counter.toString().padStart(4, '0')}:$nodeId"

    companion object {
        fun parse(s: String): HlcTimestamp {
            val parts = s.split(':')
            if (parts.size < 3) return HlcTimestamp(System.currentTimeMillis(), 0, "unknown")
            return HlcTimestamp(
                parts[0].toLongOrNull() ?: 0,
                parts[1].toIntOrNull() ?: 0,
                parts.drop(2).joinToString(":"),
            )
        }
    }
}

class HybridLogicalClock(
    var nodeId: String = newNodeId(),
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    private var last = 0L
    private var counter = 0

    @Synchronized
    fun now(): HlcTimestamp {
        val phys = wallClock()
        if (phys > last) { last = phys; counter = 0 } else counter++
        return HlcTimestamp(last, counter, nodeId)
    }

    @Synchronized
    fun update(remote: HlcTimestamp): HlcTimestamp {
        val phys = wallClock()
        val maxPhys = maxOf(phys, last, remote.physical)
        counter = when {
            maxPhys == last && maxPhys == remote.physical -> maxOf(counter, remote.counter) + 1
            maxPhys == last -> counter + 1
            maxPhys == remote.physical -> remote.counter + 1
            else -> 0
        }
        last = maxPhys
        return HlcTimestamp(last, counter, nodeId)
    }

    companion object {
        fun newNodeId() = "node_" + Random.nextInt(0xFFFFFF).toString(16)
    }
}
