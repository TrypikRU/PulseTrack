package com.example.pulsetrack.sync

import android.content.Context
import com.example.pulsetrack.workout.SyncConflict
import com.example.pulsetrack.workout.SyncStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.security.GeneralSecurityException

private const val MAX_PORT = 65535

data class SyncStatus(
    val connected: Boolean = false,
    val busy: Boolean = false,
    val issue: Issue? = null,
)

class SyncEngine internal constructor(
    private val store: SyncStore,
    private val sessions: Sessions,
    private val exchange: Exchange,
) {
    companion object {
        fun create(
            context: Context,
            store: SyncStore,
            port: Int = 5096,
        ): SyncEngine {
            require(port in 1..MAX_PORT)
            val vault = SessionVault(context, "pulse-sync-$port")
            return SyncEngine(store, vault, Exchange(api("http://127.0.0.1:$port/"), vault))
        }
    }

    private val mutex = Mutex()
    private val current = MutableStateFlow(SyncStatus())
    val status = current.asStateFlow()
    val queue = store.state

    suspend fun restore() =
        exclusive {
            val session = sessions.read() ?: return@exclusive
            attach(session)
        }

    private suspend fun attach(session: Session) {
        if (!store.bind(session.accountId)) throw SyncFailure(Issue.OtherAccount)
        current.value = SyncStatus(connected = true, busy = true)
    }

    suspend fun connect(password: String) =
        exclusive {
            val session = exchange.login(password)
            if (!store.bind(session.accountId)) throw SyncFailure(Issue.OtherAccount)
            sessions.save(session)
            current.value = SyncStatus(connected = true, busy = true)
        }

    suspend fun disconnect() =
        exclusive {
            sessions.clear()
            current.value = SyncStatus()
        }

    suspend fun resolve(
        conflict: SyncConflict,
        keepLocal: Boolean,
    ) = exclusive {
        if (!store.resolve(conflict, keepLocal)) throw SyncFailure(Issue.Changed)
    }

    suspend fun sync(onlyPending: Boolean = false) =
        exclusive {
            val session = sessions.read() ?: return@exclusive
            attach(session)
            if (!store.prepareUploads(onlyPending)) return@exclusive
            upload()
            store.apply(exchange.download(store.cursor()))
            // A local edit may have committed while the server was returning the last page.
            upload()
            store.completed(System.currentTimeMillis())
        }

    private suspend fun upload() {
        while (true) {
            val push = store.next() ?: break
            exchange.send(push, store::ack, store::conflict, store::reject)
        }
    }

    // One writer for token rotation, conflict resolution and all manual/background syncs.
    private suspend fun exclusive(action: suspend () -> Unit): Issue? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                current.value = current.value.copy(busy = true, issue = null)
                var issue: Issue? = null
                try {
                    action()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SyncFailure) {
                    issue = e.issue
                } catch (_: SerializationException) {
                    issue = Issue.InvalidResponse
                } catch (_: GeneralSecurityException) {
                    issue = Issue.Login
                } catch (_: IOException) {
                    issue = Issue.Network
                } catch (_: Exception) {
                    issue = Issue.Storage
                } finally {
                    val connected = current.value.connected && issue != Issue.Login && issue != Issue.OtherAccount
                    current.value = SyncStatus(connected, issue = issue)
                }
                issue
            }
        }
}
