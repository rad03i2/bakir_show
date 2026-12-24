using System.Globalization;
using Avalonia.Data.Converters;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Platform;

namespace Makhzan.App.Converters;

/// <summary>Local fictional portraits keyed by the stable demo account ID.</summary>
public sealed class ManagerPortraitConverter : IValueConverter
{
    public static readonly ManagerPortraitConverter Instance = new();

    // The five thumbnails are decoded once and cached for the life of the app.
    private static readonly Dictionary<string, Lazy<ImageBrush>> Portraits =
        Enumerable.Range(0, 5).ToDictionary(
            i => "manager" + i.ToString(CultureInfo.InvariantCulture),
            i => new Lazy<ImageBrush>(() =>
            {
                using var stream = AssetLoader.Open(new Uri($"avares://Makhzan/Assets/Managers/manager{i.ToString(CultureInfo.InvariantCulture)}.jpg"));
                return new ImageBrush { Source = new Bitmap(stream), Stretch = Stretch.UniformToFill };
            }), StringComparer.Ordinal);

    public object? Convert(object? value, Type targetType, object? parameter, CultureInfo culture) =>
        value is string id && Portraits.TryGetValue(id, out var portrait) ? portrait.Value : null;

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();
}
