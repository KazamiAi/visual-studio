param([string]$Runtime = $env:ACG_RUNTIME_DIR)

if (-not $Runtime) { $Runtime = Join-Path $HOME '.starport-studio' }
$Runtime = [IO.Path]::GetFullPath($Runtime)

$ErrorActionPreference = 'Stop'

function Save-StarportFile([string]$Uri, [string]$Target) {
    if (Test-Path -LiteralPath $Target -PathType Leaf) { return }
    [IO.Directory]::CreateDirectory((Split-Path -Parent $Target)) | Out-Null
    $partial = $Target + '.download'
    try {
        curl.exe -fLsS --retry 2 --connect-timeout 15 --max-time 180 -o $partial $Uri
        if ($LASTEXITCODE -ne 0) { throw "Could not download $Uri" }
        Move-Item -LiteralPath $partial -Destination $Target
    } finally {
        if (Test-Path -LiteralPath $partial) { Remove-Item -LiteralPath $partial }
    }
}

$speech = Join-Path $Runtime 'speech'
[IO.Directory]::CreateDirectory($speech) | Out-Null
npm.cmd install --prefix $speech --save-exact sherpa-onnx-node@1.12.30 @ffmpeg-installer/win32-x64@4.1.0 --no-audit --no-fund
if ($LASTEXITCODE -ne 0) { throw 'Could not install the speech runtime.' }

$modelSource = 'https://hf-mirror.com/csukuangfj/sherpa-onnx-vits-zh-ll/resolve/7ddf37bcacf05ed56afee360d96835be633a5265/'
$model = Join-Path $speech 'model'
foreach ($file in 'model.onnx','tokens.txt','lexicon.txt','number.fst','date.fst','phone.fst','README.md') {
    Save-StarportFile ($modelSource + $file) (Join-Path $model $file)
}

$cubism = Join-Path $Runtime 'cubism'
Save-StarportFile 'https://cubism.live2d.com/sdk-web/core/05/live2dcubismcore.min.js' (Join-Path $cubism 'live2dcubismcore-05.min.js')
$demo = Join-Path $cubism 'demo'
$demoSource = 'https://gcore.jsdelivr.net/gh/Live2D/CubismWebSamples@b1de66b0b1f1cb881d95fb6158622aeb6a2827bd/Samples/Resources/Haru/'
$manifest = Join-Path $demo 'Haru.model3.json'
$ready = Join-Path $demo 'Haru.ready'
if (-not (Test-Path -LiteralPath $ready -PathType Leaf)) {
    Save-StarportFile ($demoSource + 'Haru.model3.json') $manifest
    $desc = Get-Content -LiteralPath $manifest -Encoding UTF8 -Raw | ConvertFrom-Json
    $refs = $desc.FileReferences
    $files = @($refs.Moc,$refs.Physics,$refs.Pose,$refs.DisplayInfo) + $refs.Textures + @($refs.Expressions | ForEach-Object File)
    foreach ($file in ($files | Where-Object { $_ } | Sort-Object -Unique)) {
        Save-StarportFile ($demoSource + $file) (Join-Path $demo $file)
    }
    $refs.PSObject.Properties.Remove('Motions')
    $refs.PSObject.Properties.Remove('UserData')
    [IO.File]::WriteAllText($manifest, ($desc | ConvertTo-Json -Depth 20))
    [IO.File]::WriteAllText($ready, 'Haru - Live2D Inc.')
}

Write-Host "Design runtime: $Runtime"
