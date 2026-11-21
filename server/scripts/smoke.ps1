param(
    [string]$BaseUrl = 'https://localhost',
    [string]$Username = 'admin',
    [Parameter(Mandatory=$true)][string]$PasswordFile,
    [string]$Sn = 'SP-SMOKE-001'
)
$ErrorActionPreference = 'Stop'
$password = [IO.File]::ReadAllText([IO.Path]::GetFullPath($PasswordFile)).Trim()
$login = Invoke-RestMethod "$BaseUrl/api/v1/auth/login" -Method Post -ContentType 'application/json' -Body (@{username=$Username;password=$password} | ConvertTo-Json -Compress)
$headers = @{ Authorization="Bearer $($login.accessToken)" }
$code = Invoke-RestMethod "$BaseUrl/api/v1/admin/activation-codes" -Method Post -Headers $headers -ContentType 'application/json' -Body '{"validMinutes":10}'
$list = Invoke-RestMethod "$BaseUrl/api/v1/devices" -Headers $headers
$schoolCode = Read-Host 'School code configured on this SP'
$activation = @{schoolCode=$schoolCode;sn=$Sn;activationCode=$code.activationCode;protocolVersion='0.1';agentVersion='0.1.0'} | ConvertTo-Json -Compress
$device = Invoke-RestMethod "$BaseUrl/api/v1/devices/activate" -Method Post -ContentType 'application/json' -Body $activation
$list = Invoke-RestMethod "$BaseUrl/api/v1/devices" -Headers $headers
$id = ($list | Where-Object sn -EQ $Sn).id
if (-not $id) { throw 'Activated device missing from list.' }
$body = @{deviceIds=@($id);type='DEVICE_INFO';payload=@{};expiresAt=[DateTimeOffset]::UtcNow.AddMinutes(10).ToUnixTimeMilliseconds()} | ConvertTo-Json -Depth 8 -Compress
$task = Invoke-RestMethod "$BaseUrl/api/v1/commands" -Method Post -Headers $headers -ContentType 'application/json' -Body $body
$pending = Invoke-RestMethod "$BaseUrl/api/v1/devices/$Sn/pending-commands?afterSeq=0&limit=100" -Headers @{Authorization="Bearer $($device.mqttToken)"}
if ($pending.commands.Count -ne 1) { throw 'Expected one pending command.' }
$state = Invoke-RestMethod "$BaseUrl/api/v1/admin/cloud/status" -Headers $headers
Write-Output "API smoke passed; task=$($task.taskId), pending=$($pending.commands.Count), cloudEnabled=$($state.enabled). This does not verify device execution."
