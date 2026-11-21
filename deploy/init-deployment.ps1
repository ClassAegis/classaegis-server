param(
    [Parameter(Mandatory=$true)][ValidatePattern('^[A-Za-z0-9_-]{1,64}$')][string]$SchoolCode,
    [Parameter(Mandatory=$true)][ValidatePattern('^[A-Za-z0-9.-]+$')][string]$ServerDns
)
$ErrorActionPreference = 'Stop'
$deployRoot = $PSScriptRoot
$secretDir = Join-Path $deployRoot 'secrets'
$backupSecretDir = Join-Path $deployRoot 'backup-secrets'
if ((Test-Path -LiteralPath $secretDir) -or (Test-Path -LiteralPath $backupSecretDir) -or (Test-Path -LiteralPath (Join-Path $deployRoot '.env'))) {
    throw 'Deployment already initialized; refusing to overwrite keys.'
}
Get-Command docker -ErrorAction Stop | Out-Null
Get-Command keytool -ErrorAction Stop | Out-Null
function New-RandomKey {
    $bytes = [byte[]]::new(32)
    [System.Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
    [Convert]::ToBase64String($bytes)
}
New-Item -ItemType Directory -Path $secretDir | Out-Null
New-Item -ItemType Directory -Path $backupSecretDir | Out-Null
[IO.File]::WriteAllText((Join-Path $backupSecretDir 'backup.key'), (New-RandomKey))
$tlsDir = Join-Path $secretDir 'tls'
New-Item -ItemType Directory -Path $tlsDir | Out-Null
foreach ($name in @('master','jwt','broker')) {
    [IO.File]::WriteAllText((Join-Path $secretDir "$name.key"), (New-RandomKey))
}
[IO.File]::WriteAllText((Join-Path $secretDir 'admin-initial.password'), (New-RandomKey))
$brokerKey = [IO.File]::ReadAllText((Join-Path $secretDir 'broker.key'))
$template = [IO.File]::ReadAllText((Join-Path $deployRoot 'emqx/sp.conf.template'))
[IO.File]::WriteAllText((Join-Path $secretDir 'emqx.conf'), $template.Replace('__BROKER_KEY__',$brokerKey).Replace('__NODE_COOKIE__',(New-RandomKey)))
$trustPassword = New-RandomKey
$envText = @"
SP_SCHOOL_CODE=$SchoolCode
SP_DB_PASSWORD=$(New-RandomKey)
MYSQL_ROOT_PASSWORD=$(New-RandomKey)
SP_EMQX_DASHBOARD_PASSWORD=$(New-RandomKey)
SP_TRUST_STORE_PASSWORD=$trustPassword
SP_CLOUD_ENABLED=false
SP_CLOUD_BASE_URL=
SP_CLOUD_ENROLLMENT_CODE=
"@
[IO.File]::WriteAllText((Join-Path $deployRoot '.env'), $envText)
$certificateScript = "openssl req -x509 -newkey rsa:3072 -nodes -keyout /certs/ca.key -out /certs/ca.crt -days 3650 -subj /CN=ClassAegis-Campus-CA && openssl req -newkey rsa:3072 -nodes -keyout /certs/server.key -out /certs/server.csr -subj /CN=$ServerDns && printf 'subjectAltName=DNS:$ServerDns,DNS:emqx,DNS:localhost,IP:127.0.0.1\nextendedKeyUsage=serverAuth\n' > /certs/ext.cnf && openssl x509 -req -in /certs/server.csr -CA /certs/ca.crt -CAkey /certs/ca.key -CAcreateserial -out /certs/server.crt -days 365 -extfile /certs/ext.cnf && chmod 644 /certs/server.key"
& docker run --rm --mount "type=bind,source=$tlsDir,target=/certs" --entrypoint sh alpine/openssl:3.3.2 -c $certificateScript
if ($LASTEXITCODE -ne 0) { throw 'Certificate generation failed; preserve keys and repair TLS files before starting.' }
Move-Item -LiteralPath (Join-Path $tlsDir 'ca.key') -Destination (Join-Path $secretDir 'ca.key')
& keytool -importcert -noprompt -alias campus-ca -file (Join-Path $tlsDir 'ca.crt') -keystore (Join-Path $secretDir 'mqtt-trust.p12') -storetype PKCS12 -storepass $trustPassword
if ($LASTEXITCODE -ne 0) { throw 'Trust store generation failed.' }
if ([OperatingSystem]::IsWindows()) {
    $deployIdentity = [Security.Principal.WindowsIdentity]::GetCurrent().Name
    & icacls $secretDir /inheritance:r /grant:r "${deployIdentity}:(OI)(CI)F" 'SYSTEM:(OI)(CI)F' | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Failed to restrict secret directory ACL.' }
    & icacls $backupSecretDir /inheritance:r /grant:r "${deployIdentity}:(OI)(CI)F" 'SYSTEM:(OI)(CI)F' | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Failed to restrict backup key directory ACL.' }
} else {
    & chmod 700 $secretDir
    if ($LASTEXITCODE -ne 0) { throw 'Failed to restrict secret directory permissions.' }
    & chmod 700 $backupSecretDir
    & chmod 444 (Join-Path $backupSecretDir 'backup.key')
    if ($LASTEXITCODE -ne 0) { throw 'Failed to restrict backup key permissions.' }
}
Write-Output "Initialized deployment for $SchoolCode. Restrict secrets/.env access to the deployment account and back up keys separately."
