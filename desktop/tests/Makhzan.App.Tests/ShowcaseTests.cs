using Avalonia.Controls;
using Avalonia.Controls.Shapes;
using Avalonia.Headless.XUnit;
using Avalonia.Media;
using Avalonia.Threading;
using Makhzan.Presentation.Pages;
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
                new ShowVersion(), new AppInfo("1.0.3", store.DataPath), clock, AutoSync: false));
            Assert.False(demo.HasSession);
            Assert.False(main.ShowLogin);
            Assert.True(main.ShowShell, main.FatalMessage);
            var app = Assert.IsType<AppModel>(main.Model);
            Assert.True(app.Access.CanManageUsers && app.Access.CanSeeFinance);
            var users = await demo.ListUsersAsync();
            Assert.Equal(5, users.Count);
            Assert.Equal("manager0", app.Me?.UserId);
            Assert.Equal("وليد محمود", app.Me?.FullName);
            Assert.Equal("waleed@users.makhzan.invalid", app.Me?.Email);
            Assert.Equal("وليد محمود", users.Single(u => u.Id == "manager0").FullName);
            Assert.Contains(await demo.ActivityFeedAsync(), a => a.Actor == "وليد محمود");
            main.Shell!.GoTo(PageId.More);
            var more = Assert.IsType<MoreViewModel>(main.Shell.CurrentPage);
            Assert.Equal("وليد محمود", more.AccountName);
            Assert.Equal("manager0", more.AccountId);
            var view = new Makhzan.App.Views.MoreView { DataContext = more };
            var window = new Window { Content = view, Width = 1100, Height = 800 };
            window.Show();
            try
            {
                Dispatcher.UIThread.RunJobs();
                var portrait = view.FindControl<Ellipse>("AccountPortrait");
                Assert.NotNull(portrait);
                Assert.IsType<ImageBrush>(portrait.Fill);
            }
            finally { window.Close(); }
            Assert.Equal(76, app.Db.Customers.Count);
            Assert.All(app.Db.Customers, c => Assert.Matches("^0771[0-9]{7}$", c.Phone));
            Assert.Equal("مخزن ئاڤا", app.ShopName);
            Assert.Equal(5, app.Db.Customers.Count(c => c.Category == "چايخانه"));
            Assert.All(app.Db.Customers.Where(c => c.Category == "چايخانه"),
                c => Assert.StartsWith("چايخانه ", c.Name, StringComparison.Ordinal));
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
            // Recreate a saved 1.0.0 snapshot and check the in-place spelling migration.
            await store.SaveAsync(app.Db with
            {
                Settings = app.Db.Settings with { ShopName = "باكر شو" },
                Customers = [.. app.Db.Customers.Select(c => c.Category == "چايخانه"
                    ? c with { Category = "شيخانة", Name = c.Name.Replace("چايخانه", "شيخانة", StringComparison.Ordinal) } : c)],
                Transactions = [.. app.Db.Transactions.Select(t => t with
                    { Party = t.Party.Replace("چايخانه", "شيخانة", StringComparison.Ordinal) })],
            });
            var next = await new Showcase(store, clock.Today.AddDays(3)).LoadAsync();
            Assert.True(next!.Settings.SellFromTrailers);
            Assert.Equal("مخزن ئاڤا", next.Settings.ShopName);
            Assert.Equal(app.Db.Customers, next.Customers);
            Assert.Equal(app.Db.Transactions, next.Transactions);
            Assert.Equal(app.Db.Transactions[^1].Date, next.Transactions[^1].Date);
        }
        finally { dir.Delete(true); }
    }
}
