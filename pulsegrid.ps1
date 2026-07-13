param(
    [ValidateSet("start", "stop", "restart", "status", "logs")]
    [string] $Action = "start",

    [switch] $SkipBuild,
    [switch] $NoWorkers,
    [switch] $NoFrontend,
    [switch] $KillConflicts,
    [switch] $Follow
)

$ErrorActionPreference = "Stop"

$Root = $PSScriptRoot
$BackendDir = Join-Path $Root "backend"
$FrontendDir = Join-Path $Root "frontend"
$RuntimeDir = Join-Path $Root ".pulsegrid"
$PidDir = Join-Path $RuntimeDir "pids"
$LogDir = Join-Path $RuntimeDir "logs"

$Workers = @(
    @{ Id = "20000000-0000-0000-0000-000000000001"; Name = "worker-eu-a"; Region = "eu"; Cpu = "2"; MemoryMb = "2048" },
    @{ Id = "20000000-0000-0000-0000-000000000002"; Name = "worker-eu-b"; Region = "eu"; Cpu = "2"; MemoryMb = "2048" },
    @{ Id = "20000000-0000-0000-0000-000000000003"; Name = "worker-eu-c"; Region = "eu"; Cpu = "2"; MemoryMb = "2048" },
    @{ Id = "20000000-0000-0000-0000-000000000004"; Name = "worker-am-a"; Region = "am"; Cpu = "2"; MemoryMb = "2048" },
    @{ Id = "20000000-0000-0000-0000-000000000005"; Name = "worker-am-b"; Region = "am"; Cpu = "2"; MemoryMb = "2048" }
)

function Initialize-Runtime {
    New-Item -ItemType Directory -Force -Path $PidDir, $LogDir | Out-Null
}

function Refresh-Path {
    $machinePath = [Environment]::GetEnvironmentVariable("Path", "Machine")
    $userPath = [Environment]::GetEnvironmentVariable("Path", "User")
    $path = "$machinePath;$userPath"

    if ($env:JAVA_HOME) {
        $javaHomeBin = Join-Path $env:JAVA_HOME "bin"
        if (Test-Path $javaHomeBin) {
            $path = "$javaHomeBin;$path"
        }
    }

    $env:Path = $path
}

function Read-DotEnv {
    $values = @{}
    $path = Join-Path $Root ".env"

    if (-not (Test-Path -LiteralPath $path)) {
        return $values
    }

    foreach ($rawLine in Get-Content -LiteralPath $path) {
        $line = $rawLine.Trim()
        if (-not $line -or $line.StartsWith("#")) {
            continue
        }

        $separator = $line.IndexOf("=")
        if ($separator -lt 1) {
            continue
        }

        $name = $line.Substring(0, $separator).Trim()
        if ($name -notmatch '^[A-Za-z_][A-Za-z0-9_]*$') {
            continue
        }

        $value = $line.Substring($separator + 1).Trim()
        if ($value.Length -ge 2) {
            $quotedWithDouble = $value.StartsWith('"') -and $value.EndsWith('"')
            $quotedWithSingle = $value.StartsWith("'") -and $value.EndsWith("'")
            if ($quotedWithDouble -or $quotedWithSingle) {
                $value = $value.Substring(1, $value.Length - 2)
            }
        }

        $values[$name] = $value
    }

    return $values
}

function Get-ChildEnvironment {
    param(
        [hashtable] $DotEnv,
        [string[]] $Names
    )

    $values = @{}
    foreach ($name in $Names) {
        $processValue = [Environment]::GetEnvironmentVariable($name, "Process")
        if ($null -ne $processValue) {
            $values[$name] = $processValue
        } elseif ($DotEnv.ContainsKey($name)) {
            $values[$name] = $DotEnv[$name]
        }
    }

    return $values
}

function Require-Command {
    param([string] $Name)

    if (-not (Get-Command $Name -ErrorAction SilentlyContinue)) {
        throw "Required command '$Name' was not found on PATH."
    }
}

function Get-PidFile {
    param([string] $Name)
    Join-Path $PidDir "$Name.pid"
}

function Get-LogFile {
    param(
        [string] $Name,
        [string] $Stream
    )
    Join-Path $LogDir "$Name.$Stream.log"
}

function Test-PidRunning {
    param([int] $ProcessId)
    return [bool](Get-Process -Id $ProcessId -ErrorAction SilentlyContinue)
}

function Get-ProcessCommandLine {
    param([int] $ProcessId)

    $process = Get-CimInstance Win32_Process -Filter "ProcessId=$ProcessId" -ErrorAction SilentlyContinue
    if ($process) {
        return $process.CommandLine
    }

    return ""
}

function Get-ListeningProcessId {
    param([int] $Port)

    $connection = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue |
        Select-Object -First 1

    if ($connection) {
        return [int] $connection.OwningProcess
    }

    return $null
}

function Assert-PortAvailable {
    param(
        [int] $Port,
        [string] $ServiceName
    )

    $listeningProcessId = Get-ListeningProcessId $Port
    if (-not $listeningProcessId) {
        return
    }

    $recordedPid = Get-RecordedPid $ServiceName
    if ($recordedPid -and $recordedPid -eq $listeningProcessId) {
        return
    }

    $commandLine = Get-ProcessCommandLine $listeningProcessId
    $isPulseGridProcess = $commandLine -like "*$Root*"

    if ($KillConflicts -and $isPulseGridProcess) {
        Write-Host "Stopping conflicting PulseGrid process $listeningProcessId on port $Port"
        Stop-ProcessTree -RootPid $listeningProcessId
        Start-Sleep -Seconds 1
        return
    }

    throw "$ServiceName needs port $Port, but PID $listeningProcessId is already listening there. Command: $commandLine"
}

function Warn-IfJavaVersionIsUnexpected {
    $previousErrorActionPreference = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $versionOutput = (& java -version 2>&1) -join "`n"
    } finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }

    if ($versionOutput -notmatch 'version "21\.') {
        Write-Warning "PulseGrid targets Java 21, but 'java -version' is not Java 21:`n$versionOutput"
    }
}

function Get-RecordedPid {
    param([string] $Name)

    $pidFile = Get-PidFile $Name
    if (-not (Test-Path $pidFile)) {
        return $null
    }

    $raw = (Get-Content -LiteralPath $pidFile -Raw).Trim()
    if (-not $raw) {
        return $null
    }

    return [int] $raw
}

function Stop-ProcessTree {
    param([int] $RootPid)

    $children = Get-CimInstance Win32_Process |
        Where-Object { $_.ParentProcessId -eq $RootPid }

    foreach ($child in $children) {
        Stop-ProcessTree -RootPid ([int] $child.ProcessId)
    }

    if (Test-PidRunning $RootPid) {
        Stop-Process -Id $RootPid -Force -ErrorAction SilentlyContinue
    }
}

function Start-ManagedProcess {
    param(
        [string] $Name,
        [string] $Command,
        [string] $WorkingDirectory,
        [hashtable] $Environment = @{}
    )

    $existingPid = Get-RecordedPid $Name
    if ($existingPid -and (Test-PidRunning $existingPid)) {
        Write-Host "$Name is already running with PID $existingPid"
        return
    }

    $pidFile = Get-PidFile $Name
    $stdout = Get-LogFile $Name "out"
    $stderr = Get-LogFile $Name "err"

    Remove-Item -LiteralPath $pidFile -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $stdout, $stderr -ErrorAction SilentlyContinue

    $previousEnvironment = @{}
    try {
        foreach ($entry in $Environment.GetEnumerator()) {
            $previousEnvironment[$entry.Key] = [Environment]::GetEnvironmentVariable($entry.Key, "Process")
            [Environment]::SetEnvironmentVariable($entry.Key, [string] $entry.Value, "Process")
        }

        $encoded = [Convert]::ToBase64String([Text.Encoding]::Unicode.GetBytes($Command))
        $process = Start-Process `
            -FilePath "powershell.exe" `
            -ArgumentList @("-NoProfile", "-ExecutionPolicy", "Bypass", "-OutputFormat", "Text", "-EncodedCommand", $encoded) `
            -WorkingDirectory $WorkingDirectory `
            -RedirectStandardOutput $stdout `
            -RedirectStandardError $stderr `
            -WindowStyle Hidden `
            -PassThru
    } finally {
        foreach ($entry in $previousEnvironment.GetEnumerator()) {
            [Environment]::SetEnvironmentVariable($entry.Key, $entry.Value, "Process")
        }
    }

    Set-Content -LiteralPath $pidFile -Value $process.Id
    Write-Host "Started $Name with PID $($process.Id)"
}

function Stop-ManagedProcess {
    param([string] $Name)

    $recordedPid = Get-RecordedPid $Name
    $pidFile = Get-PidFile $Name

    if ($recordedPid -and (Test-PidRunning $recordedPid)) {
        Stop-ProcessTree -RootPid $recordedPid
        Write-Host "Stopped $Name"
    } else {
        Write-Host "$Name was not running"
    }

    Remove-Item -LiteralPath $pidFile -ErrorAction SilentlyContinue
}

function Wait-ForPostgres {
    Write-Host "Waiting for postgres to become healthy..."

    for ($i = 1; $i -le 60; $i++) {
        $containerId = docker compose ps -q postgres
        if ($containerId) {
            $health = docker inspect --format "{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}" $containerId
            if ($health -eq "healthy" -or $health -eq "running") {
                Write-Host "postgres is $health"
                return
            }
        }

        Start-Sleep -Seconds 2
    }

    throw "Postgres did not become healthy in time."
}

function Run-SolaceBootstrap {
    Write-Host "Provisioning Solace queues and subscriptions..."

    Push-Location $Root
    try {
        docker compose up --no-deps --force-recreate solace-init
    } finally {
        Pop-Location
    }
}

function Test-DockerDaemonAvailable {
    $previousErrorActionPreference = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        & docker info > $null 2> $null
    } finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
    return $LASTEXITCODE -eq 0
}

function Get-JarPath {
    param([string] $Module)

    $targetDir = Join-Path $BackendDir "$Module\target"
    $jar = Get-ChildItem -LiteralPath $targetDir -Filter "$Module-*.jar" |
        Where-Object { $_.Name -notlike "*.original" } |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1

    if (-not $jar) {
        throw "Could not find built jar for $Module. Run start without -SkipBuild first."
    }

    return $jar.FullName
}

function Build-Backend {
    if ($SkipBuild) {
        Write-Host "Skipping backend build"
        return
    }

    Write-Host "Building backend..."
    Push-Location $BackendDir
    try {
        mvn -q -DskipTests package
    } finally {
        Pop-Location
    }
}

function Install-FrontendDependencies {
    if ($NoFrontend) {
        return
    }

    $nodeModules = Join-Path $FrontendDir "node_modules"
    if (Test-Path $nodeModules) {
        return
    }

    Write-Host "Installing frontend dependencies..."
    Push-Location $FrontendDir
    try {
        npm install
    } finally {
        Pop-Location
    }
}

function Start-Stack {
    Initialize-Runtime
    Refresh-Path
    $dotEnv = Read-DotEnv
    Require-Command "docker"
    Require-Command "mvn"
    Require-Command "java"
    Warn-IfJavaVersionIsUnexpected
    if (-not $NoFrontend) {
        Require-Command "npm"
    }

    Assert-PortAvailable -Port 8080 -ServiceName "control-plane"
    if (-not $NoFrontend) {
        Assert-PortAvailable -Port 5173 -ServiceName "frontend"
    }

    Write-Host "Starting postgres and solace..."
    Push-Location $Root
    try {
        docker compose up -d postgres solace
        Wait-ForPostgres
        Run-SolaceBootstrap
    } finally {
        Pop-Location
    }

    Build-Backend
    Install-FrontendDependencies

    $controlPlaneJar = Get-JarPath "control-plane"
    $workerJar = Get-JarPath "worker-agent"
    $artifactRoot = Join-Path $RuntimeDir "artifacts"
    $controlPlaneEnvironment = Get-ChildEnvironment -DotEnv $dotEnv -Names @(
        "PULSEGRID_ADMISSION_MAX_TIMEOUT_SECONDS",
        "PULSEGRID_ADMISSION_MAX_RETRIES",
        "PULSEGRID_REGISTRATION_ENABLED",
        "PULSEGRID_SESSION_COOKIE_NAME",
        "PULSEGRID_SESSION_TIMEOUT",
        "PULSEGRID_COOKIE_SECURE",
        "PULSEGRID_ALLOWED_ORIGINS",
        "PULSEGRID_OAUTH_GOOGLE_ENABLED",
        "GOOGLE_CLIENT_ID",
        "GOOGLE_CLIENT_SECRET",
        "PULSEGRID_OAUTH_GITHUB_ENABLED",
        "GITHUB_CLIENT_ID",
        "GITHUB_CLIENT_SECRET",
        "PULSEGRID_OAUTH_REDIRECT_BASE_URL",
        "PULSEGRID_SCHEDULER_JOB_POLICY",
        "PULSEGRID_SCHEDULER_PRIORITY_AGING_INTERVAL_SECONDS",
        "PULSEGRID_SCHEDULER_CLUSTER_POLICY",
        "PULSEGRID_SCHEDULER_LOCAL_POLICY",
        "PULSEGRID_EXECUTION_ALLOWED_IMAGE_PATTERNS",
        "PULSEGRID_ACTUATOR_PROMETHEUS_ENABLED"
    )
    $workerEnvironment = Get-ChildEnvironment -DotEnv $dotEnv -Names @(
        "PULSEGRID_EXECUTION_ALLOWED_IMAGE_PATTERNS"
    )

    $controlPlaneCommand = @"
Remove-Item Env:DEBUG -ErrorAction SilentlyContinue
`$env:SPRING_DATASOURCE_URL = 'jdbc:postgresql://localhost:5432/pulsegrid'
`$env:SPRING_DATASOURCE_USERNAME = 'pulsegrid'
`$env:SPRING_DATASOURCE_PASSWORD = 'pulsegrid'
`$env:SOLACE_HOST = 'tcp://localhost:55555'
`$env:SOLACE_VPN = 'pulsegrid'
`$env:SOLACE_USERNAME = 'pulsegrid-control-plane'
`$env:SOLACE_PASSWORD = 'pulsegrid-control-plane'
`$env:PULSEGRID_MESSAGING_JMS_ENABLED = 'true'
`$env:PULSEGRID_OUTBOX_ENABLED = 'true'
`$env:PULSEGRID_ARTIFACTS_ROOT = '$($artifactRoot -replace "\\", "\\")'
java -jar '$controlPlaneJar'
"@

    Start-ManagedProcess -Name "control-plane" -WorkingDirectory $Root -Command $controlPlaneCommand -Environment $controlPlaneEnvironment

    if (-not $NoWorkers) {
        foreach ($worker in $Workers) {
            $workerCommand = @"
Remove-Item Env:DEBUG -ErrorAction SilentlyContinue
`$env:WORKER_ID = '$($worker.Id)'
`$env:WORKER_NAME = '$($worker.Name)'
`$env:CLUSTER_REGION = '$($worker.Region)'
`$env:WORKER_CPU = '$($worker.Cpu)'
`$env:WORKER_MEMORY_MB = '$($worker.MemoryMb)'
`$env:SOLACE_HOST = 'tcp://localhost:55555'
`$env:SOLACE_VPN = 'pulsegrid'
`$env:SOLACE_USERNAME = 'pulsegrid-worker'
`$env:SOLACE_PASSWORD = 'pulsegrid-worker'
`$env:PULSEGRID_MESSAGING_JMS_ENABLED = 'true'
`$env:PULSEGRID_WORKER_ARTIFACT_ROOT = '$($artifactRoot -replace "\\", "\\")'
java -jar '$workerJar'
"@
            Start-ManagedProcess -Name $worker.Name -WorkingDirectory $Root -Command $workerCommand -Environment $workerEnvironment
        }
    }

    if (-not $NoFrontend) {
        $frontendCommand = "npm run dev -- --host 127.0.0.1 --strictPort"
        Start-ManagedProcess -Name "frontend" -WorkingDirectory $FrontendDir -Command $frontendCommand
    }

    Write-Host ""
    Write-Host "PulseGrid is starting."
    Write-Host "Frontend:      http://localhost:5173"
    Write-Host "Control plane: http://localhost:8080"
    Write-Host "Solace UI:     http://localhost:8081"
    Write-Host "Logs:          $LogDir"
}

function Stop-Stack {
    Initialize-Runtime

    Stop-ManagedProcess -Name "frontend"

    foreach ($worker in $Workers) {
        Stop-ManagedProcess -Name $worker.Name
    }

    Stop-ManagedProcess -Name "control-plane"

    Write-Host "Stopping postgres and solace..."
    if (-not (Test-DockerDaemonAvailable)) {
        Write-Warning "Docker daemon is not reachable, so postgres and solace containers could not be stopped."
        return
    }

    Push-Location $Root
    try {
        docker compose stop postgres solace
    } finally {
        Pop-Location
    }
}

function Show-Status {
    Initialize-Runtime

    $names = @("control-plane", "frontend") + ($Workers | ForEach-Object { $_.Name })
    foreach ($name in $names) {
        $recordedPid = Get-RecordedPid $name
        if ($recordedPid -and (Test-PidRunning $recordedPid)) {
            Write-Host ("{0,-16} running  PID {1}" -f $name, $recordedPid)
        } else {
            Write-Host ("{0,-16} stopped" -f $name)
        }
    }

    Write-Host ""
    if (-not (Test-DockerDaemonAvailable)) {
        Write-Warning "Docker daemon is not reachable, so container status is unavailable."
        return
    }

    Push-Location $Root
    try {
        docker compose ps postgres solace
    } finally {
        Pop-Location
    }
}

function Show-Logs {
    Initialize-Runtime

    $logFiles = @(
        Get-LogFile "control-plane" "out",
        Get-LogFile "control-plane" "err",
        Get-LogFile "frontend" "out",
        Get-LogFile "frontend" "err"
    )

    if ($Follow) {
        Get-Content -LiteralPath $logFiles -Wait -Tail 80 -ErrorAction SilentlyContinue
    } else {
        foreach ($file in $logFiles) {
            if (Test-Path $file) {
                Write-Host ""
                Write-Host "== $file =="
                Get-Content -LiteralPath $file -Tail 80
            }
        }
    }
}

switch ($Action) {
    "start" {
        Start-Stack
    }
    "stop" {
        Stop-Stack
    }
    "restart" {
        Stop-Stack
        Start-Stack
    }
    "status" {
        Show-Status
    }
    "logs" {
        Show-Logs
    }
}
