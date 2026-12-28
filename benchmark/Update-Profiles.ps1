# Run after both ProfileGenerator tests finish on the same connected device.
param(
    [string]$Serial = $env:ANDROID_SERIAL,
    [string]$Adb = "$env:LOCALAPPDATA\Android\sdk\platform-tools\adb.exe"
)

$ErrorActionPreference = 'Stop'
if (!(Test-Path -LiteralPath $Adb)) { $Adb = (Get-Command adb -ErrorAction Stop).Source }
$device = if ($Serial) { @('-s', $Serial) } else { @() }
$root = Split-Path -Parent $PSScriptRoot
$work = New-Item -ItemType Directory -Force (Join-Path $PSScriptRoot 'build/profiles')
$output = '/sdcard/Android/media/com.example.pulsetrack.benchmark'

function Read-PulseProfile([string]$Name) {
    $target = Join-Path $work.FullName $Name
    & $Adb @device pull "$output/$Name" $target | Out-Host
    if ($LASTEXITCODE) { throw "Cannot pull $Name" }
    # Keep application rules. Android libraries contribute their own profiles during assembly.
    $rules = @(Get-Content -LiteralPath $target -Encoding utf8 | Where-Object {
        $_ -cmatch '^[HSP]*Lcom/example/pulsetrack/'
    })
    if ($rules.Count -eq 0) { throw "No PulseTrack rules in $Name" }
    return $rules
}

$startup = @(Read-PulseProfile 'ProfileGenerator_startup-startup-prof.txt')
$navigation = @(Read-PulseProfile 'ProfileGenerator_navigation-baseline-prof.txt')
if (!($startup -match '/MainActivity;') -or !($navigation -match '/StatisticsKt;')) {
    throw 'Incomplete profile. Run both journeys again.'
}

# Union ART flags for methods called during both startup and navigation.
$methods = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
foreach ($line in ($startup + $navigation)) {
    if ($line -cmatch '^([HSP]*)(L.+)$') {
        $key = $Matches[2]
        $flags = $methods[$key] + $Matches[1]
        $methods[$key] = ('H','S','P' | Where-Object { $flags.Contains($_) }) -join ''
    }
}
$baseline = foreach ($key in $methods.Keys) { $methods[$key] + $key }
$encoding = [Text.UTF8Encoding]::new($false)
[IO.File]::WriteAllLines((Join-Path $root 'app/src/main/startup-prof.txt'), [string[]]$startup, $encoding)
[IO.File]::WriteAllLines((Join-Path $root 'app/src/main/baseline-prof.txt'), [string[]]$baseline, $encoding)
Write-Output "Startup rules: $($startup.Count), baseline rules: $($baseline.Count)"
