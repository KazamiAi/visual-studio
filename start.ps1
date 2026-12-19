param(
    [ValidateSet('app', 'backend', 'database')][string]$Mode = 'app',
    [switch]$Dev,
    [switch]$NoBuild
)

$ErrorActionPreference = 'Stop'
$projectDir = $PSScriptRoot
if ($env:ACG_RUNTIME_DIR) { $env:ACG_RUNTIME_DIR = [IO.Path]::GetFullPath($env:ACG_RUNTIME_DIR) }
else { $env:ACG_RUNTIME_DIR = Join-Path $HOME '.starport-studio' }
. (Join-Path $projectDir 'scripts/database.ps1')
Set-StarportDatabase
if ($Mode -eq 'database') { return }
$apiPort = if ($env:ACG_BACKEND_PORT) { [int]$env:ACG_BACKEND_PORT } else { 8088 }

$localDir = Join-Path $projectDir '.local'
[IO.Directory]::CreateDirectory($localDir) | Out-Null
if (-not $env:ACG_ASSET_DIR) { $env:ACG_ASSET_DIR = Join-Path $localDir 'assets' }
$backend = Join-Path $projectDir 'backend'
$frontend = Join-Path $projectDir 'frontend'
$jar = Join-Path $backend 'target/starport-studio-1.0.0.jar'

if ($Mode -eq 'app') {
    Push-Location $frontend
    try {
        if (-not (Test-Path -LiteralPath 'node_modules/vue')) {
            npm.cmd ci --no-audit --no-fund
            if ($LASTEXITCODE -ne 0) { throw 'Frontend dependency installation failed.' }
        }
        if (-not $Dev -and -not $NoBuild) {
            npm.cmd run build
            if ($LASTEXITCODE -ne 0) { throw 'Frontend build failed.' }
        }
    } finally { Pop-Location }
}

if ($Dev -or $Mode -eq 'backend') {
    Push-Location $backend
    try {
        Write-Host "API: http://127.0.0.1:$apiPort"
        if ($Dev) { Write-Host 'In a separate terminal: cd frontend; npm.cmd run dev' }
        mvn -B spring-boot:run
        if ($LASTEXITCODE -ne 0) { throw 'Backend start failed.' }
    } finally { Pop-Location }
    return
}

Push-Location $backend
try {
    if (-not $NoBuild) {
        mvn -B -q package
        if ($LASTEXITCODE -ne 0) { throw 'Backend build failed.' }
    }
    if (-not (Test-Path -LiteralPath $jar)) { throw 'Backend JAR missing. Run without -NoBuild.' }
    $runtimeJar = Join-Path $localDir "starport-run-$apiPort.jar"
    Copy-Item -LiteralPath $jar -Destination $runtimeJar -Force
    $frontAssets = (Resolve-Path -LiteralPath (Join-Path $frontend 'dist')).Path
    $env:SPRING_WEB_RESOURCES_STATIC_LOCATIONS = ([uri]($frontAssets + [IO.Path]::DirectorySeparatorChar)).AbsoluteUri
    Write-Host "Open http://127.0.0.1:$apiPort"
    java -jar $runtimeJar
    if ($LASTEXITCODE -ne 0) { throw 'Backend start failed.' }
} finally { Pop-Location }
