using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Microsoft.Data.Sqlite;

sealed partial class Store
{
    private readonly string connectionString;
    private readonly byte[] passwordHash;
    private readonly string accountId;

    public Store(string directory, string? password)
    {
        if (password is null)
        {
            var path = Path.Combine(directory, "password.txt");
            if (!File.Exists(path))
            {
                using var writer = new StreamWriter(File.Open(path, FileMode.CreateNew, FileAccess.Write));
                writer.Write(Convert.ToHexString(RandomNumberGenerator.GetBytes(12)));
            }
            password = File.ReadAllText(path).Trim();
        }
        if (string.IsNullOrWhiteSpace(password))
            throw new InvalidOperationException("Set a non-empty PulseTrack password.");
        passwordHash = Hash(password);

        connectionString = new SqliteConnectionStringBuilder
        {
            DataSource = Path.Combine(directory, "pulse.db"),
            Pooling = false
        }.ToString();
        using var db = Open();
        using var init = Query(db, """
            PRAGMA journal_mode = WAL;
            CREATE TABLE IF NOT EXISTS metadata (singleton INTEGER PRIMARY KEY CHECK(singleton=1), account TEXT, version INTEGER);
            INSERT OR IGNORE INTO metadata VALUES (1, $account, 0);
            CREATE TABLE IF NOT EXISTS sessions (
                access BLOB PRIMARY KEY, refresh BLOB UNIQUE, accessUntil INTEGER, refreshUntil INTEGER);
            CREATE TABLE IF NOT EXISTS records (
                kind TEXT, id TEXT, version INTEGER UNIQUE, payload TEXT, PRIMARY KEY(kind,id));
            CREATE TABLE IF NOT EXISTS operations (
                operationId TEXT PRIMARY KEY, fingerprint BLOB, status INTEGER, version INTEGER, payload TEXT);
            """, ("account", Guid.NewGuid().ToString()));
        init.ExecuteNonQuery();
        InitializeWorkoutKeys(db);
        using var account = Query(db, "SELECT account FROM metadata");
        accountId = (string)account.ExecuteScalar()!;
    }

    private SqliteConnection Open()
    {
        var db = new SqliteConnection(connectionString);
        db.Open();
        return db;
    }

    private static SqliteCommand Query(SqliteConnection db, string sql, params (string Name, object? Value)[] args)
    {
        var cmd = db.CreateCommand();
        cmd.CommandText = sql;
        foreach (var (name, value) in args)
            cmd.Parameters.AddWithValue("$" + name, value ?? DBNull.Value);
        return cmd;
    }

    private static byte[] Hash(string text) => SHA256.HashData(Encoding.UTF8.GetBytes(text));

    public IResult Login(string? password) =>
        password != null && CryptographicOperations.FixedTimeEquals(Hash(password), passwordHash)
            ? Issue(null) : Results.Unauthorized();

    public IResult Refresh(string? refresh) =>
        refresh?.Length == 64 ? Issue(refresh) : Results.Unauthorized();

    private IResult Issue(string? previous)
    {
        using var db = Open();
        using var tx = db.BeginTransaction();
        var now = DateTimeOffset.UtcNow.ToUnixTimeSeconds();
        using var prune = Query(db, "DELETE FROM sessions WHERE refreshUntil <= $now", ("now", now));
        prune.Transaction = tx;
        prune.ExecuteNonQuery();
        if (previous != null)
        {
            using var consume = Query(db, "DELETE FROM sessions WHERE refresh=$token", ("token", Hash(previous)));
            consume.Transaction = tx;
            if (consume.ExecuteNonQuery() != 1) return Results.Unauthorized();
        }
        var accessToken = Convert.ToHexString(RandomNumberGenerator.GetBytes(32));
        var refreshToken = Convert.ToHexString(RandomNumberGenerator.GetBytes(32));
        using var insert = Query(db, "INSERT INTO sessions VALUES ($access,$refresh,$short,$long)",
            ("access", Hash(accessToken)), ("refresh", Hash(refreshToken)),
            ("short", now + 900), ("long", now + 30 * 86400));
        insert.Transaction = tx;
        insert.ExecuteNonQuery();
        tx.Commit();
        return Results.Ok(new { accessToken, refreshToken, accountId });
    }

    public bool Authorized(string token)
    {
        if (token.Length != 64) return false;
        using var db = Open();
        using var check = Query(db, "SELECT 1 FROM sessions WHERE access=$token AND accessUntil>$now",
            ("token", Hash(token)), ("now", DateTimeOffset.UtcNow.ToUnixTimeSeconds()));
        return check.ExecuteScalar() != null;
    }
}
