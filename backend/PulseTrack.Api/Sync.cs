using System.Text.Json;
using System.Text.Json.Serialization;
using Microsoft.Data.Sqlite;

record SetPayload(string Id, int Reps = 10, double Kg = 0, bool Done = false);
record LiftPayload(string Id, string ExerciseId, SetPayload[] Sets, int RestSeconds = 90);
record WorkoutPayload(string Id, string Name, long? StartedAt = null, long? FinishedAt = null,
    long? RestUntil = null, string? RestSetId = null)
{
    public LiftPayload[] Lifts { get; init; } = [];
}

record Mutation(string OperationId, string Kind, string Id, [property:JsonRequired] long BaseVersion,
    [property:JsonRequired] string? Payload)
{
    // Keep malformed payloads out of the pull stream. Store the original string for exact client ACKs.
    private static readonly JsonSerializerOptions Model = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        RespectNullableAnnotations = true,
        RespectRequiredConstructorParameters = true,
        UnmappedMemberHandling = JsonUnmappedMemberHandling.Disallow,
        AllowDuplicateProperties = false
    };

    public bool Valid(out WorkoutPayload? workout)
    {
        workout = null;
        if (string.IsNullOrWhiteSpace(OperationId) || OperationId.Length > 256 ||
            string.IsNullOrWhiteSpace(Id) || Id.Length > 256 || BaseVersion < 0 ||
            Kind is not ("exercise" or "template" or "workout")) return false;
        if (Payload == null) return Kind == "template";
        try
        {
            if (Kind == "exercise")
                return JsonSerializer.Deserialize<Exercise>(Payload, Model)?.Id == Id;
            workout = JsonSerializer.Deserialize<WorkoutPayload>(Payload, Model);
            return workout != null && workout.Id == Id && (workout.FinishedAt == null) == (Kind == "template") &&
                workout.Lifts.All(lift => lift != null && lift.Sets.All(set => set != null && double.IsFinite(set.Kg)));
        }
        catch (JsonException) { return false; }
    }
}

record Change(string Kind, string Id, long Version, string? Payload);

sealed partial class Store
{
    private static string? Payload(SqliteDataReader row, int column) =>
        row.IsDBNull(column) ? null : row.GetString(column);

    public IResult Push(Mutation op, HttpContext context)
    {
        if (!op.Valid(out var workout)) return Results.BadRequest();
        using var db = Open();
        // BEGIN IMMEDIATE serializes the idempotency lookup, version check and both writes.
        using var tx = db.BeginTransaction(deferred: false);
        var fingerprint = Hash(JsonSerializer.Serialize(op));
        using var lookup = Query(db, """
            SELECT fingerprint,status,version,payload FROM operations WHERE operationId=$operation
            """, ("operation", op.OperationId));
        lookup.Transaction = tx;
        using (var row = lookup.ExecuteReader())
        {
            if (row.Read())
            {
                if (!fingerprint.SequenceEqual((byte[])row[0])) return Results.BadRequest();
                var saved = new Change(op.Kind, op.Id, row.GetInt64(2), Payload(row, 3));
                return Results.Json(saved, statusCode: row.GetInt32(1));
            }
        }

        var current = new Change(op.Kind, op.Id, 0, null);
        using var read = Query(db, "SELECT version,payload FROM records WHERE kind=$kind AND id=$id",
            ("kind", op.Kind), ("id", op.Id));
        read.Transaction = tx;
        using (var row = read.ExecuteReader())
        {
            if (row.Read()) current = new Change(op.Kind, op.Id, row.GetInt64(0), Payload(row, 1));
        }

        var status = 409;
        if (current.Version == op.BaseVersion)
        {
            if (op.Kind != "exercise" && !UpdateWorkoutKeys(db, tx, op, workout, current.Version))
                return Results.UnprocessableEntity();
            using var next = Query(db, "UPDATE metadata SET version=version+1 RETURNING version");
            next.Transaction = tx;
            var version = (long)next.ExecuteScalar()!;
            current = new Change(op.Kind, op.Id, version, op.Payload);
            using var write = Query(db, "INSERT OR REPLACE INTO records VALUES ($kind,$id,$version,$payload)",
                ("kind", op.Kind), ("id", op.Id), ("version", version), ("payload", op.Payload));
            write.Transaction = tx;
            write.ExecuteNonQuery();
            status = 200;
        }

        using var result = Query(db, "INSERT INTO operations VALUES ($operation,$fingerprint,$status,$version,$payload)",
            ("operation", op.OperationId), ("fingerprint", fingerprint), ("status", status),
            ("version", current.Version), ("payload", current.Payload));
        result.Transaction = tx;
        result.ExecuteNonQuery();
        tx.Commit();

        if (status == 200 && context.Items.ContainsKey("lost"))
        {
            context.Abort();
            return Results.Empty;
        }
        return Results.Json(current, statusCode: status);
    }

    private List<Change> Read(string sql, params (string Name, object? Value)[] args)
    {
        using var db = Open();
        using var cmd = Query(db, sql, args);
        using var row = cmd.ExecuteReader();
        var changes = new List<Change>();
        while (row.Read())
            changes.Add(new Change(row.GetString(0), row.GetString(1), row.GetInt64(2), Payload(row, 3)));
        return changes;
    }

    public List<Change> Workouts() =>
        Read("SELECT kind,id,version,payload FROM records WHERE kind='workout' ORDER BY version");

    public IResult Pull(long after)
    {
        const int pageSize = 100;
        var changes = Read("""
            SELECT kind,id,version,payload FROM records WHERE version>$after ORDER BY version LIMIT $limit
            """, ("after", after), ("limit", pageSize + 1));
        var hasMore = changes.Count > pageSize;
        if (hasMore) changes.RemoveAt(pageSize);
        return Results.Ok(new { changes, hasMore });
    }
}
