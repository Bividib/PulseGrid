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
$OperationLog = $null
$TranscriptStarted = $false
$StartedThisRun = [System.Collections.Generic.List[string]]::new()
$ContainersStartedThisRun = $false

$TopologyPath = if ($env:PULSEGRID_LOCAL_TOPOLOGY_PATH) {
    [IO.Path]::GetFullPath((Join-Path $Root $env:PULSEGRID_LOCAL_TOPOLOGY_PATH))
} else {
    Join-Path $Root "config\local-topology.json"
}

function Read-LocalWorkers {
    if (-not (Test-Path -LiteralPath $TopologyPath)) {
        throw "Local topology configuration was not found at '$TopologyPath'."
    }
    $topology = Get-Content -LiteralPath $TopologyPath -Raw | ConvertFrom-Json
    $regions = @{}
    foreach ($cluster in $topology.clusters) { $regions[[string]$cluster.id] = [string]$cluster.region }
    return @($topology.workers | Where-Object { $_.active } | ForEach-Object {
        @{
            Id = [string]$_.id
            Name = [string]$_.name
            Region = $regions[[string]$_.clusterId]
            Cpu = [string]$_.cpu
            MemoryMb = [string]$_.memoryMb
            VramMb = [string]$_.vramMb
        }
    })
}

$Workers = Read-LocalWorkers

function Initialize-Runtime {
    New-Item -ItemType Directory -Force -Path $PidDir, $LogDir | Out-Null
}

function Start-OperationLog {
    Initialize-Runtime
    $script:OperationLog = Join-Path $LogDir ("pulsegrid-{0}-{1}.log" -f $Action, (Get-Date -Format "yyyyMMdd-HHmmss"))
    try {
        Start-Transcript -LiteralPath $script:OperationLog -Force | Out-Null
        $script:TranscriptStarted = $true
    } catch {
        # Transcript failure must not hide the original operation, but it must be visible.
        Write-Warning "Could not start transcript at '$script:OperationLog': $($_.Exception.Message)"
    }
    Write-Host "PulseGrid $Action started at $(Get-Date -Format o)"
    Write-Host "PowerShell: $($PSVersionTable.PSVersion) ($($PSVersionTable.PSEdition)); Windows: $([Environment]::OSVersion.VersionString)"
    Write-Host "Operation log: $script:OperationLog"
}

function Stop-OperationLog {
    if ($script:TranscriptStarted) {
        try { Stop-Transcript | Out-Null } catch { }
        $script:TranscriptStarted = $false
    }
}

function Invoke-NativeCommand {
    param(
        [Parameter(Mandatory)][string] $Description,
        [Parameter(Mandatory)][scriptblock] $Command
    )

    Write-Host "-- $Description"
    & $Command
    $exitCode = $LASTEXITCODE
    if ($null -ne $exitCode -and $exitCode -ne 0) {
        throw "$Description failed with exit code $exitCode."
    }
}

function Refresh-Path {
    $machinePath = [Environment]::GetEnvironmentVariable("Path", "Machine")
    $userPath = [Environment]::GetEnvironmentVariable("Path", "User")
    # Keep paths injected by the current terminal/IDE as well as persisted paths.
    $parts = @($env:Path, $machinePath, $userPath) |
        Where-Object { $_ } |
        ForEach-Object { $_ -split ";" } |
        Where-Object { $_ } |
        Select-Object -Unique
    $path = $parts -join ";"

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

function Test-RequiredCommands {
    $required = @("docker", "mvn", "java")
    if (-not $NoFrontend) { $required += "npm" }

    $missing = @()
    foreach ($name in $required) {
        $command = Get-Command $name -ErrorAction SilentlyContinue
        if ($command) {
            Write-Host ("Found {0,-8} {1}" -f $name, $command.Source)
        } else {
            $missing += $name
        }
    }
    if ($missing.Count) {
        throw "Missing required installation(s): $($missing -join ', '). Install them and ensure their executable directories are on PATH."
    }
}

function Assert-RequiredDirectories {
    foreach ($path in @($BackendDir, $FrontendDir)) {
        if ($path -eq $FrontendDir -and $NoFrontend) { continue }
        if (-not (Test-Path -LiteralPath $path -PathType Container)) {
            throw "Required directory does not exist: $path"
        }
    }
}

function Assert-CleanStartState {
    $names = @("control-plane", "frontend") + ($Workers | ForEach-Object { $_.Name })
    $running = @()
    foreach ($name in $names) {
        $recordedPid = Get-RecordedPid $name
        if ($recordedPid -and (Test-PidRunning $recordedPid) -and
                (Test-RecordedProcessIdentity -Name $name -ProcessId $recordedPid)) {
            $running += "$name (PID $recordedPid)"
        }
    }
    if ($running.Count) {
        throw "PulseGrid already has managed processes running: $($running -join ', '). Use './pulsegrid.ps1 restart' or stop it first."
    }

    $containerIds = docker compose ps -q postgres solace
    if ($LASTEXITCODE -ne 0) { throw "Could not inspect existing Docker Compose services (exit code $LASTEXITCODE)." }
    if ($containerIds) {
        throw "PulseGrid containers are already running. Use './pulsegrid.ps1 restart' or stop them first."
    }
}

function Get-PidFile {
    param([string] $Name)
    Join-Path $PidDir "$Name.pid"
}

function Get-PidStartFile {
    param([string] $Name)
    Join-Path $PidDir "$Name.pid.started"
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
    if ($recordedPid -and $recordedPid -eq $listeningProcessId -and
            (Test-RecordedProcessIdentity -Name $ServiceName -ProcessId $recordedPid)) {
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

function Test-RecordedProcessIdentity {
    param(
        [string] $Name,
        [int] $ProcessId
    )

    $startedFile = Get-PidStartFile $Name
    if (-not (Test-Path -LiteralPath $startedFile)) { return $false }
    $process = Get-Process -Id $ProcessId -ErrorAction SilentlyContinue
    if (-not $process) { return $false }
    try {
        $expected = [DateTimeOffset]::Parse((Get-Content -LiteralPath $startedFile -Raw).Trim())
        $actual = [DateTimeOffset]$process.StartTime.ToUniversalTime()
        return $actual -eq $expected
    } catch {
        return $false
    }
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
    if ($existingPid -and (Test-PidRunning $existingPid) -and
            (Test-RecordedProcessIdentity -Name $Name -ProcessId $existingPid)) {
        Write-Host "$Name is already running with PID $existingPid"
        return
    }

    $pidFile = Get-PidFile $Name
    $pidStartFile = Get-PidStartFile $Name
    $stdout = Get-LogFile $Name "out"
    $stderr = Get-LogFile $Name "err"

    Remove-Item -LiteralPath $pidFile -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $pidStartFile -ErrorAction SilentlyContinue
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
    Set-Content -LiteralPath $pidStartFile -Value $process.StartTime.ToUniversalTime().ToString("o")
    $script:StartedThisRun.Add($Name)
    Write-Host "Started $Name with PID $($process.Id)"
}

function Wait-ForManagedProcess {
    param(
        [Parameter(Mandatory)][string] $Name,
        [int] $TimeoutSeconds = 15
    )

    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    do {
        $processId = Get-RecordedPid $Name
        if (-not $processId -or -not (Test-PidRunning $processId) -or
                -not (Test-RecordedProcessIdentity -Name $Name -ProcessId $processId)) {
            $stderr = Get-LogFile $Name "err"
            $details = if (Test-Path -LiteralPath $stderr) { (Get-Content -LiteralPath $stderr -Tail 40) -join [Environment]::NewLine } else { "No stderr log was produced." }
            throw "$Name exited during startup.`n$details"
        }
        Start-Sleep -Milliseconds 500
    } while ((Get-Date) -lt $deadline)

    Write-Host "$Name remained running through its startup check."
}

function Assert-AllStartedProcessesRunning {
    foreach ($name in $script:StartedThisRun) {
        $processId = Get-RecordedPid $name
        if (-not $processId -or -not (Test-PidRunning $processId) -or
                -not (Test-RecordedProcessIdentity -Name $name -ProcessId $processId)) {
            $stderr = Get-LogFile $name "err"
            $details = if (Test-Path -LiteralPath $stderr) { (Get-Content -LiteralPath $stderr -Tail 40) -join [Environment]::NewLine } else { "No stderr log was produced." }
            throw "$name did not survive the complete startup sequence.`n$details"
        }
    }
    Write-Host "Verified all $($script:StartedThisRun.Count) managed processes are running."
}

function Wait-ForPort {
    param(
        [Parameter(Mandatory)][int] $Port,
        [Parameter(Mandatory)][string] $ServiceName,
        [int] $TimeoutSeconds = 90
    )

    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    do {
        if (Get-ListeningProcessId $Port) {
            Write-Host "$ServiceName is listening on port $Port"
            return
        }
        Start-Sleep -Seconds 1
    } while ((Get-Date) -lt $deadline)
    throw "$ServiceName did not begin listening on port $Port within $TimeoutSeconds seconds."
}

function Stop-ManagedProcess {
    param([string] $Name)

    $recordedPid = Get-RecordedPid $Name
    $pidFile = Get-PidFile $Name
    $pidStartFile = Get-PidStartFile $Name

    if ($recordedPid -and (Test-PidRunning $recordedPid) -and
            (Test-RecordedProcessIdentity -Name $Name -ProcessId $recordedPid)) {
        Stop-ProcessTree -RootPid $recordedPid
        Write-Host "Stopped $Name"
    } elseif ($recordedPid -and (Test-PidRunning $recordedPid)) {
        Write-Warning "Ignored stale PID record for $Name because PID $recordedPid belongs to a different process instance."
    } else {
        Write-Host "$Name was not running"
    }

    Remove-Item -LiteralPath $pidFile -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $pidStartFile -ErrorAction SilentlyContinue
}

function Wait-ForPostgres {
    Write-Host "Waiting for postgres to become healthy..."

    for ($i = 1; $i -le 60; $i++) {
        $containerId = docker compose ps -q postgres
        if ($LASTEXITCODE -ne 0) { throw "docker compose could not query postgres (exit code $LASTEXITCODE)." }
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
        Invoke-NativeCommand "Provision Solace" { docker compose up --no-deps --force-recreate solace-init }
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

function Assert-DockerReady {
    if (-not (Test-DockerDaemonAvailable)) {
        throw "Docker is installed but its daemon is not reachable. Start Docker Desktop and wait until it reports that the engine is running."
    }
    Invoke-NativeCommand "Validate Docker Compose" { docker compose version }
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
        Invoke-NativeCommand "Build backend with Maven" { mvn -q -DskipTests package }
    } finally {
        Pop-Location
    }
}

function Install-FrontendDependencies {
    if ($NoFrontend) {
        return
    }

    # node_modules can exist while still being stale or incomplete after a pull.
    # npm install is idempotent and reconciles it with package.json/package-lock.json.
    Write-Host "Verifying and installing frontend dependencies..."
    Push-Location $FrontendDir
    try {
        Invoke-NativeCommand "Synchronize frontend dependencies" { npm install --no-audit --no-fund }
    } finally {
        Pop-Location
    }
}

function Start-Stack {
    Initialize-Runtime
    Refresh-Path
    $dotEnv = Read-DotEnv
    Assert-RequiredDirectories
    Test-RequiredCommands
    Assert-DockerReady
    Assert-CleanStartState
    Warn-IfJavaVersionIsUnexpected

    Assert-PortAvailable -Port 8080 -ServiceName "control-plane"
    if (-not $NoFrontend) {
        Assert-PortAvailable -Port 5173 -ServiceName "frontend"
    }

    Write-Host "Starting postgres and solace..."
    Push-Location $Root
    try {
        Invoke-NativeCommand "Start postgres and Solace containers" { docker compose up -d postgres solace }
        $script:ContainersStartedThisRun = $true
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
        "PULSEGRID_ACTUATOR_PROMETHEUS_ENABLED",
        "SOLACE_ADMIN_PASSWORD"
    )
    $controlPlaneEnvironment["PULSEGRID_LOCAL_TOPOLOGY_PATH"] = $TopologyPath
    $controlPlaneEnvironment["PULSEGRID_WORKER_JAR_PATH"] = $workerJar
    $controlPlaneEnvironment["PULSEGRID_RUNTIME_DIRECTORY"] = $RuntimeDir
    $controlPlaneEnvironment["PULSEGRID_LOCAL_RUNTIME_MANAGEMENT_ENABLED"] = "true"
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
    Wait-ForPort -Port 8080 -ServiceName "control-plane" -TimeoutSeconds 120

    if (-not $NoWorkers) {
        foreach ($worker in $Workers) {
            $workerCommand = @"
Remove-Item Env:DEBUG -ErrorAction SilentlyContinue
`$env:WORKER_ID = '$($worker.Id)'
`$env:WORKER_NAME = '$($worker.Name)'
`$env:CLUSTER_REGION = '$($worker.Region)'
`$env:WORKER_CPU = '$($worker.Cpu)'
`$env:WORKER_MEMORY_MB = '$($worker.MemoryMb)'
`$env:WORKER_VRAM_MB = '$($worker.VramMb)'
`$env:SOLACE_HOST = 'tcp://localhost:55555'
`$env:SOLACE_VPN = 'pulsegrid'
`$env:SOLACE_USERNAME = 'pulsegrid-worker'
`$env:SOLACE_PASSWORD = 'pulsegrid-worker'
`$env:PULSEGRID_MESSAGING_JMS_ENABLED = 'true'
`$env:PULSEGRID_WORKER_ARTIFACT_ROOT = '$($artifactRoot -replace "\\", "\\")'
do {
    & java -jar '$workerJar'
    `$workerExitCode = `$LASTEXITCODE
} while (`$workerExitCode -eq 42)
"@
            Start-ManagedProcess -Name $worker.Name -WorkingDirectory $Root -Command $workerCommand -Environment $workerEnvironment
            Wait-ForManagedProcess -Name $worker.Name -TimeoutSeconds 5
        }
    }

    if (-not $NoFrontend) {
        $frontendCommand = "npm run dev -- --host 127.0.0.1 --strictPort"
        Start-ManagedProcess -Name "frontend" -WorkingDirectory $FrontendDir -Command $frontendCommand
        Wait-ForPort -Port 5173 -ServiceName "frontend" -TimeoutSeconds 60
    }

    Assert-AllStartedProcessesRunning

    Write-Host ""
    Write-Host "PulseGrid is starting."
    Write-Host "Frontend:      http://localhost:5173"
    Write-Host "Control plane: http://localhost:8080"
    Write-Host "Solace UI:     http://localhost:8081"
    Write-Host "Logs:          $LogDir"
}

function Undo-FailedStart {
    Write-Warning "Startup failed. Rolling back every component started by this attempt..."

    for ($i = $script:StartedThisRun.Count - 1; $i -ge 0; $i--) {
        try { Stop-ManagedProcess -Name $script:StartedThisRun[$i] } catch { Write-Warning "Rollback could not stop $($script:StartedThisRun[$i]): $($_.Exception.Message)" }
    }

    if ($script:ContainersStartedThisRun -and (Test-DockerDaemonAvailable)) {
        Push-Location $Root
        try {
            & docker compose stop postgres solace 2>&1 | ForEach-Object { Write-Host $_ }
            if ($LASTEXITCODE -ne 0) { Write-Warning "Docker rollback returned exit code $LASTEXITCODE." }
        } catch {
            Write-Warning "Container rollback failed: $($_.Exception.Message)"
        } finally {
            Pop-Location
        }
    }
    Write-Warning "Rollback finished. PulseGrid was not left partially running by this attempt."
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
        if ($recordedPid -and (Test-PidRunning $recordedPid) -and
                (Test-RecordedProcessIdentity -Name $name -ProcessId $recordedPid)) {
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

Start-OperationLog
try {
    switch ($Action) {
        "start" {
            try { Start-Stack } catch { Undo-FailedStart; throw }
        }
        "stop" {
            Stop-Stack
        }
        "restart" {
            Stop-Stack
            try { Start-Stack } catch { Undo-FailedStart; throw }
        }
        "status" {
            Show-Status
        }
        "logs" {
            Show-Logs
        }
    }
    Write-Host "PulseGrid $Action completed successfully at $(Get-Date -Format o)"
} catch {
    Write-Error ("PulseGrid {0} failed: {1}`n{2}" -f $Action, $_.Exception.Message, $_.ScriptStackTrace)
    Write-Host "Detailed log: $script:OperationLog"
    exit 1
} finally {
    Stop-OperationLog
}
