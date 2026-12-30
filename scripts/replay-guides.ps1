# 在项目根目录执行 powershell -File scripts/replay-guides.ps1
$ErrorActionPreference = 'Stop'
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    & .\gradlew.bat --offline :core-recognize:testDebugUnitTest --rerun :app:testDebugUnitTest --rerun
    if ($LASTEXITCODE -ne 0) { throw "Guide replay failed" }
    $report = 'core-recognize/build/reports/guide-contract.csv'
    $rows = Import-Csv $report
    $rows | Group-Object course | ForEach-Object {
        $group = $_.Group
        $p = ($group | Measure-Object positive -Sum).Sum
        $wrong = ($group | Measure-Object wrong -Sum).Sum
        $miss = ($group | Measure-Object unknown -Sum).Sum
        $neg = ($group | Measure-Object negative -Sum).Sum
        $fp = ($group | Measure-Object falsePositive -Sum).Sum
        [pscustomobject]@{
            simulated = $_.Name
            steps = $group.Count
            positive = $p
            negative = $neg
            match = if ($p) { ($p - $wrong - $miss) / $p } else { 'NA' }
            unknown = if ($p) { $miss / $p } else { 'NA' }
            falsePositive = if ($neg) { $fp / $neg } else { 'NA' }
        }
    } | Format-Table -AutoSize
    Write-Output "SIMULATED ONLY - $report"
} finally {
    Pop-Location
}
