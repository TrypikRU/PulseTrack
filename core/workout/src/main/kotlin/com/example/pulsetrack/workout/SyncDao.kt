package com.example.pulsetrack.workout

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert

@Entity(tableName = "sync_metadata")
internal data class SyncMetadata(
    @PrimaryKey val id: Int = 1,
    val accountId: String? = null,
    val cursor: Long = 0,
    val lastSuccess: Long? = null,
    val revision: Long = 0,
)

// A clean row retains just the server version, including for deleted templates.
// While a request is outstanding, edits replace payload but never sentPayload.
@Entity(tableName = "sync_operations", primaryKeys = ["kind", "id"])
internal data class SyncOperation(
    val kind: String,
    val id: String,
    val version: Long = 0,
    val dirty: Boolean = false,
    val payload: String? = null,
    val operationId: String? = null,
    val sentPayload: String? = null,
    val conflicted: Boolean = false,
    val remote: String? = null,
    // A rejected upload keeps its local payload. A failed download keeps the remote payload.
    @ColumnInfo(defaultValue = "0") val deferred: Boolean = false,
) {
    fun request() = Push(checkNotNull(operationId), kind, id, version, sentPayload)
}

@Dao
internal interface SyncDao {
    @Query("SELECT * FROM sync_metadata WHERE id = 1")
    suspend fun metadata(): SyncMetadata?

    @Upsert
    suspend fun saveMetadata(metadata: SyncMetadata)

    @Query("SELECT * FROM sync_operations WHERE kind = :kind AND id = :id")
    suspend fun find(
        kind: String,
        id: String,
    ): SyncOperation?

    @Upsert
    suspend fun save(record: SyncOperation)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun bootstrap(records: List<SyncOperation>)

    @Query("SELECT count(*) FROM sync_operations WHERE dirty = 1 AND conflicted = 0")
    suspend fun pending(): Int

    @Query("SELECT * FROM sync_operations WHERE `deferred` = 1")
    suspend fun deferred(): List<SyncOperation>

    @Query("UPDATE sync_operations SET `deferred` = 0 WHERE dirty = 1 AND `deferred` = 1")
    suspend fun retryUploads()

    @Query("SELECT * FROM sync_operations WHERE conflicted = 1 ORDER BY kind, id")
    suspend fun conflicts(): List<SyncOperation>

    @Query(
        """SELECT * FROM sync_operations WHERE dirty = 1 AND conflicted = 0 AND `deferred` = 0
           ORDER BY operationId IS NULL, kind != 'exercise', rowid LIMIT 1""",
    )
    suspend fun next(): SyncOperation?
}

// Call only inside the same Room transaction as the domain write.
internal suspend fun SyncDao.enqueue(
    kind: String,
    id: String,
    payload: String?,
) {
    val row = find(kind, id) ?: SyncOperation(kind, id)
    save(
        row.copy(
            dirty = true,
            payload = payload,
            conflicted = row.conflicted || (row.deferred && !row.dirty),
            deferred = false,
        ),
    )
    val metadata = metadata() ?: SyncMetadata()
    saveMetadata(metadata.copy(revision = metadata.revision + 1))
}
