param([string]$RuntimeDirectory)
$ErrorActionPreference='Stop'
if([string]::IsNullOrEmpty($RuntimeDirectory)) { $RuntimeDirectory=Join-Path $PSScriptRoot '..' }
$runtimeRoot=[IO.Path]::GetFullPath($RuntimeDirectory)
$secretDir=Join-Path $runtimeRoot 'secrets'
$configFile=Join-Path $runtimeRoot 'config/server.env'
if((Test-Path -LiteralPath $secretDir) -or (Test-Path -LiteralPath $configFile)) { throw 'Already initialized; refusing to replace keys or config.' }
New-Item -ItemType Directory -Path $secretDir | Out-Null
# Windows PowerShell 5.1 and PowerShell 7 share this RNG API.
$rng=[Security.Cryptography.RandomNumberGenerator]::Create()
try {
    foreach($name in @('master.key','jwt.key','broker.key','backup.key','admin-initial.password')) {
        $bytes=New-Object byte[] 32
        $rng.GetBytes($bytes)
        [IO.File]::WriteAllText((Join-Path $secretDir $name),[Convert]::ToBase64String($bytes))
    }
} finally { $rng.Dispose() }
Copy-Item -LiteralPath (Join-Path $runtimeRoot 'config/server.env.example') -Destination $configFile
$identity=[Security.Principal.WindowsIdentity]::GetCurrent().Name
& icacls $secretDir /inheritance:r /grant:r "${identity}:(OI)(CI)F" 'SYSTEM:(OI)(CI)F' | Out-Null
if($LASTEXITCODE -ne 0) { throw 'Secret ACL failed; restrict access before starting.' }
& icacls $configFile /inheritance:r /grant:r "${identity}:F" 'SYSTEM:F' | Out-Null
if($LASTEXITCODE -ne 0) { throw 'Config ACL failed; restrict access before starting.' }
New-Item -ItemType Directory -Force -Path (Join-Path $runtimeRoot 'logs') | Out-Null
$backupDirectory=Join-Path $runtimeRoot 'data/backups'
New-Item -ItemType Directory -Force -Path $backupDirectory | Out-Null
& icacls $backupDirectory /inheritance:r /grant:r "${identity}:(OI)(CI)F" 'SYSTEM:(OI)(CI)F' | Out-Null
if($LASTEXITCODE -ne 0) { throw 'Backup directory ACL failed.' }
Write-Output 'Generated independent keys and config. Set DB credentials and provision MQTT TLS before starting.'
