package io.github.seeramsujay.errands.engine

import io.github.seeramsujay.errands.core.Constants
import io.github.seeramsujay.errands.core.Geohash
import io.github.seeramsujay.errands.core.Haversine
import io.github.seeramsujay.errands.data.SyncDao
import io.github.seeramsujay.errands.model.MatrixCacheEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class Matrix(val distances: Array<DoubleArray>, val durations: Array<DoubleArray>)

fun interface MatrixProvider {
    suspend fun matrix(nodes: List<Pair<Double, Double>>): Matrix
}

/** Straight-line distance × road tortuosity at urban speed. */
object HaversineMatrix : MatrixProvider {
    override suspend fun matrix(nodes: List<Pair<Double, Double>>): Matrix {
        val n = nodes.size
        val d = Array(n) { i -> DoubleArray(n) { j -> Haversine.roadDistance(nodes[i].first, nodes[i].second, nodes[j].first, nodes[j].second) } }
        val t = Array(n) { i -> DoubleArray(n) { j -> d[i][j] / Constants.URBAN_SPEED_MPS } }
        return Matrix(d, t)
    }
}

/**
 * Road-network matrix from an optional OSRM-compatible `/table` server, cached
 * per geohash-6 cell pair for 7 days. Anything missing falls back to Haversine.
 */
class OsrmMatrix(
    private val cache: SyncDao,
    private val endpoint: () -> String?,
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build(),
) : MatrixProvider {

    override suspend fun matrix(nodes: List<Pair<Double, Double>>): Matrix = withContext(Dispatchers.IO) {
        val n = nodes.size
        val fallback = HaversineMatrix.matrix(nodes)
        val server = endpoint()?.trim()?.trimEnd('/')
        if (server.isNullOrEmpty() || n < 2) return@withContext fallback

        val d = fallback.distances
        val t = fallback.durations
        val known = Array(n) { i -> BooleanArray(n) { j -> i == j } }
        val cells = nodes.map { Geohash.encode(it.first, it.second) }
        val ttl = Constants.MATRIX_CACHE_TTL_DAYS * 86_400_000L
        val now = System.currentTimeMillis()
        var missing = 0
        // Same-cell pairs are skipped: a cell is ~1.2 km, too coarse to tell nearby stores apart.
        for (i in 0 until n) for (j in 0 until n) {
            if (i == j || cells[i] == cells[j]) continue
            val hit = cache.cached(cells[i], cells[j])
            if (hit != null && now - hit.cachedAt < ttl) {
                d[i][j] = hit.distanceMeters; t[i][j] = hit.durationSeconds; known[i][j] = true
            } else missing++
        }
        if (missing == 0) return@withContext Matrix(d, t)

        runCatching {
            val coords = nodes.joinToString(";") { "${it.second},${it.first}" }
            val req = Request.Builder().url("$server/table/v1/driving/$coords?annotations=distance,duration").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val json = Json.parseToJsonElement(resp.body.string()).jsonObject
                if (json["code"]?.jsonPrimitive?.content != "Ok") return@use
                val dist = json["distances"]?.jsonArray ?: return@use
                val dur = json["durations"]?.jsonArray ?: return@use
                fun cell(a: JsonArray, i: Int, j: Int) =
                    a[i].jsonArray[j].let { if (it is JsonNull) null else it.jsonPrimitive.doubleOrNull }
                for (i in 0 until n) for (j in 0 until n) {
                    if (known[i][j]) continue
                    val dv = cell(dist, i, j) ?: continue
                    val tv = cell(dur, i, j) ?: continue
                    d[i][j] = dv; t[i][j] = tv
                    if (cells[i] != cells[j]) cache.cache(MatrixCacheEntry(cells[i], cells[j], dv, tv, now))
                }
            }
        }
        Matrix(d, t)
    }
}
