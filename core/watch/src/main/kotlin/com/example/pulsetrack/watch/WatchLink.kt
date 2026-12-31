package com.example.pulsetrack.watch

import android.content.Context
import com.example.pulsetrack.workout.PhonePlan
import com.example.pulsetrack.workout.WatchCommand
import com.example.pulsetrack.workout.WatchReceipt
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

@Serializable
data class Frame(
    val plan: PhonePlan,
    val receipt: WatchReceipt? = null,
)

private const val PLAN = "/pulse7/plan"
private const val COMMAND = "/pulse7/command"
private const val REQUEST = "/pulse7/request"

// Each side owns a single persistent item. Only a matching receipt advances the queue.
class WatchLink(
    context: Context,
    private val peer: String,
) {
    private val data = Wearable.getDataClient(context)
    private val messages = Wearable.getMessageClient(context)
    private val capabilities = Wearable.getCapabilityClient(context)
    private val json = Json { ignoreUnknownKeys = true }

    fun observe(change: (Boolean) -> Unit) {
        capabilities.addListener({ change(it.nodes.isNotEmpty()) }, peer)
    }

    suspend fun connected(request: Boolean): Boolean {
        val nodes = capabilities.getCapability(peer, CapabilityClient.FILTER_REACHABLE).await().nodes
        if (request) nodes.forEach { messages.sendMessage(it.id, REQUEST, byteArrayOf()) }
        return nodes.isNotEmpty()
    }

    suspend fun publish(frame: Frame) = put(PLAN, json.encodeToString(frame))

    suspend fun publish(command: WatchCommand?) = put(COMMAND, command?.let { json.encodeToString(it) })

    suspend fun frame(): Frame? = get(PLAN)?.let { json.decodeFromString(it) }

    suspend fun command(): WatchCommand? = get(COMMAND)?.let { json.decodeFromString(it) }

    private suspend fun put(
        path: String,
        value: String?,
    ) {
        val payload =
            withContext(Dispatchers.IO) {
                val bytes = ByteArrayOutputStream()
                if (value != null) GZIPOutputStream(bytes).use { it.write(value.encodeToByteArray()) }
                bytes.toByteArray()
            }
        data.putDataItem(PutDataRequest.create(path).setData(payload).setUrgent()).await()
    }

    private suspend fun get(path: String): String? {
        val items = data.dataItems.await()
        val bytes =
            try {
                items.firstOrNull { it.uri.path == path }?.data
            } finally {
                items.release()
            }
        if (bytes == null || bytes.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            GZIPInputStream(bytes.inputStream()).bufferedReader().use { it.readText() }
        }
    }
}

abstract class LinkListener : WearableListenerService() {
    abstract fun refresh()

    override fun onDataChanged(events: DataEventBuffer) = refresh()

    override fun onMessageReceived(event: MessageEvent) = refresh()
}

suspend fun exchange(
    unavailable: () -> Unit,
    work: suspend () -> Unit,
) {
    try {
        work()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        unavailable()
    }
}
