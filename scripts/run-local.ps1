param(
    [ValidateSet('start', 'stop', 'status')]
    [string]$Action = 'start',
    [switch]$LocalDatabase,
    [ValidateSet('ollama', 'none', 'fixture')]
    [string]$Chat = 'ollama'
)

$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$runtime = Join-Path $project '.runtime'
$tools = Join-Path $runtime 'tools'
$statePath = Join-Path $runtime 'processes.json'
$postgres = Join-Path $tools 'postgres/bin'
$pgdata = Join-Path $runtime 'postgres-data'
$pgctl = Join-Path $postgres 'pg_ctl.exe'
$logs = Join-Path $runtime 'logs'
$chatModel = 'qwen2.5:3b'
$baseUrl = 'http://127.0.0.1:5173'
$tracked = @{}

function Write-JsonFile($path, $value) {
    [IO.File]::WriteAllText($path, ($value | ConvertTo-Json -Depth 8), [Text.UTF8Encoding]::new($false))
}

function Read-ProcessState {
    if (Test-Path -LiteralPath $statePath) {
        $stored = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
        foreach ($entry in $stored.PSObject.Properties) {
            $tracked[$entry.Name] = $entry.Value
        }
    }
}

function Get-OwnedProcess($name) {
    if (!$tracked.ContainsKey($name)) { return }
    $identity = $tracked[$name]
    $process = Get-Process -Id $identity.id -ErrorAction SilentlyContinue
    if ($process -and $process.StartTime.ToUniversalTime().Ticks.ToString() -eq $identity.started) {
        return $process
    }
}

# Record process ownership so stop commands target only this launcher instance's services.
function Start-ServiceProcess($name, $file, [string[]]$arguments, $directory = $project) {
    if (Get-OwnedProcess $name) { return }
    $argLine = ($arguments | ForEach-Object { '"' + $_ + '"' }) -join ' '
    $process = Start-Process -FilePath $file -ArgumentList $argLine -WorkingDirectory $directory -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $logs "$name.log") -RedirectStandardError (Join-Path $logs "$name.err")
    $tracked[$name] = @{ id = $process.Id; started = $process.StartTime.ToUniversalTime().Ticks.ToString() }
    Write-JsonFile $statePath $tracked
}

function Stop-Local {
    foreach ($name in 'grafana','prometheus','frontend','backend','retrieval','ollama','chat-fixture','kafka') {
        $process = Get-OwnedProcess $name
        if ($process) {
            & taskkill.exe /PID $process.Id /T /F | Out-Null
            [void]$process.WaitForExit(5000)
        }
    }
    if ((Test-Path -LiteralPath $pgctl) -and (Test-Path -LiteralPath (Join-Path $pgdata 'postmaster.pid'))) {
        & $pgctl -D $pgdata -m fast -w stop
        if ($LASTEXITCODE) { throw 'PostgreSQL did not stop cleanly' }
    }
    $tracked.Clear()
    if (Test-Path -LiteralPath $runtime) { Write-JsonFile $statePath $tracked }
}

function Invoke-Checked($exe, [string[]]$arguments) {
    & $exe @arguments
    if ($LASTEXITCODE) { throw "$([IO.Path]::GetFileName($exe)) exited with code $LASTEXITCODE" }
}

function Wait-Service($name, $url, $seconds = 100) {
    $deadline = [DateTime]::UtcNow.AddSeconds($seconds)
    do {
        if (!(Get-OwnedProcess $name)) { break }
        try { $null = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 2; return }
        catch { Start-Sleep -Seconds 1 }
    } while ([DateTime]::UtcNow -lt $deadline)
    throw "$name did not become ready. Check .runtime\logs\$name.log and $name.err."
}

function New-Secret {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return [Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}

Read-ProcessState
if ($Action -eq 'stop') {
    Stop-Local
    Write-Host 'FinGuard stopped. Its data and models are preserved.'
    exit
}
if ($Action -eq 'status') {
    foreach ($name in 'kafka','ollama','chat-fixture','retrieval','backend','frontend','prometheus','grafana') {
        $status = if (Get-OwnedProcess $name) { 'running' } else { 'stopped' }
        Write-Host "$name : $status"
    }
    if ((Test-Path -LiteralPath $pgctl) -and (Test-Path -LiteralPath $pgdata)) { & $pgctl -D $pgdata status }
    exit 0
}

Set-Location -LiteralPath $project
foreach ($path in @($runtime, $logs, (Join-Path $runtime 'temp'), (Join-Path $runtime 'npm-cache'))) {
    [void][IO.Directory]::CreateDirectory($path)
}
$env:TEMP = Join-Path $runtime 'temp'
$env:TMP = $env:TEMP
$env:JAVA_HOME = Join-Path $tools 'jdk'
$env:PATH = (Join-Path $tools 'node') + ';' + $env:PATH
$env:PIP_CACHE_DIR = Join-Path $runtime 'pip-cache'
$env:NPM_CONFIG_CACHE = Join-Path $runtime 'npm-cache'
$env:HF_HOME = Join-Path $runtime 'huggingface'
$env:HF_HUB_DISABLE_XET = '1'
$env:HF_HUB_DISABLE_SYMLINKS_WARNING = '1'
$env:OMP_NUM_THREADS = '2'
$env:MKL_NUM_THREADS = '2'
$env:OLLAMA_MODELS = Join-Path $runtime 'ollama-models'
$env:OLLAMA_HOST = '127.0.0.1:11435'
$env:OLLAMA_VULKAN = 'false'
$env:OLLAMA_NO_CLOUD = 'true'
$env:OLLAMA_KEEP_ALIVE = '15m'
$env:CHAT_PROVIDER = 'openai'
$env:LLM_API_KEY = 'ollama-local'
$env:LLM_BASE_URL = 'http://127.0.0.1:11435'
$env:STATEMENT_OLLAMA_URL = 'http://127.0.0.1:11435'
$env:LLM_MODEL = $chatModel
$env:LLM_READ_TIMEOUT = '120s'
if (!$env:INVESTIGATION_POLICY_SCOPE) { $env:INVESTIGATION_POLICY_SCOPE = 'Synthetic demo only' }
if ($Chat -eq 'none') { $env:CHAT_PROVIDER = 'none' }
if ($Chat -eq 'fixture') {
    $env:LLM_BASE_URL = 'http://127.0.0.1:8091'
    $env:LLM_MODEL = 'finguard-fixture'
    $env:CHAT_FIXTURE_BIND = '127.0.0.1'
    $env:CHAT_FIXTURE_PORT = '8091'
    $env:INVESTIGATION_POLICY_SCOPE = 'Synthetic demo only'
}
$env:MODEL_DIRECTORY = Join-Path $project 'models'
$env:KAFKA_BOOTSTRAP_SERVERS = '127.0.0.1:19092'
$env:DB_HOST = '127.0.0.1'
$env:DB_PORT = '55434'
$env:DB_NAME = 'postgres'
$env:DB_USERNAME = 'finguard'
$env:RETRIEVAL_URL = 'http://127.0.0.1:8090'
$env:SERVER_ADDRESS = '127.0.0.1'
$env:SERVER_PORT = '8080'
$env:MANAGEMENT_SERVER_ADDRESS = '127.0.0.1'
$env:MANAGEMENT_PORT = '8081'
$java = Join-Path $env:JAVA_HOME 'bin/java.exe'
$python = Join-Path $tools 'python/python.exe'
$maven = Join-Path $tools 'maven/bin/mvn.cmd'
$node = Join-Path $tools 'node/node.exe'
$ollama = Join-Path $tools 'ollama/ollama.exe'
$requiredTools = @($java,$python,$maven,$node,$pgctl)
if ($Chat -eq 'ollama') { $requiredTools += $ollama }
foreach ($exe in $requiredTools) {
    if (!(Test-Path -LiteralPath $exe)) { throw "Required Windows runtime missing: $exe" }
}

$credentialsPath = Join-Path $runtime 'credentials.json'
if (!(Test-Path -LiteralPath $credentialsPath)) {
    $jwt = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($jwt) } finally { $rng.Dispose() }
    Write-JsonFile $credentialsPath @{
        email = 'admin@example.test'
        password = (New-Secret)
        databasePassword = (New-Secret)
        jwtSecret = [Convert]::ToBase64String($jwt)
        grafanaPassword = (New-Secret)
    }
}
$redisPath = Join-Path $runtime 'redis.url'
if ([string]::IsNullOrWhiteSpace($env:REDIS_URL) -and (Test-Path -LiteralPath $redisPath)) {
    $env:REDIS_URL = (Get-Content -LiteralPath $redisPath -Raw).Trim()
}
$credentials = Get-Content -LiteralPath $credentialsPath -Raw | ConvertFrom-Json
# Remove legacy demo credentials from the private runtime profile.
if ($credentials.PSObject.Properties['auditorEmail'] -or $credentials.PSObject.Properties['auditorPassword']) {
    $credentials.PSObject.Properties.Remove('auditorEmail')
    $credentials.PSObject.Properties.Remove('auditorPassword')
    Write-JsonFile $credentialsPath $credentials
}
$env:DB_PASSWORD = $credentials.databasePassword
$neonPath = Join-Path $runtime 'neon.json'
$useNeon = !$LocalDatabase -and (Test-Path -LiteralPath $neonPath)
# The remote profile changes the database settings and bypasses local database startup.
if ($useNeon) {
    $neon = Get-Content -LiteralPath $neonPath -Raw | ConvertFrom-Json
    if (!$neon.host -or !$neon.database -or !$neon.username -or !$neon.password -or $neon.schema -ne 'finguard') {
        throw 'Invalid Neon profile in .runtime\neon.json.'
    }
    $env:DB_USERNAME = $neon.username
    $env:DB_PASSWORD = $neon.password
    $env:DB_JDBC_URL = "jdbc:postgresql://$($neon.host)/$($neon.database)?sslmode=require&channelBinding=require"
    $env:SPRING_FLYWAY_DEFAULT_SCHEMA = 'finguard'
    $env:DB_SCHEMA = 'finguard'
} elseif ($LocalDatabase) {
    $env:DB_JDBC_URL = 'jdbc:postgresql://127.0.0.1:55434/postgres'
    $env:SPRING_FLYWAY_DEFAULT_SCHEMA = 'public'
    $env:DB_SCHEMA = 'public'
}
$env:JWT_SECRET = $credentials.jwtSecret
$env:ADMIN_EMAIL = $credentials.email
$env:ADMIN_PASSWORD = $credentials.password
# Only the loopback-bound native launcher enables the login-page panel.
$env:SHOW_LOCAL_LOGIN_CREDENTIALS = 'true'

try {
    $retrievalEnv = Join-Path $runtime 'retrieval-venv'
    $retrievalPython = Join-Path $retrievalEnv 'Scripts/python.exe'
    $retrievalRequirements = Join-Path $project 'ml/retrieval/requirements.txt'
    $requirementsHash = (Get-FileHash -LiteralPath $retrievalRequirements).Hash
    $retrievalStamp = Join-Path $retrievalEnv '.requirements-sha256'
    if (!(Test-Path -LiteralPath $retrievalPython)) {
        Invoke-Checked $python @('-m','venv',$retrievalEnv)
    }
    if (!(Test-Path -LiteralPath $retrievalStamp) -or
            (Get-Content -LiteralPath $retrievalStamp -Raw).Trim() -ne $requirementsHash) {
        Invoke-Checked $retrievalPython @('-m','pip','install','-r',$retrievalRequirements)
        [IO.File]::WriteAllText($retrievalStamp,$requirementsHash)
    }

    $modelPath = Join-Path $env:MODEL_DIRECTORY 'anomaly.onnx'
    $metadataPath = Join-Path $env:MODEL_DIRECTORY 'metadata.json'
    if (!(Test-Path -LiteralPath $modelPath) -or !(Test-Path -LiteralPath $metadataPath)) {
        $trainingEnv = Join-Path $runtime 'training-venv'
        $trainingPython = Join-Path $trainingEnv 'Scripts/python.exe'
        if (!(Test-Path -LiteralPath $trainingPython)) { Invoke-Checked $python @('-m','venv',$trainingEnv) }
        Invoke-Checked $trainingPython @('-m','pip','install','-r',(Join-Path $project 'ml/requirements.txt'))
        Invoke-Checked $trainingPython @((Join-Path $project 'ml/train.py'),'--output',$env:MODEL_DIRECTORY)
    }

    $runtimeJar = Join-Path $runtime 'backend-local.jar'
    if (!(Get-OwnedProcess 'backend')) {
        Invoke-Checked $maven @('-B','-ntp',("-Dmaven.repo.local=" + (Join-Path $runtime 'maven-repository')),
            '-f',(Join-Path $project 'backend/pom.xml'),'-DskipTests','package')
        Copy-Item -LiteralPath (Join-Path $project 'backend/target/backend-0.1.0-SNAPSHOT.jar') -Destination $runtimeJar -Force
    }
    if (!(Get-OwnedProcess 'frontend')) {
        Push-Location (Join-Path $project 'frontend')
        try {
            $npm = Join-Path $tools 'node/npm.cmd'
            $lockHash = (Get-FileHash -LiteralPath 'package-lock.json').Hash
            $lockStamp = 'node_modules/.finguard-lock'
            if (!(Test-Path -LiteralPath $lockStamp) -or (Get-Content -LiteralPath $lockStamp -Raw).Trim() -ne $lockHash) {
                Invoke-Checked $npm @('ci','--no-audit','--no-fund')
                [IO.File]::WriteAllText((Join-Path (Get-Location) $lockStamp),$lockHash)
            }
            Invoke-Checked $npm @('run','build')
        } finally { Pop-Location }
    }

    if (!$useNeon) {
        if (!(Test-Path -LiteralPath (Join-Path $pgdata 'PG_VERSION'))) {
            $passwordFile = Join-Path $runtime 'initdb-password'
            [IO.File]::WriteAllText($passwordFile, $env:DB_PASSWORD)
            try {
                Invoke-Checked (Join-Path $postgres 'initdb.exe') @('-D',$pgdata,'-U','finguard','-A','scram-sha-256',
                    ('--pwfile=' + $passwordFile),'-E','UTF8')
            } finally { Remove-Item -LiteralPath $passwordFile }
        }
        & $pgctl -D $pgdata status *> $null
        if ($LASTEXITCODE) {
            Invoke-Checked $pgctl @('-D',$pgdata,'-l',(Join-Path $logs 'postgres.log'),
                '-o','-p 55434 -h 127.0.0.1','-w','start')
        }
    }

    $kafkaData = (Join-Path $runtime 'kafka-data').Replace('\','/')
    $kafkaConfig = Join-Path $runtime 'kafka.properties'
    if (!(Test-Path -LiteralPath (Join-Path $kafkaData 'meta.properties'))) {
        @"
process.roles=broker,controller
node.id=1
controller.quorum.bootstrap.servers=localhost:19093
controller.listener.names=CONTROLLER
listeners=PLAINTEXT://127.0.0.1:19092,CONTROLLER://127.0.0.1:19093
advertised.listeners=PLAINTEXT://localhost:19092
listener.security.protocol.map=PLAINTEXT:PLAINTEXT,CONTROLLER:PLAINTEXT
inter.broker.listener.name=PLAINTEXT
log.dirs=$kafkaData
offsets.topic.num.partitions=5
offsets.topic.replication.factor=1
transaction.state.log.replication.factor=1
transaction.state.log.min.isr=1
group.initial.rebalance.delay.ms=0
auto.create.topics.enable=false
"@ | Set-Content -Encoding ascii -LiteralPath $kafkaConfig
        Invoke-Checked $java @('-cp',(Join-Path $tools 'kafka/libs/*'),'kafka.tools.StorageTool','format',
            '--standalone','-t','MkU3OEVBNTcwNTJENDM2Qk','-c',$kafkaConfig)
    }
    Start-ServiceProcess 'kafka' $java @('-Xms128m','-Xmx512m','-cp',(Join-Path $tools 'kafka/libs/*'),'kafka.Kafka',$kafkaConfig)
    Start-ServiceProcess 'retrieval' $retrievalPython @('-m','uvicorn','app:app','--app-dir',(Join-Path $project 'ml/retrieval'),
        '--host','127.0.0.1','--port','8090')

    if ($Chat -eq 'fixture') {
        Start-ServiceProcess 'chat-fixture' $python @((Join-Path $project 'scripts/mock_chat.py'))
        Wait-Service 'chat-fixture' ($env:LLM_BASE_URL + '/health')
    }
    if ($Chat -eq 'ollama') {
        $downloadServer = $false
        try { $null = Invoke-RestMethod ($env:LLM_BASE_URL + '/api/version') -TimeoutSec 2; $downloadServer = $true } catch {}
        if (!$downloadServer) {
            Start-ServiceProcess 'ollama' $ollama @('serve')
            Wait-Service 'ollama' ($env:LLM_BASE_URL + '/api/version') 120
        }
        $manifest = Join-Path $env:OLLAMA_MODELS 'manifests/registry.ollama.ai/library/qwen2.5/3b'
        if (!(Test-Path -LiteralPath $manifest)) {
            if ($downloadServer -and !(Get-OwnedProcess 'ollama')) {
                throw 'Port 11435 is already occupied. Stop that Ollama instance before downloading the D-drive model.'
            }
            Invoke-Checked $ollama @('pull',$chatModel)
        }
        $installedModels = (Invoke-RestMethod ($env:LLM_BASE_URL + '/api/tags') -TimeoutSec 10).models
        if ($chatModel -notin $installedModels.name) { throw "Ollama does not serve $chatModel on port 11435" }
    }

    Wait-Service 'retrieval' 'http://127.0.0.1:8090/health' 300
    Start-ServiceProcess 'backend' $java @('-jar',$runtimeJar)
    Wait-Service 'backend' 'http://127.0.0.1:8081/actuator/health'
    Start-ServiceProcess 'frontend' $node @('node_modules/vite/bin/vite.js','preview','--host','127.0.0.1',
        '--port','5173','--strictPort') (Join-Path $project 'frontend')
    Wait-Service 'frontend' $baseUrl
    $deadline = [DateTime]::UtcNow.AddSeconds(15)
    do {
        try {
            $login = Invoke-RestMethod "$baseUrl/api/v1/auth/login" -Method Post -ContentType 'application/json' -TimeoutSec 3 `
                -Body (@{email=$credentials.email; password=$credentials.password} | ConvertTo-Json -Compress)
            break
        } catch { Start-Sleep -Seconds 1 }
    } while ([DateTime]::UtcNow -lt $deadline)
    if (!$login.accessToken) { throw 'Dashboard API proxy or bootstrap login did not become ready.' }

    $prometheusHome = Get-ChildItem -LiteralPath $tools -Directory -Filter 'prometheus-*.windows-amd64' | Select-Object -First 1
    $grafanaHome = Get-ChildItem -LiteralPath $tools -Directory -Filter 'grafana-*' | Select-Object -First 1
    if (!$prometheusHome -or !$grafanaHome) {
        throw 'Monitoring binaries are missing from .runtime\tools.'
    }
    $promConfig = Join-Path $runtime 'prometheus.yml'
    (Get-Content -Raw (Join-Path $project 'infrastructure/prometheus.yml')).Replace('backend:8081','127.0.0.1:8081') |
        Set-Content -LiteralPath $promConfig -Encoding ascii
    Start-ServiceProcess 'prometheus' (Join-Path $prometheusHome.FullName 'prometheus.exe') @(
        "--config.file=$promConfig","--storage.tsdb.path=$(Join-Path $runtime 'prometheus-data')",
        '--web.listen-address=127.0.0.1:9090')
    Wait-Service 'prometheus' 'http://127.0.0.1:9090/-/ready'

    $provision = Join-Path $runtime 'grafana-provisioning'
    foreach ($sub in 'datasources','dashboards') {
        [void][IO.Directory]::CreateDirectory((Join-Path $provision $sub))
    }
    (Get-Content -Raw (Join-Path $project 'infrastructure/grafana/provisioning/datasources/prometheus.yaml')).
        Replace('http://prometheus:9090','http://127.0.0.1:9090') |
        Set-Content -LiteralPath (Join-Path $provision 'datasources/prometheus.yaml') -Encoding ascii
    $dashboards = (Join-Path $project 'infrastructure/grafana/dashboards').Replace('\','/')
    (Get-Content -Raw (Join-Path $project 'infrastructure/grafana/provisioning/dashboards/dashboard.yaml')).
        Replace('/opt/dashboards',("'$dashboards'")) |
        Set-Content -LiteralPath (Join-Path $provision 'dashboards/dashboard.yaml') -Encoding ascii

    $env:GF_PATHS_PROVISIONING = $provision
    $env:GF_PATHS_DATA = Join-Path $runtime 'grafana-data'
    $env:GF_PATHS_LOGS = Join-Path $logs 'grafana'
    $env:GF_PATHS_PLUGINS = Join-Path $runtime 'grafana-plugins'
    foreach ($path in @($env:GF_PATHS_DATA,$env:GF_PATHS_LOGS,$env:GF_PATHS_PLUGINS)) {
        [void][IO.Directory]::CreateDirectory($path)
    }
    $env:GF_SERVER_HTTP_ADDR = '127.0.0.1'
    $env:GF_SECURITY_ADMIN_PASSWORD = $credentials.grafanaPassword
    Start-ServiceProcess 'grafana' (Join-Path $grafanaHome.FullName 'bin/grafana.exe') @(
        'server','--homepath',$grafanaHome.FullName) $grafanaHome.FullName
    Wait-Service 'grafana' 'http://127.0.0.1:3000/api/health'
    Write-Host "FinGuard is ready at $baseUrl"
    if ($useNeon) { Write-Host "Database: Neon PostgreSQL ($($neon.database), schema finguard)" }
    Write-Host 'Monitoring: Grafana http://127.0.0.1:3000 and Prometheus http://127.0.0.1:9090'
    Write-Host "Admin login: $($credentials.email)"
    Write-Host 'Generated password: see .runtime\credentials.json'
    Write-Host 'Use run.cmd stop to stop the project.'
} catch {
    Write-Warning 'Startup failed. Service logs are in .runtime\logs.'
    throw
}

# TECHNICAL OVERVIEW
#
# Responsibility
# Starts, stops and reports the status of the Windows
# development stack.
#
# How the file fits into FinGuard
# It configures local tools and database and chat
# profiles, builds application artifacts and manages the
# service processes with readiness checks and tracked
# identities.
#
# Why the boundary exists
# The Windows stack needs coordinated startup, shutdown,
# health checks and database selection.
#
# Execution and data flow
# The launcher prepares local dependencies and
# environment variables, starts the stack in dependency
# order, checks service health and records child process
# identities. It can use the native PostgreSQL database
# or the Neon profile and can select different chat
# modes.
#
# Design reasoning and trade-offs
# Keeping startup logic in one launcher makes the demo
# reproducible while preserving application data between
# stop and restart. The credentials profile and runtime
# assets remain outside the source tree.
#
# First place to read
# Record process ownership so stop commands target only
# this launcher instance's services.
#
# Second place to read
# The remote profile changes the database settings and
# bypasses local database startup.
#
# Trace the caller and dependencies
# The process environment and selected working directory
# determine where commands look for settings and
# generated files.
#
# Check the contract before editing
# Check execution status before assuming that a launched
# child process is ready to accept requests.
#
# Verify the behavior
# Use the launcher status and logs to distinguish a
# process that exited from a dependency that is still
# starting.
#
# Before extending the implementation
# Use an existing caller or test as a concrete example.
# Track where each value changes representation, where
# errors surface, and which component owns the resulting
# state.
#


# What this does: Starts, stops and reports the status of the Windows development stack.
# How it works: It configures local tools and database and chat profiles, builds application artifacts and manages the service processes with readiness checks and tracked identities.

# Why this file is needed: The Windows stack needs coordinated startup, shutdown, health checks and database selection.

# Beginner explanation: This script starts the app's separate parts in order, waits for them to respond and remembers which processes to stop later.
