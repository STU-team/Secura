param(
    [Parameter(Mandatory=$true)][string]$Serial,
    [ValidateSet("com.stuteam.secura", "com.stuteam.secura.btest")]
    [string]$Package = "com.stuteam.secura.btest",
    [ValidateRange(0,180)][int]$Minutes = 30
)
# Read-only device telemetry. Keep the selected app running while practicing.
$ErrorActionPreference = 'Stop'
$out = Join-Path $PSScriptRoot '../app/build/reports'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$path = Join-Path $out ("guide-device-{0}.csv" -f (Get-Date -Format 'yyyyMMdd-HHmmss'))
function Read-GuideDeviceData([string[]]$Command) {
    $result = & adb -s $Serial shell @Command
    if ($LASTEXITCODE -ne 0) { throw "Device unavailable" }
    return $result -join [Environment]::NewLine
}
$timer = [Diagnostics.Stopwatch]::StartNew()
for ($minute = 0; $minute -le $Minutes; $minute=[math]::Min($minute+5,$Minutes)) {
    $wait = $minute * 60 - $timer.Elapsed.TotalSeconds
    if ($wait -gt 0) { Start-Sleep -Milliseconds ([int]($wait * 1000)) }
    $memory = Read-GuideDeviceData @('dumpsys','meminfo',$Package)
    $battery = Read-GuideDeviceData @('dumpsys','battery')
    $pss = if ($memory -match '(?m)^\s*TOTAL(?: PSS:)?\s+(\d+)') { [int]$Matches[1] }
    $temp = if ($battery -match 'temperature:\s*(-?\d+)') { [int]$Matches[1] / 10.0 }
    [pscustomobject]@{
        elapsedSec = [int]$timer.Elapsed.TotalSeconds
        package = $Package
        pssKB = $pss
        batteryC = $temp
    } | Export-Csv -NoTypeInformation -Encoding UTF8 -Append -LiteralPath $path
    if ($minute -eq $Minutes) { break }
}
Get-Content -LiteralPath $path
