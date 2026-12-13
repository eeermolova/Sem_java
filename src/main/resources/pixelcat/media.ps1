$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType=WindowsRuntime]
$method = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.IsGenericMethodDefinition -and
    $_.GetParameters().Length -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
} | Select-Object -First 1
$request = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()
$task = $method.MakeGenericMethod([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]).Invoke($null, @($request))
$manager = $task.GetAwaiter().GetResult()
foreach ($session in $manager.GetSessions()) {
    try {
        if ($session.GetPlaybackInfo().PlaybackStatus.ToString() -eq 'Playing') {
            [Console]::WriteLine($session.SourceAppUserModelId)
        }
    } catch { }
}
