package me.drew.flai.mcp.transport

import io.modelcontextprotocol.kotlin.sdk.JSONRPCMessage
import io.modelcontextprotocol.kotlin.sdk.JSONRPCNotification
import io.modelcontextprotocol.kotlin.sdk.JSONRPCRequest
import io.modelcontextprotocol.kotlin.sdk.JSONRPCResponse
import io.modelcontextprotocol.kotlin.sdk.RequestId
import io.modelcontextprotocol.kotlin.sdk.shared.AbstractTransport
import io.modelcontextprotocol.kotlin.sdk.shared.Transport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.concurrent.ConcurrentHashMap

/** Keeps SDK initialization ordered while allowing cancellation and discovery during long tool calls. */
class ConcurrentToolTransport(private val delegate: Transport) : AbstractTransport() {
    private val supervisor = SupervisorJob()
    private val scope = CoroutineScope(supervisor + Dispatchers.Default)
    private val requests = ConcurrentHashMap<RequestId, Job>()

    override suspend fun start() {
        delegate.onClose {
            supervisor.cancel()
            _onClose()
        }
        delegate.onError { _onError(it) }
        delegate.onMessage { message ->
            when {
                message is JSONRPCRequest && message.method == "tools/call" -> {
                    val job = scope.launch(start = CoroutineStart.LAZY) {
                        try {
                            _onMessage(message)
                        } finally {
                            requests.remove(message.id)
                        }
                    }
                    require(requests.putIfAbsent(message.id, job) == null) { "Request id is already in use" }
                    job.start()
                }
                message is JSONRPCNotification && message.method == "notifications/cancelled" -> {
                    val requestId = (message.params as? JsonObject)?.get("requestId")?.requestIdOrNull()
                    if (requestId != null) {
                        requests[requestId]?.cancel()
                    }
                }
                else -> _onMessage(message)
            }
        }
        delegate.start()
    }

    override suspend fun send(message: JSONRPCMessage) {
        if (message is JSONRPCResponse && requests[message.id]?.isCancelled == true) {
            return
        }
        delegate.send(message)
    }

    suspend fun stopRequests() {
        supervisor.cancelAndJoin()
    }

    override suspend fun close() {
        withContext(NonCancellable) {
            stopRequests()
            delegate.close()
        }
    }
}

fun JsonElement.requestIdOrNull(): RequestId? {
    val primitive = this as? JsonPrimitive ?: return null
    return if (primitive.isString) {
        RequestId.StringId(primitive.content)
    } else {
        primitive.longOrNull?.let { RequestId.NumberId(it) }
    }
}
