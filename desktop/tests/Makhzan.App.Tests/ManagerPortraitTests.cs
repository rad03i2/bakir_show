using System.Globalization;
using Avalonia.Headless.XUnit;
using Avalonia.Media;
using Makhzan.App.Converters;

namespace Makhzan.App.Tests;

public class ManagerPortraitTests
{
    [AvaloniaFact]
    public void Five_demo_accounts_have_distinct_cached_embedded_portraits()
    {
        var converter = ManagerPortraitConverter.Instance;
        var brushes = Enumerable.Range(0, 5).Select(i =>
            Assert.IsType<ImageBrush>(converter.Convert("manager" + i.ToString(CultureInfo.InvariantCulture),
                typeof(IBrush), null, CultureInfo.InvariantCulture))).ToArray();
        Assert.Equal(5, brushes.Distinct().Count());
        Assert.All(brushes, brush => Assert.NotNull(brush.Source));
        Assert.Same(brushes[0], converter.Convert("manager0", typeof(IBrush), null, CultureInfo.InvariantCulture));
        Assert.Null(converter.Convert("unknown", typeof(IBrush), null, CultureInfo.InvariantCulture));
    }
}
