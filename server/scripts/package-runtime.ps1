param(
    [string]$Jar = (Join-Path $PSScriptRoot '../target/classaegis-server-0.1.0-SNAPSHOT.jar'),
    [string]$OutputDirectory = (Join-Path $PSScriptRoot '../target/runtime'),
    [ValidateSet('Native','Compose')][string]$Layout = 'Native'
)
$ErrorActionPreference='Stop'
$serverRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$outputRoot=[IO.Path]::GetFullPath($OutputDirectory)
if((Test-Path -LiteralPath $outputRoot) -or (Test-Path -LiteralPath "$outputRoot.zip")) { throw 'Output directory or ZIP already exists; use a new path to preserve previous artifacts.' }
if(-not (Test-Path -LiteralPath $Jar -PathType Leaf)) { throw 'Build the JAR with Maven Wrapper before packaging.' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive=[IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Jar).Path)
try {
    $required=@('BOOT-INF/classes/static/index.html','BOOT-INF/classes/db/migration/V16__automation.sql')
    foreach($entry in $required) {
        if($null -eq $archive.GetEntry($entry)) { throw "Deployment JAR is missing $entry. Build web and run Maven package first." }
    }
    if(-not ($archive.Entries | Where-Object FullName -Match '^BOOT-INF/classes/static/assets/index-[^/]+\.js$')) {
        throw 'Deployment JAR is missing the compiled console bundle.'
    }
} finally { $archive.Dispose() }
$template=[IO.Path]::GetFullPath((Join-Path $serverRoot '../deploy'))
$sources=if($Layout -eq 'Native') {
    $template=Join-Path $template 'native'
    @('bin/init.sh','bin/run.sh','bin/init.ps1','bin/run.ps1','config/server.env.example','systemd/classaegis-sp.service','README.md')
} else {
    @('docker-compose.yml','Dockerfile','.dockerignore','Caddyfile','install.sh','init-deployment.sh','emqx/sp.conf.template')
}
New-Item -ItemType Directory -Path $outputRoot | Out-Null
# Explicit source list: a locally initialized template must never leak secrets or server.env.
foreach($relative in $sources) {
    $destination=Join-Path $outputRoot $relative
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $destination) | Out-Null
    Copy-Item -LiteralPath (Join-Path $template $relative) -Destination $destination
}
Copy-Item -LiteralPath $Jar -Destination (Join-Path $outputRoot 'server.jar')
New-Item -ItemType Directory -Path (Join-Path $outputRoot 'docs') | Out-Null
Copy-Item -LiteralPath (Join-Path $serverRoot 'docs/platform-deployment.md') -Destination (Join-Path $outputRoot 'docs')
if($Layout -eq 'Compose') {
    Copy-Item -LiteralPath (Join-Path $template 'README-compose.md') -Destination (Join-Path $outputRoot 'README.md')
}
# Ensure Linux scripts retain LF even when packaged from a Windows checkout.
foreach($file in Get-ChildItem -LiteralPath $outputRoot -Recurse -File | Where-Object { $_.Extension -in @('.sh','.service') }) {
    [IO.File]::WriteAllText($file.FullName,[IO.File]::ReadAllText($file.FullName).Replace("`r`n","`n"),[Text.UTF8Encoding]::new($false))
}
$manifest=@()
foreach($file in Get-ChildItem -LiteralPath $outputRoot -Recurse -File | Sort-Object FullName) {
    $relative=$file.FullName.Substring($outputRoot.Length+1).Replace('\','/')
    $manifest+="$( (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant() )  $relative"
}
[IO.File]::WriteAllText((Join-Path $outputRoot 'SHA256SUMS'),(($manifest -join "`n")+"`n"),[Text.UTF8Encoding]::new($false))
[IO.Compression.ZipFile]::CreateFromDirectory($outputRoot,"$outputRoot.zip",[IO.Compression.CompressionLevel]::Optimal,$false)
Write-Output "Generated runtime directory $outputRoot and $outputRoot.zip with SHA256SUMS; no deployment secrets included."
