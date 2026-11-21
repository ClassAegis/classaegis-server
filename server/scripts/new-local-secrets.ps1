param([string]$OutputDirectory = (Join-Path $PSScriptRoot '../secrets'))
$ErrorActionPreference = 'Stop'
$target = [IO.Path]::GetFullPath($OutputDirectory)
if (Test-Path -LiteralPath $target) { throw 'Refusing to overwrite existing secrets.' }
New-Item -ItemType Directory -Path $target | Out-Null
foreach ($name in @('master.key','jwt.key','broker.key','backup.key','admin-initial.password')) {
    $key = [byte[]]::new(32)
    [Security.Cryptography.RandomNumberGenerator]::Fill($key)
    [IO.File]::WriteAllText((Join-Path $target $name),[Convert]::ToBase64String($key))
}
if ([OperatingSystem]::IsWindows()) {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent().Name
    & icacls $target /inheritance:r /grant:r "${identity}:(OI)(CI)F" 'SYSTEM:(OI)(CI)F' | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Secret directory ACL failed.' }
} else {
    & chmod 700 $target
    if ($LASTEXITCODE -ne 0) { throw 'Secret directory permissions failed.' }
}
Write-Output "Generated keys in $target; no secret values were printed."
