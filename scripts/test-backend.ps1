param([string]$MavenCommand = '')
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$projectRoot = Split-Path $PSScriptRoot -Parent
Push-Location $projectRoot
$testVariables = @('TIXORA_TEST_DB_URL', 'TIXORA_TEST_DB_USER', 'TIXORA_TEST_DB_PASSWORD',
    'TIXORA_TEST_REDIS_PORT', 'TIXORA_TEST_REDIS_CONTAINER', 'TIXORA_TEST_RABBIT_PORT',
    'TIXORA_TEST_RABBIT_CONTAINER', 'TIXORA_TEST_RABBIT_PASSWORD', 'RABBITMQ_DEFAULT_PASS')
$previous = @{}
foreach ($key in $testVariables) { $previous[$key] = [Environment]::GetEnvironmentVariable($key, 'Process') }
$startedContainers = @()
$startedContainerIds = @{}
$runId = $null
$mavenExit = $null

function Get-FreeLoopbackPort {
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
    $listener.Start()
    try { return $listener.LocalEndpoint.Port } finally { $listener.Stop() }
}

function Get-TestPort($container, $internalPort) {
    $published = @(docker port $container $internalPort)
    if ($LASTEXITCODE -ne 0 -or $published.Count -ne 1 -or $published[0] -notmatch '^127\.0\.0\.1:(\d+)$') {
        throw "Expected one loopback binding for $container."
    }
    return $matches[1]
}

function Remove-OwnedTestResources {
    $cleanupFailures = @()
    for ($index = $startedContainers.Count - 1; $index -ge 0; $index--) {
        $container = $startedContainers[$index]
        $containerId = docker inspect --format '{{.Id}}' $container 2>$null
        if ($LASTEXITCODE -ne 0 -or !$containerId) {
            Write-Warning "Test cleanup could not inspect owned container $container."
            $cleanupFailures += $container
            continue
        }
        if ($containerId -ne $startedContainerIds[$container]) {
            Write-Warning "Container identity changed. Preserving $container."
            $cleanupFailures += $container
            continue
        }
        docker rm -f $containerId 2>$null | Out-Null
        if ($LASTEXITCODE -ne 0) {
            Write-Warning "Test container cleanup failed for $containerId."
            $cleanupFailures += $containerId
        }
    }
    return ,@($cleanupFailures)
}
try {
    docker info --format '{{.ServerVersion}}'
    if ($LASTEXITCODE -ne 0) { throw 'Docker Engine is unavailable. Start Docker Desktop and retry.' }
    $binding = @(docker compose port postgres 5432)
    if ($LASTEXITCODE -ne 0 -or $binding.Count -ne 1 -or $binding[0] -notmatch '^127\.0\.0\.1:(\d+)$') {
        throw 'Expected one loopback PostgreSQL binding. Start the root Compose infrastructure first.'
    }
    $testPort = $matches[1]
    $testDatabase = 'tixora_test_' + [Guid]::NewGuid().ToString('N')
    $testPassword = [Guid]::NewGuid().ToString('N') + [Guid]::NewGuid().ToString('N')
    # Generated identifiers and passwords contain only ASCII letters, digits and underscores.
    # Send SQL through stdin; do not put credentials in process arguments or print SQL.
    $sql = @"
CREATE ROLE $testDatabase LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD '$testPassword';
CREATE DATABASE $testDatabase OWNER $testDatabase;
REVOKE ALL PRIVILEGES ON DATABASE $testDatabase FROM PUBLIC;
\connect $testDatabase
REVOKE ALL PRIVILEGES ON SCHEMA public FROM PUBLIC;
"@
    $sql | docker compose exec -T postgres psql -X -q -U postgres -d postgres -v ON_ERROR_STOP=1 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not initialize isolated test database. No existing database was overwritten.' }
    $env:TIXORA_TEST_DB_URL = "jdbc:postgresql://localhost:${testPort}/$testDatabase"
    $env:TIXORA_TEST_DB_USER = $testDatabase
    $env:TIXORA_TEST_DB_PASSWORD = $testPassword
    $suffix = [Guid]::NewGuid().ToString('N')
    $runId = $suffix.Substring(0, 12)
    $redisName = "tixora-test-redis-$runId"
    $rabbitName = "tixora-test-rabbit-$runId"
    # Explicit ports keep the same binding when an outage test stops and restarts a container.
    $redisPort = Get-FreeLoopbackPort
    docker run -d --name $redisName -p "127.0.0.1:${redisPort}:6379" redis:7.4.10-alpine | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not start isolated Redis.' }
    $startedContainers += $redisName
    $startedContainerIds[$redisName] = (docker inspect --format '{{.Id}}' $redisName).Trim()

    $env:TIXORA_TEST_RABBIT_PASSWORD = [Guid]::NewGuid().ToString('N')
    $env:RABBITMQ_DEFAULT_PASS = $env:TIXORA_TEST_RABBIT_PASSWORD
    $rabbitPort = Get-FreeLoopbackPort
    docker run -d --name $rabbitName --hostname rabbitmq-test -p "127.0.0.1:${rabbitPort}:5672" -e RABBITMQ_DEFAULT_USER=tixora_test -e RABBITMQ_DEFAULT_PASS rabbitmq:4.2.9-management | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not start isolated RabbitMQ.' }
    $startedContainers += $rabbitName
    $startedContainerIds[$rabbitName] = (docker inspect --format '{{.Id}}' $rabbitName).Trim()
    [Environment]::SetEnvironmentVariable('RABBITMQ_DEFAULT_PASS', $previous['RABBITMQ_DEFAULT_PASS'], 'Process')

    $env:TIXORA_TEST_REDIS_CONTAINER = $redisName
    $env:TIXORA_TEST_REDIS_PORT = Get-TestPort $redisName 6379
    $env:TIXORA_TEST_RABBIT_CONTAINER = $rabbitName
    $env:TIXORA_TEST_RABBIT_PORT = Get-TestPort $rabbitName 5672

    $ready = $false
    $ErrorActionPreference = 'Continue'
    for ($attempt = 0; $attempt -lt 30; $attempt++) {
        docker exec --user rabbitmq $rabbitName rabbitmq-diagnostics -q check_port_connectivity 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { $ready = $true; break }
        Start-Sleep -Seconds 1
    }
    $ErrorActionPreference = 'Stop'
    if (!$ready) { throw 'Isolated RabbitMQ did not become ready.' }
    Write-Host "Running all tests against isolated database $testDatabase on port $testPort."
    if (!$env:JAVA_HOME -or !(Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
        throw 'JAVA_HOME must point to a JDK 21 installation.'
    }
    $previousErrorAction = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $javaVersion = (& (Join-Path $env:JAVA_HOME 'bin\java.exe') -version 2>&1 | Out-String)
    $ErrorActionPreference = $previousErrorAction
    if ($javaVersion -notmatch 'version "21\.') { throw 'Backend tests require JDK 21 in JAVA_HOME.' }
    # Windows PowerShell treats native stderr warnings as errors when redirected.
    $ErrorActionPreference = 'Continue'
    if ($MavenCommand) {
        & $MavenCommand -B -f tixora-backend/pom.xml "-DargLine=-Duser.timezone=UTC" test
    } elseif (Get-Command mvn -ErrorAction SilentlyContinue) {
        mvn -B -f tixora-backend/pom.xml "-DargLine=-Duser.timezone=UTC" test
    } else {
        & ./tixora-backend/mvnw.cmd -B -f tixora-backend/pom.xml "-DargLine=-Duser.timezone=UTC" test
    }
    $mavenExit = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($mavenExit -eq 0) {
        Write-Host 'Test database is retained for inspection. This script never deletes databases or roles.'
    } else {
        Write-Error "Maven tests failed with exit code $mavenExit. Inspect tixora-backend/target/surefire-reports." -ErrorAction Continue
    }
} finally {
    $testExit = if ($null -ne $mavenExit) { $mavenExit } else { 1 }
    $ErrorActionPreference = 'Continue'
    $cleanupFailures = Remove-OwnedTestResources
    foreach ($key in $testVariables) { [Environment]::SetEnvironmentVariable($key, $previous[$key], 'Process') }
    Pop-Location
    $ErrorActionPreference = 'Stop'
    if (@($cleanupFailures).Count -gt 0) {
        Write-Warning "$($cleanupFailures.Count) owned test container(s) could not be removed. Test exit code: $testExit."
    }
}
if ($null -ne $mavenExit -and $mavenExit -ne 0) { exit [int]$mavenExit }
