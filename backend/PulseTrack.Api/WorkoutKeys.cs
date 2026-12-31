using Microsoft.Data.Sqlite;

sealed partial class Store
{
    private static readonly HashSet<string> BuiltInIds = Catalog.All.Select(e => e.Id).ToHashSet();

    private static void InitializeWorkoutKeys(SqliteConnection db)
    {
        using var tx = db.BeginTransaction(deferred: false);
        using var exists = Query(db, "SELECT 1 FROM sqlite_schema WHERE type='table' AND name='workout_keys'");
        exists.Transaction = tx;
        if (exists.ExecuteScalar() != null) return;

        // Keep every owner of a legacy collision. Either record can be repaired independently.
        using var migrate = Query(db, """
            CREATE TABLE workout_keys (
                kind TEXT, owner TEXT, slot TEXT, child TEXT,
                PRIMARY KEY(kind,owner,slot,child));
            CREATE INDEX workout_keys_child ON workout_keys(slot,child);
            INSERT OR IGNORE INTO workout_keys
            SELECT r.kind, r.id, 'lift', l.value ->> 'id'
            FROM records r, json_each(r.payload, '$.lifts') l
            WHERE r.kind IN ('template','workout')
            UNION ALL
            SELECT r.kind, r.id, 'set', s.value ->> 'id'
            FROM records r, json_each(r.payload, '$.lifts') l, json_each(l.value, '$.sets') s
            WHERE r.kind IN ('template','workout');
            """);
        migrate.Transaction = tx;
        migrate.ExecuteNonQuery();
        tx.Commit();
    }

    // Called after replay and version checks, in the same write transaction as records.
    // Returning false rolls back all key changes, leaving the operation available for retry.
    private static bool UpdateWorkoutKeys(SqliteConnection db, SqliteTransaction tx, Mutation op,
        WorkoutPayload? workout, long currentVersion)
    {
        // A legacy template sharing a workout ID must still be deletable.
        if (workout != null || currentVersion == 0)
        {
            using var other = Query(db, "SELECT 1 FROM records WHERE kind=$kind AND id=$id AND payload IS NOT NULL",
                ("kind", op.Kind == "template" ? "workout" : "template"), ("id", op.Id));
            other.Transaction = tx;
            if (other.ExecuteScalar() != null) return false;
        }

        using var clear = Query(db, "DELETE FROM workout_keys WHERE kind=$kind AND owner=$id",
            ("kind", op.Kind), ("id", op.Id));
        clear.Transaction = tx;
        clear.ExecuteNonQuery();
        if (workout == null) return true;

        using var exercise = Query(db, "SELECT 1 FROM records WHERE kind='exercise' AND id=$id AND payload IS NOT NULL",
            ("id", ""));
        exercise.Transaction = tx;
        using var claim = Query(db, """
            INSERT INTO workout_keys
            SELECT $kind,$owner,$slot,$child
            WHERE NOT EXISTS (SELECT 1 FROM workout_keys WHERE slot=$slot AND child=$child)
            """, ("kind", op.Kind), ("owner", op.Id), ("slot", ""), ("child", ""));
        claim.Transaction = tx;
        bool Claim(string slot, string id)
        {
            if (string.IsNullOrWhiteSpace(id) || id.Length > 256) return false;
            claim.Parameters["$slot"].Value = slot;
            claim.Parameters["$child"].Value = id;
            return claim.ExecuteNonQuery() == 1;
        }

        foreach (var lift in workout.Lifts)
        {
            if (!BuiltInIds.Contains(lift.ExerciseId))
            {
                exercise.Parameters["$id"].Value = lift.ExerciseId;
                if (exercise.ExecuteScalar() == null) return false;
            }
            if (!Claim("lift", lift.Id)) return false;
            foreach (var set in lift.Sets)
                if (!Claim("set", set.Id)) return false;
        }
        return workout.RestSetId == null || workout.Lifts.Any(l => l.Sets.Any(s => s.Id == workout.RestSetId));
    }
}
