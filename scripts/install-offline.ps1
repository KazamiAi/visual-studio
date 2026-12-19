$ErrorActionPreference = 'Stop'
$runtime = Join-Path $HOME '.starport-studio'
if ($env:ACG_RUNTIME_DIR) { $runtime = [IO.Path]::GetFullPath($env:ACG_RUNTIME_DIR) }
$archive = Join-Path $runtime 'vosk-model-small-cn-0.22.zip'
$target = Join-Path $runtime 'vosk-model-small-cn-0.22'
if (Test-Path -LiteralPath (Join-Path $target 'am/final.mdl')) { Write-Host $target; return }
[IO.Directory]::CreateDirectory($runtime) | Out-Null
curl.exe --fail --silent --show-error --location --continue-at - --retry 2 --max-time 600 --output $archive 'https://alphacephei.com/vosk/models/vosk-model-small-cn-0.22.zip'
if ($LASTEXITCODE -ne 0) { throw 'Download failed. Rerun to resume.' }
Expand-Archive -LiteralPath $archive -DestinationPath $runtime -Force
if (-not (Test-Path -LiteralPath (Join-Path $target 'am/final.mdl'))) { throw 'Model extraction failed.' }
Write-Host $target
