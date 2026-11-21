param(
    [Parameter(Mandatory=$true)][string]$TestDatabaseUrl,
    [string]$DatabaseUser='root',
    [string]$MavenCommand='',
    [string]$MavenSettings='',
    [string]$MavenRepository='',
    [switch]$Offline,
    [switch]$GoContract
)
$ErrorActionPreference='Stop'
# 集成测试清理业务表，只接受名称包含 test 的专用测试库。
if ($TestDatabaseUrl -notmatch '^jdbc:mysql://[^/]+/[^?]*test[^?]*(\?.*)?$') { throw 'Use a dedicated MySQL test database (database name must contain test).' }
$taskServerRoot=Split-Path -Parent $PSScriptRoot
if (-not $MavenCommand) { $MavenCommand=Join-Path $taskServerRoot 'mvnw.cmd' }
$taskTemp=Join-Path $taskServerRoot 'target/campus-temp'
New-Item -ItemType Directory -Force -Path $taskTemp | Out-Null
$taskNames=@('SP_TEST_DB_URL','SP_TEST_DB_USER','SP_GO_CONTRACT','TEMP','TMP')
$taskPrevious=@{}
foreach ($taskName in $taskNames) { $taskPrevious[$taskName]=[Environment]::GetEnvironmentVariable($taskName,'Process') }
Push-Location $taskServerRoot
try {
    $env:SP_TEST_DB_URL=$TestDatabaseUrl; $env:SP_TEST_DB_USER=$DatabaseUser
    $env:SP_GO_CONTRACT=$GoContract.ToString().ToLowerInvariant()
    # 密码通过现有 SP_TEST_DB_PASSWORD 环境变量传入，不写命令行或日志。
    $env:TEMP=$taskTemp; $env:TMP=$taskTemp
    $taskArgs=@('-Dit.test=CampusOperationsIT',"-DargLine=-Djava.io.tmpdir=$($taskTemp.Replace('\','/'))",'verify')
    if ($Offline) { $taskArgs=@('-o')+$taskArgs }
    if ($MavenSettings) { $taskArgs=@('-s',$MavenSettings)+$taskArgs }
    if ($MavenRepository) { $taskArgs=@("-Dmaven.repo.local=$MavenRepository")+$taskArgs }
    & $MavenCommand @taskArgs
    if ($LASTEXITCODE -ne 0) { throw "Campus verification failed (exit $LASTEXITCODE)." }
} finally {
    Pop-Location
    foreach ($taskName in $taskNames) { [Environment]::SetEnvironmentVariable($taskName,$taskPrevious[$taskName],'Process') }
}
