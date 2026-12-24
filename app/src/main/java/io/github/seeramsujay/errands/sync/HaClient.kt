package io.github.seeramsujay.errands.sync

import io.github.seeramsujay.errands.core.Constants
import io.github.seeramsujay.errands.core.UrlPolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min
import kotlin.random.Random

enum class HaState { NOT_CONFIGURED, DISCONNECTED, CONNECTING, AUTHENTICATING, CONNECTED, ERROR }

data class HaTodoItem(
    val uid: String,
    val summary: String,
    val status: String = "needs_action",
    val description: String? = null,
)

data class HaResult(val success: Boolean, val error: String? = null)

/** What the sync engine needs from Home Assistant (faked in tests). */
interface HaRemote {
    val isConnected: Boolean
    val entityId: String
    suspend fun addItem(summary: String): HaResult
    suspend fun updateItem(uid: String, rename: String? = null, status: String? = null, description: String? = null): HaResult
    suspend fun removeItem(uid: String): HaResult
}

/** Home Assistant WebSocket API client (`/api/websocket`, `todo/item/subscribe`). */
class HaClient(
    private val scope: CoroutineScope,
    private val http: OkHttpClient = OkHttpClient(),
) : HaRemote {
    var baseUrl = ""; private set
    override var entityId = Constants.DEFAULT_HA_ENTITY; private set
    private var token = ""

    private val _state = MutableStateFlow(HaState.NOT_CONFIGURED)
    val state: StateFlow<HaState> = _state.asStateFlow()
    var lastError: String? = null; private set

    private val _items = MutableSharedFlow<List<HaTodoItem>>(extraBufferCapacity = 4)
    /** Full item list, emitted on subscribe and on every change. */
    val items: SharedFlow<List<HaTodoItem>> = _items

    private var socket: WebSocket? = null
    private var generation = 0
    private val nextId = AtomicInteger(1)
    private var subscriptionId: Int? = null
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<HaResult>>()
    private var wantConnected = false
    private var attempts = 0
    private var reconnectJob: Job? = null
    private var pingJob: Job? = null

    val isConfigured get() = baseUrl.isNotBlank() && token.isNotEmpty()
    val hasToken get() = token.isNotEmpty()
    override val isConnected get() = _state.value == HaState.CONNECTED

    fun configure(baseUrl: String, token: String, entityId: String) {
        val wasWanted = wantConnected
        disconnect()
        this.baseUrl = baseUrl.trim()
        this.token = token.trim()
        this.entityId = entityId.trim().ifEmpty { Constants.DEFAULT_HA_ENTITY }
        lastError = null
        _state.value = if (isConfigured) HaState.DISCONNECTED else HaState.NOT_CONFIGURED
        if (wasWanted && isConfigured) connect()
    }

    @Synchronized
    fun connect() {
        if (!isConfigured) { _state.value = HaState.NOT_CONFIGURED; return }
        wantConnected = true
        if (_state.value in setOf(HaState.CONNECTING, HaState.AUTHENTICATING, HaState.CONNECTED)) return
        _state.value = HaState.CONNECTING
        val gen = ++generation
        val uri = try { websocketUri(baseUrl) } catch (e: Exception) { onFailure(gen, "Invalid URL: ${e.message}"); return }
        UrlPolicy.cleartextProblem(uri)?.let { problem ->
            // Never send the token unencrypted over the internet; retrying won't help.
            wantConnected = false
            lastError = problem
            _state.value = HaState.ERROR
            return
        }
        socket = http.newWebSocket(Request.Builder().url(uri).build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) { if (gen == generation) handle(text) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                onFailure(gen, t.message ?: t.javaClass.simpleName)
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = onClosed(gen)
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
        })
    }

    private fun handle(text: String) {
        val data = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        when (data.str("type")) {
            "auth_required" -> {
                _state.value = HaState.AUTHENTICATING
                send(buildJsonObject { put("type", "auth"); put("access_token", token) })
            }
            "auth_ok" -> {
                attempts = 0; lastError = null
                _state.value = HaState.CONNECTED
                scope.launch { subscribe() }
                startPing()
            }
            "auth_invalid" -> {
                lastError = data.str("message") ?: "Invalid access token"
                wantConnected = false // the same token won't work next time either
                teardown()
                _state.value = HaState.ERROR
            }
            "event" -> if (data["id"]?.jsonPrimitive?.intOrNull == subscriptionId) {
                val list = runCatching { data["event"]!!.jsonObject["items"]!!.jsonArray }.getOrNull() ?: return
                _items.tryEmit(list.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    HaTodoItem(
                        uid = o.str("uid") ?: return@mapNotNull null,
                        summary = o.str("summary").orEmpty(),
                        status = o.str("status") ?: "needs_action",
                        description = o.str("description"),
                    )
                })
            }
            "result", "pong" -> {
                val id = data["id"]?.jsonPrimitive?.intOrNull ?: return
                val waiter = pending.remove(id) ?: return
                val ok = data.str("type") == "pong" || data["success"]?.jsonPrimitive?.contentOrNull == "true"
                if (ok) waiter.complete(HaResult(true))
                else {
                    val err = data["error"] as? JsonObject
                    waiter.complete(HaResult(false, err?.str("message") ?: err?.str("code") ?: "request failed"))
                }
            }
        }
    }

    private suspend fun subscribe() {
        val res = request(buildJsonObject { put("type", "todo/item/subscribe"); put("entity_id", entityId) }) {
            subscriptionId = it
        }
        if (!res.success && _state.value == HaState.CONNECTED) {
            lastError = "Couldn't subscribe to $entityId: ${res.error}"
            _state.value = HaState.ERROR
        }
    }

    private fun startPing() {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (isActive) {
                delay(30_000)
                val res = request(buildJsonObject { put("type", "ping") })
                if (!res.success && _state.value == HaState.CONNECTED) onFailure(generation, "ping timeout")
            }
        }
    }

    suspend fun request(payload: JsonObject, timeoutMs: Long = 10_000, onId: (Int) -> Unit = {}): HaResult {
        if (socket == null) return HaResult(false, "not connected")
        val id = nextId.getAndIncrement()
        onId(id)
        val waiter = CompletableDeferred<HaResult>()
        pending[id] = waiter
        send(JsonObject(payload + ("id" to JsonPrimitive(id))))
        return withTimeoutOrNull(timeoutMs) { waiter.await() } ?: run {
            pending.remove(id)
            HaResult(false, "timeout")
        }
    }

    private fun send(obj: JsonObject) { socket?.send(obj.toString()) }

    private suspend fun callTodo(service: String, data: Map<String, JsonElement>) = request(buildJsonObject {
        put("type", "call_service")
        put("domain", "todo")
        put("service", service)
        put("service_data", JsonObject(data))
        put("target", buildJsonObject { put("entity_id", entityId) })
    })

    /** Only the given fields are sent: some integrations reject a description. */
    override suspend fun updateItem(uid: String, rename: String?, status: String?, description: String?) =
        callTodo("update_item", buildMap {
            put("item", JsonPrimitive(uid))
            rename?.let { put("rename", JsonPrimitive(it)) }
            status?.let { put("status", JsonPrimitive(it)) }
            description?.let { put("description", JsonPrimitive(it)) }
        })

    /** HA assigns the uid; it arrives with the next snapshot. */
    override suspend fun addItem(summary: String) = callTodo("add_item", mapOf("item" to JsonPrimitive(summary)))

    override suspend fun removeItem(uid: String) =
        callTodo("remove_item", mapOf("item" to buildJsonArray { add(JsonPrimitive(uid)) }))

    @Synchronized
    private fun onFailure(gen: Int, message: String) {
        if (gen != generation) return
        lastError = message
        teardown()
        _state.value = HaState.ERROR
        scheduleReconnect()
    }

    @Synchronized
    private fun onClosed(gen: Int) {
        if (gen != generation) return
        teardown()
        _state.value = HaState.DISCONNECTED
        scheduleReconnect()
    }

    private fun teardown() {
        generation++
        pingJob?.cancel(); pingJob = null
        socket?.close(1000, null); socket = null
        subscriptionId = null
        pending.values.forEach { it.complete(HaResult(false, "disconnected")) }
        pending.clear()
    }

    /** min(T_max, T_base·2^attempt + jitter) */
    private fun scheduleReconnect() {
        if (!wantConnected) return
        reconnectJob?.cancel()
        attempts++
        val delayMs = min(
            Constants.MAX_RETRY_DELAY_MS,
            Constants.BASE_RETRY_DELAY_MS * (1L shl min(attempts, 6)) + Random.nextLong(1000),
        )
        reconnectJob = scope.launch { delay(delayMs); connect() }
    }

    @Synchronized
    fun disconnect() {
        wantConnected = false
        reconnectJob?.cancel()
        teardown()
        _state.value = if (isConfigured) HaState.DISCONNECTED else HaState.NOT_CONFIGURED
    }

    companion object {
        /** ws(s)://host[:port]/api/websocket from what people paste. */
        fun websocketUri(base: String): String {
            var raw = base.trim()
            val hadScheme = "://" in raw
            if (!hadScheme) raw = "http://$raw"
            val u = URI(raw)
            val host = u.host ?: throw IllegalArgumentException("no host in \"$base\"")
            val secure = u.scheme == "https" || u.scheme == "wss"
            val port = when {
                u.port != -1 -> ":${u.port}"
                !hadScheme -> ":${Constants.DEFAULT_WS_PORT}"
                else -> ""
            }
            return "${if (secure) "wss" else "ws"}://$host$port/api/websocket"
        }

        private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    }
}
