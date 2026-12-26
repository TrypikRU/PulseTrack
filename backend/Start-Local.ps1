param(
    [string]$Serial = $env:ANDROID_SERIAL,
    [string]$Adb = "$env:LOCALAPPDATA\Android\sdk\platform-tools\adb.exe"
)

$ErrorActionPreference = 'Stop'
if (!(Test-Path -LiteralPath $Adb)) { $Adb = (Get-Command adb -ErrorAction Stop).Source }
$device = if ($Serial) { @('-s', $Serial) } else { @() }
& $Adb @device reverse tcp:5096 tcp:5096
if ($LASTEXITCODE -ne 0) { throw 'Connect one USB debugging device or provide -Serial.' }

$api = Join-Path $PSScriptRoot 'PulseTrack.Api'
$server = Join-Path $PSScriptRoot '.tools/server/PulseTrack.Api.exe'
if (Get-Process -Name 'PulseTrack.Api' -ErrorAction SilentlyContinue | Where-Object { $_.Path -eq $server }) {
    Write-Host 'PulseTrack is already running. USB forwarding restored.'
    return
}
Push-Location $api
try {
    Write-Host 'PulseTrack - http://127.0.0.1:5096 - Ctrl+C to stop'
    if (Test-Path -LiteralPath $server) {
        & $server
    } else {
        & dotnet run --project PulseTrack.Api.csproj
    }
    if ($LASTEXITCODE -ne 0) { throw 'Server failed to start. Check port 5096 and the .NET runtime.' }
} finally {
    Pop-Location
}
