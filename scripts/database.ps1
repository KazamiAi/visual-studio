Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Set-StarportDatabase {
    if ($env:ACG_DB_URL) {
        if (-not $env:ACG_DB_USER -or -not $env:ACG_DB_PASSWORD) { throw 'Set ACG_DB_USER and ACG_DB_PASSWORD for the external database.' }
        return
    }

    $server = $env:ACG_MYSQL_EXE
    if (-not $server) {
        $found = Get-Command mysqld.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($found) { $server = $found.Source }
    }
    if (-not $server -or -not (Test-Path -LiteralPath $server -PathType Leaf)) {
        throw 'Add the MySQL 8 bin directory to PATH or set ACG_MYSQL_EXE to the absolute path of mysqld.exe.'
    }
    $server = (Resolve-Path -LiteralPath $server).Path
    $mysqlHome = Split-Path (Split-Path $server)
    $client = Join-Path (Split-Path $server) 'mysqladmin.exe'
    $runtime = Join-Path $HOME '.starport-studio'
    if ($env:ACG_RUNTIME_DIR) { $runtime = [IO.Path]::GetFullPath($env:ACG_RUNTIME_DIR) }
    $port = 33307
    if ($env:ACG_MYSQL_PORT) { $port = [int]$env:ACG_MYSQL_PORT }
    [IO.Directory]::CreateDirectory($runtime) | Out-Null

    $data = Join-Path $runtime 'mysql-data'
    $credentials = Join-Path $runtime 'database.json'
    $log = Join-Path $runtime 'mysql.log'
    $initSql = Join-Path $runtime 'mysql-bootstrap.sql'
    $ready = Join-Path $runtime 'mysql-configured'
    if (-not (Test-Path -LiteralPath $credentials)) {
        if (Test-Path -LiteralPath $data) { throw "Existing database has no saved configuration at $credentials." }
        $record = @{
            app = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
            root = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
        }
        $record | ConvertTo-Json -Compress | Set-Content -LiteralPath $credentials -Encoding ascii
    }
    $record = Get-Content -LiteralPath $credentials -Raw | ConvertFrom-Json
    $launch = @('--no-defaults', ('--basedir="{0}"' -f $mysqlHome), ('--datadir="{0}"' -f $data))
    if (-not (Test-Path -LiteralPath (Join-Path $data 'mysql') -PathType Container)) {
        [IO.Directory]::CreateDirectory($data) | Out-Null
        $init = Start-Process -FilePath $server -ArgumentList ($launch + @('--initialize-insecure', ('--log-error="{0}"' -f $log))) -WindowStyle Hidden -PassThru -Wait
        if ($init.ExitCode -ne 0) { throw "MySQL initialization failed. See $log." }
    }

    $listener = Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($listener) {
        $currentProcess = Get-CimInstance Win32_Process -Filter "ProcessId=$($listener.OwningProcess)"
        if ($currentProcess.CommandLine -notlike "*$data*") { throw "Port $port belongs to another process. Set ACG_MYSQL_PORT." }
    } else {
        $launch += @('--bind-address=127.0.0.1', "--port=$port", '--mysqlx=OFF', ('--log-error="{0}"' -f $log))
        if (-not (Test-Path -LiteralPath $ready)) {
            @(
                "CREATE DATABASE IF NOT EXISTS starport_studio CHARACTER SET utf8mb4;"
                "CREATE USER IF NOT EXISTS 'starport'@'127.0.0.1' IDENTIFIED BY '$($record.app)';"
                "GRANT ALL PRIVILEGES ON starport_studio.* TO 'starport'@'127.0.0.1';"
                "ALTER USER 'root'@'localhost' IDENTIFIED BY '$($record.root)';"
            ) | Set-Content -LiteralPath $initSql -Encoding ascii
            $launch += ('--init-file="{0}"' -f $initSql)
        }
        $process = Start-Process -FilePath $server -ArgumentList $launch -WindowStyle Hidden -PassThru
        for ($attempt = 0; $attempt -lt 60; $attempt++) {
            if ($process.HasExited) { throw "MySQL stopped at startup. See $log." }
            $previousErrorPreference = $ErrorActionPreference
            try {
                $ErrorActionPreference = 'Continue'
                & $client --no-defaults --host=127.0.0.1 --port=$port --connect-timeout=1 ping *> $null
                $reachable = $LASTEXITCODE -eq 0
            } finally { $ErrorActionPreference = $previousErrorPreference }
            if ($reachable) { break }
            Start-Sleep -Milliseconds 500
        }
        if (-not $reachable) { throw "MySQL did not become ready. See $log." }
    }
    if (-not (Test-Path -LiteralPath $ready)) { New-Item -ItemType File -Path $ready | Out-Null }
    if (Test-Path -LiteralPath $initSql) { Remove-Item -LiteralPath $initSql }
    $env:ACG_DB_URL = "jdbc:mysql://127.0.0.1:$port/starport_studio?characterEncoding=UTF-8&serverTimezone=UTC&allowPublicKeyRetrieval=true&sslMode=DISABLED"
    $env:ACG_DB_USER = 'starport'
    $env:ACG_DB_PASSWORD = $record.app
    Write-Host "MySQL ready on 127.0.0.1:$port"
}
