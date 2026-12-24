using Makhzan.Core.Updates;
using Makhzan.Presentation.Updates;

namespace Makhzan.App;

internal sealed class ShowVersion : IUpdateService
{
    public string CurrentVersion => typeof(ShowVersion).Assembly.GetName().Version!.ToString(3);
    public Task<UpdateCheck> CheckAsync(CancellationToken ct = default) => Task.FromResult(new UpdateCheck(false, null, CurrentVersion));
    public Task DownloadAndInstallAsync(ReleaseInfo release, IProgress<double> progress, CancellationToken ct = default) =>
        throw new NotSupportedException("التحديث من خلال مثبّت مخزن ئاڤا فقط");
}
