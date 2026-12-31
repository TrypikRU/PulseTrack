using System.Diagnostics;
using System.Net.Http.Json;
using System.Text.Json;
using System.Text.RegularExpressions;
using Microsoft.AspNetCore.Builder;
using Microsoft.Data.Sqlite;

var directory = Directory.CreateTempSubdirectory("pulsetrack-");
var data = directory.FullName;
const string push = "/sync/push", pull = "/sync/pull?after=0";
WebApplication? app = null;
HttpClient? client = null;
string? access = null;

async Task Start(bool faults)
{
    app = PulseServer.Create(data, null, faults, 0);
    await app.StartAsync();
    client = new HttpClient { BaseAddress = new Uri(app.Urls.Single()) };
}

async Task Stop()
{
    client?.Dispose();
    if (app != null)
    {
        await app.StopAsync();
        await app.DisposeAsync();
        app = null;
    }
}

static void Check(bool success, string scenario)
{
    if (!success) throw new Exception($"Failed: {scenario}");
}

async Task<JsonElement> Send(string path, object? body = null, int status = 200, string? fault = null,
    string? token = null, CancellationToken cancellation = default)
{
    var method = body == null ? HttpMethod.Get : path.StartsWith("/workouts/") ? HttpMethod.Patch : HttpMethod.Post;
    using var request = new HttpRequestMessage(method, path);
    if (body != null) request.Content = JsonContent.Create(body);
    if ((token ?? access) is string bearer) request.Headers.Authorization = new("Bearer", bearer);
    if (fault != null) request.Headers.Add("X-PulseTrack-Fault", fault);
    using var response = await client!.SendAsync(request, cancellation);
    Check((int)response.StatusCode == status, $"{path} expected {status}, got {(int)response.StatusCode}");
    var raw = await response.Content.ReadAsStringAsync(cancellation);
    return raw.Length == 0 ? default : JsonSerializer.Deserialize<JsonElement>(raw);
}

static object Op(string operationId, string id, long baseVersion = 0, string kind = "workout", bool delete = false)
{
    var payload = delete ? null : kind == "exercise"
        ? JsonSerializer.Serialize(new { id, name = operationId, muscle = "A", equipment = "B" })
        : JsonSerializer.Serialize(new { id, name = operationId, finishedAt = kind == "workout" ? 100L : (long?)null,
            lifts = new[] { new { id = $"lift-{id}", exerciseId = "squat", sets = new[] { new { id = $"set-{id}", kg = 5.5 } } } } });
    return new { operationId, kind, id, baseVersion, payload };
}

static object Plan(string operationId, string id, params object[] lifts) =>
    new { operationId, kind = "template", id, baseVersion = 0, payload = JsonSerializer.Serialize(new { id, name = id, lifts }) };

static object Lift(string id, string exerciseId, params string[] sets) =>
    new { id, exerciseId, sets = sets.Select(key => new { id = key }) };

static long Version(JsonElement json) => json.GetProperty("version").GetInt64();
static bool Same(JsonElement a, JsonElement b) => a.GetRawText() == b.GetRawText();

try
{
    await Start(true);
    await Send(pull, status: 401);
    await Send("/auth/login", new { password = "wrong" }, 401);
    var login = new { password = File.ReadAllText(Path.Combine(data, "password.txt")) };
    var first = await Send("/auth/login", login);
    var second = await Send("/auth/login", login);
    var account = first.GetProperty("accountId").GetString();
    Check(Guid.TryParse(account, out _) && account == second.GetProperty("accountId").GetString(), "account");
    var other = second.GetProperty("accessToken").GetString();
    access = first.GetProperty("accessToken").GetString();
    var refresh = new { refreshToken = first.GetProperty("refreshToken").GetString() };
    var session = await Send("/auth/refresh", refresh);
    await Send("/auth/refresh", refresh, 401);
    await Send(pull, status: 401);
    access = session.GetProperty("accessToken").GetString();
    Check((await Send(pull)).GetProperty("changes").GetArrayLength() == 0, "empty");
    var catalog = await Send("/exercises");
    var source = Path.GetFullPath("../../../../../core/workout/src/main/kotlin/com/example/pulsetrack/workout/ExerciseCatalog.kt",
        AppContext.BaseDirectory);
    var expected = Regex.Matches(File.ReadAllText(source), """Exercise\("([^"]+)", "([^"]+)", "([^"]+)", "([^"]+)"\)""");
    Check(expected.Count > 0 && catalog.GetArrayLength() == expected.Count, "catalog size");
    for (var i = 0; i < expected.Count; i++)
    {
        var entry = catalog[i];
        var fields = new[] { "id", "name", "muscle", "equipment" };
        for (var j = 0; j < fields.Length; j++)
            Check(entry.GetProperty(fields[j]).GetString() == expected[i].Groups[j + 1].Value, "catalog values");
    }
    Console.WriteLine("OK auth, token rotation, two sessions, Android catalog");

    await Send("/sync/pull?after=-1", status: 400);
    await Send(push, Op("bad", "one", delete: true), 400);
    await Send(push, Op("bad", "one", kind: "unknown"), 400);
    await Send(push, new { operationId = "bad", id = "one", kind = "workout", baseVersion = 0,
        payload = """{"id":"one","name":"incomplete"}""" }, 400);
    await Send(push, new { operationId = "bad", id = "one", kind = "template", baseVersion = 0 }, 400);
    await Send(push, new { operationId = "bad", id = "one", kind = "template", baseVersion = 0, payload = "{}" }, 400);
    var create = Op("new", "one");
    await Send(push, create, 500, "500");
    Check((await Send(push, create, 409, "409")).ValueKind == JsonValueKind.Undefined, "empty simulated conflict");
    using (var deadline = new CancellationTokenSource(250))
    {
        try
        {
            await Send(push, create, fault: "timeout", cancellation: deadline.Token);
            throw new Exception("Expected timeout");
        }
        catch (OperationCanceledException) when (deadline.IsCancellationRequested) { }
    }
    var clock = Stopwatch.StartNew();
    Check((await Send(pull, fault: "slow")).GetProperty("changes").GetArrayLength() == 0 &&
        clock.ElapsedMilliseconds >= 2800, "slow and no writes on failure");
    try
    {
        await Send(push, create, fault: "lost");
        throw new Exception("Expected lost response");
    }
    catch (HttpRequestException) { }
    var committed = (await Send(pull)).GetProperty("changes")[0];
    Check(Version(committed) == 1 && Same(committed, await Send(push, create)), "lost response recovery");
    Check(committed.GetProperty("payload").GetString() == JsonSerializer.SerializeToElement(create).GetProperty("payload").GetString(),
        "payload roundtrip");
    Console.WriteLine("OK validation, 500, 409, timeout, slow, lost response, retry");

    await Send(push, Op("new", "other"), 400);
    var editA = Op("edit-a", "one", 1);
    var editB = Op("edit-b", "one", 1);
    var updated = await Send("/workouts/one", editA);
    var conflict = await Send(push, editB, 409, token: other);
    Check(Version(updated) == 2 && Same(updated, conflict), "two devices conflict");
    await Send("/workouts/two", editA, 400);
    var resolved = await Send(push, Op("resolve", "one", 2), token: other);
    Check(Version(resolved) == 3 && Same((await Send("/workouts"))[0], resolved), "resolved");
    var parallel = await Task.WhenAll(Enumerable.Range(0, 8).Select(_ => Send("/workouts", Op("second", "two"))));
    Check(parallel.All(change => Version(change) == 4), "concurrent duplicate");
    await Send(push, Plan("collision", "two"), 422);
    await Send(push, Op("delete-workout", "two", kind: "template", delete: true), 422);
    await Send(push, Plan("nested", "bad", Lift("a", "squat"), Lift("a", "squat")), 422);
    await Send(push, Plan("nested", "bad", Lift("a", "squat", "s", "s")), 422);
    await Send(push, Plan("nested", "bad", Lift("a", "squat", "s"), Lift("b", "squat", "s")), 422);
    await Send(push, Plan("nested", "bad", Lift(" ", "squat")), 422);
    await Send(push, Plan("nested", "bad", Lift("a", "squat", "")), 422);
    await Send(push, Plan("nested", "bad", Lift("lift-one", "squat")), 422);
    await Send(push, Plan("nested", "bad", Lift("a", "squat", "set-two")), 422);
    await Send("/workouts/one", new { operationId = "bad-edit", kind = "workout", id = "one", baseVersion = 3,
        payload = JsonSerializer.Serialize(new { id = "one", name = "edit", finishedAt = 100L,
            lifts = new[] { Lift("replacement", "squat", "set-two") } }) }, 422);
    await Send(push, Plan("rollback", "bad", Lift("lift-one", "squat")), 422);
    Check(Same((await Send("/workouts"))[0], resolved), "failed edit preserves previous payload");
    await Send(push, new { operationId = "bad-rest", kind = "template", id = "bad", baseVersion = 0,
        payload = """{"id":"bad","name":"plan","restSetId":"missing"}""" }, 422);
    Check(Version(await Send(push, Op("template", "plan", kind: "template"))) == 5, "rejections consume no version");
    await Send("/workouts", Op("reverse", "plan"), 422);
    var tombstone = await Send(push, Op("delete", "plan", 5, "template", true));
    Check(Version(tombstone) == 6 && tombstone.GetProperty("payload").ValueKind == JsonValueKind.Null, "tombstone");
    Check(Same(await Send(push, Op("stale", "plan", kind: "template"), 409), tombstone), "stale create");
    Check(Version(await Send(push, Op("missing", "none", 10), 409)) == 0, "missing");
    await Stop();
    await Start(false);
    Check((await Send("/auth/login", login)).GetProperty("accountId").GetString() == account, "stable account");
    Check(Same(await Send(push, create, fault: "500"), committed), "durable replay and faults off");
    Check(Same(await Send(push, editB, 409), conflict), "durable conflict");
    Console.WriteLine("OK workouts, conflict, concurrent replay, tombstone, restart");

    for (var i = 0; i < 98; i++)
        await Send(push, Op($"e{i}", $"id{i}", kind: "exercise"));
    var page = await Send(pull);
    var versions = page.GetProperty("changes").EnumerateArray().Select(Version).ToArray();
    Check(page.GetProperty("hasMore").GetBoolean() && versions.SequenceEqual(new long[] {3,4,6}
        .Concat(Enumerable.Range(7, 97).Select(x => (long)x))), "first page sorted and compacted");
    var last = await Send($"/sync/pull?after={versions[^1]}");
    Check(!last.GetProperty("hasMore").GetBoolean() && last.GetProperty("changes").GetArrayLength() == 1 &&
        Version(last.GetProperty("changes")[0]) == 104, "cursor");
    Console.WriteLine("OK ordered paged pull");

    var dependent = Plan("dependent", "custom-plan", Lift("a", "custom", "s"), Lift("b", "custom", "t"));
    await Send(push, dependent, 422);
    Check(Version(await Send(push, Op("custom-exercise", "custom", kind: "exercise"))) == 105, "exercise first");
    var accepted = await Send(push, dependent);
    Check(Version(accepted) == 106 && Same(accepted, await Send(push, dependent)), "retry after dependency");
    var stale = Plan("stale-custom", "custom-plan", Lift("a", "missing"));
    Check(Same(await Send(push, stale, 409), accepted), "version precedes dependency");
    var competing = await Task.WhenAll(new[] { "red", "blue" }.Select(async id =>
    {
        using var request = new HttpRequestMessage(HttpMethod.Post, push);
        request.Headers.Authorization = new("Bearer", access);
        request.Content = JsonContent.Create(Plan(id, id, Lift(id, "squat", "shared")));
        using var response = await client!.SendAsync(request);
        return (int)response.StatusCode;
    }));
    Check(competing.Order().SequenceEqual(new[] { 200, 422 }), "atomic child ownership");
    Console.WriteLine("OK Room keys, dependencies, retry, concurrent collision");

    await Stop();
    // Simulate the old schema in the temporary fixture, including a duplicate owner.
    using (var db = new SqliteConnection(new SqliteConnectionStringBuilder
        { DataSource = Path.Combine(data, "pulse.db"), Pooling = false }.ToString()))
    {
        db.Open();
        using var seed = db.CreateCommand();
        seed.CommandText = """
            DROP TABLE workout_keys;
            INSERT INTO records VALUES ('template','legacy',108,$payload);
            UPDATE metadata SET version=108;
            """;
        seed.Parameters.AddWithValue("$payload", JsonSerializer.SerializeToElement(
            Plan("legacy", "legacy", Lift("a", "absent", "s"))).GetProperty("payload").GetString());
        seed.ExecuteNonQuery();
    }
    await Start(false);
    Check((await Send("/sync/pull?after=107")).GetProperty("changes").GetArrayLength() == 1, "preserve legacy");
    Check(Same(await Send(push, dependent), accepted), "legacy replay");
    await Send(push, Plan("legacy-check", "check", Lift("new", "squat", "s")), 422);
    await Send(push, Op("repair", "legacy", 108, "template", true));
    await Send(push, Plan("legacy-check", "check", Lift("a", "squat")), 422);
    await Send(push, Op("remove", "custom-plan", 106, "template", true));
    await Send(push, Plan("legacy-check", "check", Lift("a", "squat", "s")));
    Console.WriteLine("OK legacy index migration, independent repair and key release");
}
finally
{
    await Stop();
    directory.Delete(recursive: true);
}
