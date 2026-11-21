param(
    [Parameter(Mandatory=$true)][string]$RuntimeResults,
    [Parameter(Mandatory=$true)][string]$RuntimeDirectory,
    [string]$Output = (Join-Path $PSScriptRoot '../docs/platform-verification-results.json')
)
$ErrorActionPreference='Stop'
$serverRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
function Artifact([string]$Path) {
    $file=Get-Item -LiteralPath $Path
    return @{file=$file.Name;bytes=$file.Length;sha256=(Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()}
}
$reports=@()
foreach($directory in @('surefire-reports','failsafe-reports')) {
    foreach($file in Get-ChildItem -LiteralPath (Join-Path $serverRoot "target/$directory") -Filter 'TEST-*.xml') {
        $suite=([xml][IO.File]::ReadAllText($file.FullName)).testsuite
        $reports+=@{name=$suite.name;tests=[int]$suite.tests;failures=[int]$suite.failures;errors=[int]$suite.errors;skipped=[int]$suite.skipped}
    }
}
$runtime=[IO.File]::ReadAllText([IO.Path]::GetFullPath($RuntimeResults))|ConvertFrom-Json
$result=[ordered]@{
    recordedAt=(Get-Date -Format o)
    scope='Windows native and real MySQL; Git Bash is not Linux; no Linux/systemd/Docker or full-stack resource acceptance'
    reports=$reports
    artifacts=@{jar=(Artifact (Join-Path $RuntimeDirectory 'server.jar'));runtimeZip=(Artifact "$RuntimeDirectory.zip");checksums=(Artifact (Join-Path $RuntimeDirectory 'SHA256SUMS'))}
    runtime=$runtime
    limitations=@('Real EMQX test skipped without Docker.','Linux/systemd, Linux container startup, GitHub Actions and Linux resource footprint unverified.','Idle sample has MQTT and cloud disabled and excludes MySQL/Broker memory; no production footprint or throughput promise.','Earlier communication benchmarks used the previous JAR, not this lean deployment artifact.')
}
[IO.File]::WriteAllText([IO.Path]::GetFullPath($Output),($result|ConvertTo-Json -Depth 12),[Text.UTF8Encoding]::new($false))
Write-Output "Generated $([IO.Path]::GetFullPath($Output)) from actual reports and runtime samples."
