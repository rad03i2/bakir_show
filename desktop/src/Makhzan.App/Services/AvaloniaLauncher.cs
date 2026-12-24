using Makhzan.Presentation;
using System.Diagnostics;
using Avalonia.Controls;
using Avalonia.Input.Platform;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Services;

/// <summary>فتح الروابط (واتساب والمتصفح) ونسخ النص إلى الحافظة.</summary>
public sealed class AvaloniaLauncher(Func<TopLevel?> top) : ILauncher
{
    // Generated phone numbers can belong to real subscribers. Preview only.
    public Task<bool> OpenUrlAsync(string url) => Task.FromResult(false);

    public async Task<bool> CopyImageAsync(ReceiptCard card)
    {
        try
        {
            if (top()?.Clipboard is not { } clipboard)
            {
                return false;
            }

            using var bmp = ReceiptImageRenderer.Render(card);
            await clipboard.SetBitmapAsync(bmp).ConfigureAwait(true);
            return true;
        }
        catch (Exception ex) when (ex is InvalidOperationException or NotSupportedException or System.Runtime.InteropServices.ExternalException or IOException)
        {
            return false;
        }
    }

    public async Task CopyTextAsync(string text)
    {
        if (top()?.Clipboard is { } clipboard)
        {
            await clipboard.SetTextAsync(text).ConfigureAwait(true);
        }
    }
}
