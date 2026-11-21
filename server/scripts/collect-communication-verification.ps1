param(
    [Parameter(Mandatory=$true)][string]$EvidenceDirectory,
    [Parameter(Mandatory=$true)][string]$SmokeDirectory,
    [string]$Output = (Join-Path $PSScriptRoot '../docs/communication-verification-results.json')
)
$ErrorActionPreference='Stop'
$serverRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
function Read-JsonFile([string]$Path) { return [IO.File]::ReadAllText([IO.Path]::GetFullPath($Path)) | ConvertFrom-Json }
function Artifact([string]$Path) {
    $file=Get-Item -LiteralPath $Path
    return @{file=$file.Name;bytes=$file.Length;sha256=(Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()}
}
$reports=@()
foreach($directory in @('surefire-reports','failsafe-reports')) {
    foreach($file in Get-ChildItem -LiteralPath (Join-Path $serverRoot "target/$directory") -Filter 'TEST-*.xml') {
        $suite=([xml][IO.File]::ReadAllText($file.FullName)).testsuite
        $reports+=@{name=$suite.name;tests=[int]$suite.tests;failures=[int]$suite.failures;errors=[int]$suite.errors;skipped=[int]$suite.skipped;seconds=[double]$suite.time}
    }
}
$scenarios=@()
foreach($count in @(100,500,1000)) {
    $scenarios+=@{devices=$count;before=(Read-JsonFile (Join-Path $EvidenceDirectory "before-$count.json"));after=(Read-JsonFile (Join-Path $EvidenceDirectory "after-$count.json"))}
}
$diagnostics=@()
foreach($file in Get-ChildItem -LiteralPath $EvidenceDirectory -Filter 'diagnostic-*.json') {
    $diagnostics+=@{file=$file.Name;result=(Read-JsonFile $file.FullName)}
}
$result=[ordered]@{
    recordedAt=(Get-Date -Format o)
    scope='Windows loopback HTTP + NanoMQ + real MySQL 8.4; simulated DEVICE_INFO receipts; no production EMQX or WAN SLO claim'
    runtime=@{java='25.0.5+8';springBoot='4.1.2';mybatisPlus='3.5.18';maven='3.9.9'}
    reports=$reports
    artifacts=@{finalJar=(Artifact (Join-Path $serverRoot 'target/classaegis-server-0.1.0-SNAPSHOT.jar'));baselineJar=(Artifact (Join-Path $EvidenceDirectory 'server.jar'));performanceJar=(Artifact (Join-Path $EvidenceDirectory 'optimized-server.jar'));goVectors=(Artifact (Join-Path $serverRoot 'target/go-vectors.json'))}
    scenarios=$scenarios
    reconnect=(Read-JsonFile (Join-Path $EvidenceDirectory 'reconnect-1000.json'))
    core=@{mqtt=(Read-JsonFile (Join-Path $SmokeDirectory 'java25-mqtt-summary.json'));restartHttp=(Read-JsonFile (Join-Path $SmokeDirectory 'java25-restart-http-summary.json'));ipcPorts=@(28017,28018);overlay='Only IPC port constants changed for isolated smoke binaries; installed services were preserved.'}
    diagnostics=$diagnostics
    limitations=@('One earlier comparison run failed with HTTP client 30 second timeout; retained in workspace diagnostic-client-timeout.log. Cause not fully isolated.','Long run tail latency varies; local disk and concurrent host work are uncontrolled.','Duplicate-delivery intermediate implementation was fixed and regression tested; diagnostic measurements are not final results.','Real EMQX auth/ACL/TLS, Docker image build, full compose startup and production cloud/WSS remain unverified.','Cloud disabled during local performance tests. Reconnect test uses NanoMQ and does not cover durable production broker sessions.')
}
$outputPath=[IO.Path]::GetFullPath($Output)
[IO.File]::WriteAllText($outputPath,($result|ConvertTo-Json -Depth 15),[System.Text.UTF8Encoding]::new($false))
Write-Output "Generated $outputPath from test reports and measured result files."
