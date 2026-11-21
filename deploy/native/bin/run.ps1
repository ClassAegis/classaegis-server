[CmdletBinding(PositionalBinding=$false)]
param(
    [string]$RuntimeDirectory,
    [Parameter(Position=0,ValueFromRemainingArguments=$true)][string[]]$ApplicationArguments
)
$ErrorActionPreference='Stop'
if([string]::IsNullOrEmpty($RuntimeDirectory)) { $RuntimeDirectory=Join-Path $PSScriptRoot '..' }
$runtimeRoot=[IO.Path]::GetFullPath($RuntimeDirectory)
$configFile=if($env:SP_CONFIG_FILE) { $env:SP_CONFIG_FILE } else { Join-Path $runtimeRoot 'config/server.env' }
if(-not (Test-Path -LiteralPath $configFile -PathType Leaf)) { throw 'Missing config/server.env; initialize and configure first.' }
$seen=@{}
foreach($line in [IO.File]::ReadAllLines($configFile)) {
    if($line.Length -eq 0 -or $line.StartsWith('#')) { continue }
    if($line -notmatch '^([A-Z][A-Z0-9_]*)=(.*)$') { throw 'Invalid config line.' }
    $key=$Matches[1]; $value=$Matches[2]
    if($key -notlike 'SP_*' -and $key -ne 'SPRING_PROFILES_ACTIVE') { throw "Unsupported config key: $key" }
    if($seen.ContainsKey($key)) { throw "Duplicate config key: $key" }
    $seen[$key]=$true
    [Environment]::SetEnvironmentVariable($key,$value,'Process')
}
foreach($key in @('SP_SCHOOL_CODE','SP_DB_URL','SP_DB_USER','SP_DB_PASSWORD')) {
    $value=[Environment]::GetEnvironmentVariable($key,'Process')
    if([string]::IsNullOrEmpty($value) -or $value -eq 'CHANGE_ME') { throw "Configure $key first." }
}
$heapMb=512
if($env:SP_HEAP_MB -and (-not [int]::TryParse($env:SP_HEAP_MB,[ref]$heapMb) -or $heapMb -lt 128 -or $heapMb -gt 8192)) { throw 'SP_HEAP_MB must be 128..8192.' }
$java=if($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { (Get-Command java.exe -ErrorAction Stop).Source }
$versionProcess=New-Object Diagnostics.Process
$versionProcess.StartInfo.FileName=$java
$versionProcess.StartInfo.Arguments='-XshowSettings:properties -version'
$versionProcess.StartInfo.UseShellExecute=$false
$versionProcess.StartInfo.CreateNoWindow=$true
$versionProcess.StartInfo.RedirectStandardError=$true
try {
    $null=$versionProcess.Start()
    $javaInfo=$versionProcess.StandardError.ReadToEnd()
    $versionProcess.WaitForExit()
    if($versionProcess.ExitCode -ne 0 -or $javaInfo -notmatch 'java\.specification\.version\s*=\s*25(?:\s|$)') { throw 'Java 25 required; set JAVA_HOME to the Java 25 runtime.' }
} finally { $versionProcess.Dispose() }
if(-not (Test-Path -LiteralPath (Join-Path $runtimeRoot 'server.jar'))) { throw 'Missing server.jar; use package-runtime.ps1.' }
Push-Location -LiteralPath $runtimeRoot
try {
    $logDir=if($env:SP_LOG_DIR) { $env:SP_LOG_DIR } else { 'logs' }
    New-Item -ItemType Directory -Force -Path $logDir | Out-Null
    & $java '-Xms64m' "-Xmx${heapMb}m" '-XX:MaxDirectMemorySize=96m' '-XX:ReservedCodeCacheSize=96m' '-jar' 'server.jar' @ApplicationArguments
    exit $LASTEXITCODE
} finally { Pop-Location }
