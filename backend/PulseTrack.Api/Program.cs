using System.Threading.RateLimiting;
using Microsoft.AspNetCore.RateLimiting;

var data = Environment.GetEnvironmentVariable("PULSETRACK_DATA")
    ?? Path.Combine(Directory.GetCurrentDirectory(), "data");
Directory.CreateDirectory(data);
var app = PulseServer.Create(data, Environment.GetEnvironmentVariable("PULSETRACK_PASSWORD"),
    Environment.GetEnvironmentVariable("PULSETRACK_FAULTS") == "1");
await app.RunAsync();

public static class PulseServer
{
    public static WebApplication Create(string data, string? password, bool faults, int port = 5096)
    {
        var builder = WebApplication.CreateBuilder();
        builder.WebHost.UseUrls($"http://127.0.0.1:{port}");
        builder.WebHost.ConfigureKestrel(options => options.Limits.MaxRequestBodySize = 2 * 1024 * 1024);
        builder.Logging.ClearProviders();
        builder.Services.ConfigureHttpJsonOptions(options =>
            options.SerializerOptions.PropertyNameCaseInsensitive = false);
        builder.Services.AddRateLimiter(options =>
        {
            options.RejectionStatusCode = StatusCodes.Status429TooManyRequests;
            options.AddFixedWindowLimiter("login", limit =>
            {
                limit.PermitLimit = 20;
                limit.Window = TimeSpan.FromMinutes(1);
                limit.QueueProcessingOrder = QueueProcessingOrder.OldestFirst;
            });
        });

        var store = new Store(data, password);
        var app = builder.Build();
        app.UseRateLimiter();
        app.Use(async (context, next) =>
        {
            context.Response.Headers.CacheControl = "no-store";
            var request = context.Request;
            if (request.Path.StartsWithSegments("/auth"))
            {
                await next();
                return;
            }

            var auth = request.Headers.Authorization.ToString();
            if (!auth.StartsWith("Bearer ", StringComparison.OrdinalIgnoreCase) || !store.Authorized(auth[7..]))
            {
                context.Response.StatusCode = 401;
                return;
            }

            var fault = faults ? request.Headers["X-PulseTrack-Fault"].ToString() : "";
            switch (fault)
            {
                case "500": context.Response.StatusCode = 500; return;
                case "409": context.Response.StatusCode = 409; return;
                case "timeout": await Task.Delay(TimeSpan.FromSeconds(90), context.RequestAborted); break;
                case "slow": await Task.Delay(TimeSpan.FromSeconds(3), context.RequestAborted); break;
                case "lost": context.Items["lost"] = true; break;
            }
            await next();
        });

        app.MapPost("/auth/login", (LoginRequest request) => store.Login(request.Password))
            .RequireRateLimiting("login");
        app.MapPost("/auth/refresh", (RefreshRequest request) => store.Refresh(request.RefreshToken));
        app.MapGet("/exercises", () => Catalog.All);
        app.MapGet("/workouts", () => store.Workouts());
        app.MapPost("/workouts", (Mutation op, HttpContext ctx) =>
            op.Kind == "workout" && op.BaseVersion == 0 ? store.Push(op, ctx) : Results.BadRequest());
        app.MapPatch("/workouts/{id}", (string id, Mutation op, HttpContext ctx) =>
            op.Kind == "workout" && op.BaseVersion > 0 && id == op.Id ? store.Push(op, ctx) : Results.BadRequest());
        app.MapPost("/sync/push", (Mutation op, HttpContext ctx) => store.Push(op, ctx));
        app.MapGet("/sync/pull", (long after) => after < 0 ? Results.BadRequest() : store.Pull(after));
        return app;
    }
}

record LoginRequest(string Password);
record RefreshRequest(string RefreshToken);
