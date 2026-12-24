using System.Globalization;
using System.Text.Json;
using System.Text.RegularExpressions;
using Makhzan.App.Services;
using Makhzan.Core.Cloud;
using Makhzan.Core.Model;
using Makhzan.Core.Storage;

namespace Makhzan.App;

/// <summary>The two apps read exactly the same fixtures. No credentials, network or upload queue.</summary>
public sealed partial class Showcase(IDatabaseStore local, DateOnly today) : IDatabaseStore, ISyncStateStore, ICloud, ICloudAuth
{
    private sealed record Team(CloudUser[] Users, string[] Permissions, ActivityEntry[] Activity, TeamMessage[] Chat);
    private Team _team = null!;
    private ReminderSettings _reminders = new();
    private readonly List<(string? Peer, TeamMessage Message)> _messages = [];
    private static readonly TimeSpan Baghdad = TimeSpan.FromHours(3);

    [GeneratedRegex("\"@([dt])(-?[0-9]+)\"")]
    private static partial Regex Token();

    private static string Read(string name, DateOnly day)
    {
        using var file = typeof(Showcase).Assembly.GetManifestResourceStream("Demo." + name + ".json")
            ?? throw new InvalidDataException(name);
        using var reader = new StreamReader(file);
        var midnight = new DateTimeOffset(day.ToDateTime(TimeOnly.MinValue), Baghdad);
        return Token().Replace(reader.ReadToEnd(), match =>
        {
            var n = int.Parse(match.Groups[2].Value, CultureInfo.InvariantCulture);
            if (match.Groups[1].Value == "d")
                return "\"" + day.AddDays(n).ToString("yyyy-MM-dd", CultureInfo.InvariantCulture) + "\"";
            var stamp = midnight.AddMinutes(n);
            return name == "team"
                ? "\"" + stamp.ToString("yyyy-MM-dd HH:mm:ss", CultureInfo.InvariantCulture) + "\""
                : stamp.ToUnixTimeMilliseconds().ToString(CultureInfo.InvariantCulture);
        });
    }

    public async Task<Database?> LoadAsync(CancellationToken ct = default)
    {
        // Untouched installations always open on the same business day. After the
        // first edit the normal file store owns the snapshot, including its dates.
        var db = await local.LoadAsync(ct).ConfigureAwait(false)
                 ?? await Task.Run(() => MakhzanJson.Deserialize(Read("database", today)), ct).ConfigureAwait(false);
        var corrected = CorrectNames(db);
        if (!ReferenceEquals(corrected, db))
        {
            await local.SaveAsync(corrected, ct).ConfigureAwait(false);
            db = corrected;
        }
        var day = DateOnly.FromDateTime(DateTimeOffset.FromUnixTimeMilliseconds(db.Settings.UpdatedAt).ToOffset(Baghdad).DateTime);
        _team = JsonSerializer.Deserialize<Team>(Read("team", day), MakhzanJson.Options) ?? throw new InvalidDataException();
        if (UiPrefs.Get("show-reminders") is { } saved)
        {
            try { _reminders = JsonSerializer.Deserialize<ReminderSettings>(saved, MakhzanJson.Options) ?? new(); }
            catch (JsonException) { _reminders = new(); }
        }
        return db;
    }

    private static Database CorrectNames(Database db)
    {
        static string Rename(string s) => s.StartsWith("شيخانة ", StringComparison.Ordinal)
            ? "چايخانه " + s["شيخانة ".Length..] : s;
        var oldShop = db.Settings.ShopName == "باكر شو";
        if (!oldShop && !db.Customers.Any(c => c.Category == "شيخانة" || Rename(c.Name) != c.Name)
            && !db.Transactions.Any(t => Rename(t.Party) != t.Party)) return db;
        return db with
        {
            Settings = oldShop ? db.Settings with { ShopName = "مخزن ئاڤا" } : db.Settings,
            Customers = [.. db.Customers.Select(c => c with
            {
                Category = c.Category == "شيخانة" ? "چايخانه" : c.Category, Name = Rename(c.Name),
            })],
            Transactions = [.. db.Transactions.Select(t => t with { Party = Rename(t.Party) })],
        };
    }

    public Task SaveAsync(Database db, CancellationToken ct = default) => local.SaveAsync(db, ct);

    private MeInfo Profile => new()
    {
        UserId = _team.Users[0].Id, FullName = _team.Users[0].FullName, Email = _team.Users[0].Email,
        Phone = _team.Users[0].Phone, Role = "manager", IsOwner = true, ShopName = "مخزن ئاڤا",
        ShopId = "bakir-show", Reminders = _reminders, EffectivePermissions = _team.Permissions,
    };
    public SyncState Load() => new() { Me = Profile, DeviceCode = "S" };
    public void Save(SyncState state) { } // Receipt numbers are recovered from the local ledger.
    public bool HasSession => false;
    public string? CurrentEmail => null;
    public Task<MeInfo> MeAsync(CancellationToken ct = default) => Task.FromResult(Profile);
    public Task<IReadOnlyList<CloudUser>> ListUsersAsync(CancellationToken ct = default) =>
        Task.FromResult<IReadOnlyList<CloudUser>>(_team.Users);
    public Task<IReadOnlyList<TeamMember>> TeamMembersAsync(CancellationToken ct = default) =>
        Task.FromResult<IReadOnlyList<TeamMember>>([.. _team.Users.Skip(1).Select(u => new TeamMember(u.Id, u.FullName, u.Role))]);
    public Task<IReadOnlyList<ActivityEntry>> ActivityFeedAsync(long? before = null, CancellationToken ct = default) =>
        Task.FromResult<IReadOnlyList<ActivityEntry>>(before == null ? _team.Activity : []);

    public Task<IReadOnlyList<TeamMessage>> TeamMessagesAsync(string? peer, string? before = null, CancellationToken ct = default)
    {
        lock (_messages)
        {
            if (before is not null) return Task.FromResult<IReadOnlyList<TeamMessage>>([]);
            IEnumerable<TeamMessage> seed = string.IsNullOrEmpty(peer) ? _team.Chat : [];
            return Task.FromResult<IReadOnlyList<TeamMessage>>([.. seed, .. _messages.Where(m => m.Peer == peer).Select(m => m.Message)]);
        }
    }

    public Task SendTeamMessageAsync(string id, string? peer, string body, CancellationToken ct = default)
    {
        var now = DateTimeOffset.UtcNow.ToOffset(Baghdad);
        lock (_messages)
        {
            if (_messages.All(m => m.Message.Id != id))
                _messages.Add((peer, new TeamMessage(id, Profile.UserId, Profile.FullName, body,
                    now.ToString("yyyy-MM-dd HH:mm:ss", CultureInfo.InvariantCulture), now.ToString("O", CultureInfo.InvariantCulture))));
        }
        return Task.CompletedTask;
    }

    private static CloudException Unavailable() => new(CloudErrorKind.Invalid, "هذه الخدمة غير متاحة في نسخة العرض المحلية");
    public Task<SessionInfo> LoginAsync(string login, string password, CancellationToken ct = default) => throw Unavailable();
    public Task LogoutAsync() => Task.CompletedTask;
    public Task<DeviceInfo> RegisterDeviceAsync(string deviceId, string name, string platform, string appVersion, CancellationToken ct = default) => throw Unavailable();
    public Task<PullPage> PullAsync(string? since, int limit, CancellationToken ct = default) => throw Unavailable();
    public Task<PushResult> PushAsync(string deviceId, Database changes, CancellationToken ct = default) => throw Unavailable();
    public Task<StatsInfo> StatsAsync(CancellationToken ct = default) => throw Unavailable();
    public Task<int> GenerateRemindersAsync(bool ignoreRepeat, CancellationToken ct = default) => throw Unavailable();
    public Task<PermissionCatalog> CatalogAsync(CancellationToken ct = default) => throw Unavailable();
    public Task<CloudUser> CreateUserAsync(NewUser user, CancellationToken ct = default) => throw Unavailable();
    public Task<CloudUser> UpdateUserAsync(string userId, UserPatch patch, CancellationToken ct = default) => throw Unavailable();
    public Task SetPasswordAsync(string userId, string password, CancellationToken ct = default) => throw Unavailable();
    public Task UpdateShopAsync(ShopPatch patch, CancellationToken ct = default)
    {
        if (patch.Reminders is not { } settings) throw Unavailable();
        _reminders = settings with { AutoSend = false, Enabled = false };
        UiPrefs.Set("show-reminders", JsonSerializer.Serialize(_reminders, MakhzanJson.Options));
        return Task.CompletedTask;
    }
}
