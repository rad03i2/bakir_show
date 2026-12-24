using Avalonia.Headless.XUnit;
using Makhzan.Core.Model;
using Makhzan.Core.Storage;
using Makhzan.Presentation;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Tests;

public class ShowcaseTests
{
    [AvaloniaFact]
    public async Task Opens_local_dashboard_and_preserves_edits_without_a_session()
    {
        var dir = Directory.CreateTempSubdirectory();
        try
        {
            using var store = new FileDatabaseStore(dir.FullName);
            var clock = new FixedClock();
            var demo = new Showcase(store, clock.Today);
            using var main = new MainViewModel();
            await main.InitializeAsync(new HostServices(demo, demo, demo, demo, new FakeLauncher(),
                new ShowVersion(), new AppInfo("1.0.0", store.DataPath), clock, AutoSync: false));
            Assert.False(demo.HasSession);
            Assert.False(main.ShowLogin);
            Assert.True(main.ShowShell, main.FatalMessage);
            var app = Assert.IsType<AppModel>(main.Model);
            Assert.True(app.Access.CanManageUsers && app.Access.CanSeeFinance);
            Assert.Equal(5, (await demo.ListUsersAsync()).Count);
            Assert.Equal(76, app.Db.Customers.Count);
            Assert.All(app.Db.Customers, c => Assert.Matches("^0771[0-9]{7}$", c.Phone));
            Assert.Equal(10, app.Db.Trucks.Count);
            Assert.Equal(22, app.Db.Products.Count);
            Assert.Equal(53865750m, app.Report.Totals.StockValue);
            Assert.Equal(8503500m, app.Accounts.Values.Sum(a => a.Balance));
            Assert.All(app.Report.Rows, r => Assert.True(r.Available > 0));
            Assert.All(app.Db.Bookings, b => Assert.Null(BookingRules.Validate(b)));
            var follow = FollowUp.Rows(app);
            Assert.Contains(follow, r => r.Bucket == 2 && r.Overdue > 0);
            Assert.Contains(follow, r => r.Bucket == 3 && r.Overdue > 0);
            Assert.Contains(app.Db.Transactions, t => t.Type == TransactionType.Sell && t.Date == clock.Today);
            await app.CommitAsync(db => db with { Settings = db.Settings with { SellFromTrailers = true } });
            Assert.Equal(0, app.Sync.PendingCount);
            var next = await new Showcase(store, clock.Today.AddDays(3)).LoadAsync();
            Assert.True(next!.Settings.SellFromTrailers);
            Assert.Equal(app.Db.Transactions.Last().Date, next.Transactions.Last().Date);
        }
        finally { dir.Delete(true); }
    }
}
