#requires -Version 5.1
<#
.SYNOPSIS
  启动经营管家开发环境：Docker Compose 拉起 PostgreSQL、Redis、后端与 Vite 前端。

.PARAMETER SkipBuild
  不重建镜像，直接启动已有镜像。

.PARAMETER ForceBuild
  忽略缓存，强制重建后端与前端镜像。

.PARAMETER NoFrontend
  只启动数据库、Redis 与后端。

.PARAMETER NoDb
  不启动 Compose 数据库，连接 dev.env 或环境变量中的现有数据库。

.EXAMPLE
  .\scripts\start.ps1
  .\scripts\start.ps1 -SkipBuild
  .\scripts\stop.ps1 -RemoveDb
#>
[CmdletBinding()]
param(
    [switch]$SkipBuild,
    [switch]$ForceBuild,
    [switch]$NoFrontend,
    [switch]$NoDb
)

# Keep native stderr (docker) from becoming terminating errors under PS 5.1.
$ErrorActionPreference = "Continue"

$ScriptDir = if ($PSScriptRoot) { $PSScriptRoot } else { Split-Path -Parent $MyInvocation.MyCommand.Path }
$Root = Split-Path -Parent $ScriptDir
$RunDir = Join-Path $Root ".run"
$ComposeFile = Join-Path $Root "docker-compose.yml"
$script:FailureLog = Join-Path $RunDir "start-failure.log"

function Import-DevEnv {
    param([string]$Path)
    if (-not (Test-Path $Path)) { return }
    foreach ($line in Get-Content -Path $Path -Encoding UTF8) {
        $text = $line.Trim()
        if ([string]::IsNullOrWhiteSpace($text) -or $text.StartsWith("#")) { continue }
        $index = $text.IndexOf("=")
        if ($index -lt 1) { continue }
        $key = $text.Substring(0, $index).Trim()
        $value = $text.Substring($index + 1).Trim()
        if ($key -notmatch "^[A-Za-z_][A-Za-z0-9_]*$") { continue }
        if ($value.Length -ge 2) {
            if (($value.StartsWith('"') -and $value.EndsWith('"')) -or
                ($value.StartsWith("'") -and $value.EndsWith("'"))) {
                $value = $value.Substring(1, $value.Length - 2)
            }
        }
        if ([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($key))) {
            Set-Item -Path "env:$key" -Value $value
        }
    }
}

function Get-Setting {
    param([string]$Name, [string]$Default)
    $value = [Environment]::GetEnvironmentVariable($Name)
    if ([string]::IsNullOrWhiteSpace($value)) { return $Default }
    return $value
}

function Resolve-DockerCommand {
    $command = Get-Command docker -CommandType Application -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($command) { return $command.Source }

    $candidates = @(
        (Join-Path $env:LOCALAPPDATA "Programs\DockerDesktop\resources\bin\docker.exe"),
        (Join-Path $env:ProgramFiles "Docker\Docker\resources\bin\docker.exe"),
        (Join-Path $env:ProgramW6432 "Docker\Docker\resources\bin\docker.exe")
    )
    foreach ($candidate in $candidates) {
        if ($candidate -and (Test-Path -LiteralPath $candidate)) { return $candidate }
    }
    return $null
}

function Stop-LegacyHostProcess {
    param([string]$PidFile, [string]$Name)
    if (-not (Test-Path $PidFile)) { return }
    $raw = (Get-Content -Path $PidFile -Raw).Trim()
    $processId = 0
    if ([int]::TryParse($raw, [ref]$processId) -and $processId -gt 0) {
        if ($null -ne (Get-Process -Id $processId -ErrorAction SilentlyContinue)) {
            Write-Host "停止旧的宿主机 $Name 进程 (PID $processId) ..."
            & taskkill.exe /PID $processId /T /F 2>$null | Out-Null
        }
    }
    Remove-Item -Path $PidFile -Force -ErrorAction SilentlyContinue
}

function Get-ContainerInspect {
    param([string]$Docker, [string]$Name)
    try {
        $raw = & $Docker inspect $Name 2>$null | Out-String
        if ([string]::IsNullOrWhiteSpace($raw)) { return $null }
        return (@($raw | ConvertFrom-Json) | Select-Object -First 1)
    }
    catch { return $null }
}

function Initialize-LegacyDatabase {
    param([string]$Docker, [string]$ContainerName)

    $newVolume = "ops_pgdata"
    $info = Get-ContainerInspect -Docker $Docker -Name $ContainerName
    if ($null -eq $info) { return }

    # PowerShell 5.1 会改写 docker --format 中的双引号，这里直接解析 inspect JSON。
    $project = $info.Config.Labels.'com.docker.compose.project'
    if ($project -eq "opsdev") { return }

    & $Docker volume inspect $newVolume 2>$null | Out-Null
    $volumeExists = ($LASTEXITCODE -eq 0)
    if ($volumeExists) {
        & $Docker run --rm -v "${newVolume}:/to:ro" alpine:3.20 sh -c "test -f /to/PG_VERSION" 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) {
            Write-Host "命名卷 $newVolume 已存在且有数据，移除旧的数据库容器 $ContainerName ..."
            & $Docker rm -f $ContainerName | Out-Null
            return
        }
        Write-Host "命名卷 $newVolume 存在但为空，重新从旧容器迁移 ..."
    }

    Write-Host "检测到旧数据库容器 $ContainerName，迁移数据到命名卷 $newVolume ..."
    $mount = $info.Mounts | Where-Object { $_.Destination -eq "/var/lib/postgresql/data" } | Select-Object -First 1
    if ($null -eq $mount -or [string]::IsNullOrWhiteSpace($mount.Name)) {
        throw "无法读取旧数据库容器 $ContainerName 的数据卷"
    }
    $legacyVolume = $mount.Name

    & $Docker stop $ContainerName | Out-Null
    if (-not $volumeExists) {
        & $Docker volume create --label "com.docker.compose.project=opsdev" --label "com.docker.compose.volume=pgdata" $newVolume | Out-Null
    }
    & $Docker run --rm -v "${legacyVolume}:/from:ro" -v "${newVolume}:/to" alpine:3.20 sh -c "cp -a /from/. /to/"
    if ($LASTEXITCODE -ne 0) { throw "旧数据库数据复制失败" }
    & $Docker run --rm -v "${newVolume}:/to:ro" alpine:3.20 sh -c "test -f /to/PG_VERSION"
    if ($LASTEXITCODE -ne 0) { throw "新数据库卷校验失败（未找到 PG_VERSION）" }

    & $Docker rm -f $ContainerName | Out-Null
    Write-Host "旧数据库迁移完成；原匿名卷保留作为备份。" -ForegroundColor Green
}

function Write-Failure {
    param([string]$Message, [string]$Docker)

    $lines = New-Object System.Collections.Generic.List[string]
    $lines.Add("===== 启动失败 $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss') =====")
    $lines.Add("错误：$Message")
    if ($Docker) {
        try { $lines.Add("Docker：" + ((& $Docker --version 2>&1 | Out-String).Trim())) } catch { }
    }
    $lines.Add("")

    try {
        $lines.Add("---- docker compose ps ----")
        $psOut = (& $Docker compose -f $ComposeFile ps 2>&1 | Out-String).Trim()
        if ($psOut) { $lines.Add($psOut) }
        $lines.Add("")
        $lines.Add("---- docker compose logs（末尾 80 行）----")
        $logOut = (& $Docker compose -f $ComposeFile logs --no-color --tail 80 2>&1 | Out-String).Trim()
        if ($logOut) { $lines.Add($logOut) }
    }
    catch { }

    try {
        New-Item -ItemType Directory -Force -Path $RunDir | Out-Null
        Set-Content -Path $script:FailureLog -Value ($lines -join [Environment]::NewLine) -Encoding UTF8
    }
    catch { }

    Write-Host ""
    Write-Host "启动失败：$Message" -ForegroundColor Red
    Write-Host "故障信息已保存到 $script:FailureLog" -ForegroundColor Yellow
    if ([Environment]::UserInteractive -and -not [Console]::IsInputRedirected) {
        Write-Host "按回车键关闭窗口 ..." -ForegroundColor Yellow
        [void][Console]::ReadLine()
    }
    exit 1
}

if ($SkipBuild -and $ForceBuild) {
    throw "-SkipBuild 与 -ForceBuild 不能同时使用"
}

Import-DevEnv (Join-Path $ScriptDir "dev.env")

$DbContainer = Get-Setting "OPS_DB_CONTAINER" "ops-db"
$DbPort = [int](Get-Setting "OPS_DB_PORT" "55433")
$DbName = Get-Setting "OPS_DB_NAME" "ops"
$DbUser = Get-Setting "OPS_DB_USER" "postgres"
$DbPassword = Get-Setting "OPS_DB_PASSWORD" "postgres"
$BackendPort = [int](Get-Setting "OPS_BACKEND_PORT" "10080")
$FrontendPort = [int](Get-Setting "OPS_FRONTEND_PORT" "8089")
$BootstrapUser = Get-Setting "OPS_BOOTSTRAP_ADMIN_USERNAME" "admin"
$BootstrapDisplayName = Get-Setting "OPS_BOOTSTRAP_ADMIN_DISPLAY_NAME" "系统管理员"
$RateLimitStore = Get-Setting "OPS_RATE_LIMIT_STORE" "redis"
$ChecksEnabled = Get-Setting "OPS_CHECKS_ENABLED" "false"

New-Item -ItemType Directory -Force -Path $RunDir | Out-Null
Remove-Item -Path $script:FailureLog -Force -ErrorAction SilentlyContinue

$docker = $null
try {
    if (-not (Test-Path $ComposeFile)) { throw "未找到 docker-compose.yml" }

    $docker = Resolve-DockerCommand
    if (-not $docker) {
        throw "未找到 docker：请安装并启动 Docker Desktop"
    }
    & $docker info --format '{{.ServerVersion}}' 2>$null | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "Docker 引擎未运行：请启动 Docker Desktop，等状态显示 Running 后重试"
    }
    & $docker compose version 2>$null | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "docker compose 不可用：请升级 Docker Desktop"
    }
    Write-Host ("Docker 检查通过：" + ((& $docker --version 2>&1 | Out-String).Trim()))

    Stop-LegacyHostProcess (Join-Path $RunDir "frontend.pid") "前端"
    Stop-LegacyHostProcess (Join-Path $RunDir "backend.pid") "后端"

    $PasswordFile = Join-Path $RunDir "admin-password.txt"
    $BootstrapPassword = Get-Setting "OPS_BOOTSTRAP_ADMIN_PASSWORD" ""
    $generatedPassword = $false
    if ([string]::IsNullOrWhiteSpace($BootstrapPassword)) {
        if (Test-Path $PasswordFile) {
            $BootstrapPassword = (Get-Content -Path $PasswordFile -Raw).Trim()
        }
        else {
            $BootstrapPassword = "Aa1!" + [guid]::NewGuid().ToString("N").Substring(0, 12)
            Set-Content -Path $PasswordFile -Value $BootstrapPassword -Encoding ASCII
            $generatedPassword = $true
        }
    }

    if (-not $NoDb) {
        Initialize-LegacyDatabase -Docker $docker -ContainerName $DbContainer
    }

    $env:OPS_DB_CONTAINER = $DbContainer
    $env:OPS_DB_NAME = $DbName
    $env:OPS_DB_USER = $DbUser
    $env:OPS_DB_PASSWORD = $DbPassword
    $env:OPS_DB_PORT = "$DbPort"
    $env:OPS_BACKEND_PORT = "$BackendPort"
    $env:OPS_FRONTEND_PORT = "$FrontendPort"
    $env:OPS_BOOTSTRAP_ADMIN_ENABLED = "true"
    $env:OPS_BOOTSTRAP_ADMIN_USERNAME = $BootstrapUser
    $env:OPS_BOOTSTRAP_ADMIN_PASSWORD = $BootstrapPassword
    $env:OPS_BOOTSTRAP_ADMIN_DISPLAY_NAME = $BootstrapDisplayName
    $env:OPS_RATE_LIMIT_STORE = $RateLimitStore
    $env:OPS_CHECKS_ENABLED = $ChecksEnabled

    if ($NoDb) {
        $externalUrl = Get-Setting "OPS_DB_URL" ""
        if ([string]::IsNullOrWhiteSpace($externalUrl)) {
            $externalUrl = "jdbc:postgresql://host.docker.internal:$DbPort/$DbName"
        }
        $env:DB_URL = $externalUrl
        Write-Host "使用外部数据库：$externalUrl"
    }
    else {
        $env:DB_URL = "jdbc:postgresql://postgres:5432/$DbName"
    }

    $composeArgs = @("compose", "-f", $ComposeFile)
    $buildFlag = @()
    if ($SkipBuild) { $buildFlag = @("--no-build") }
    elseif (-not $ForceBuild) { $buildFlag = @("--build") }

    if ($ForceBuild) {
        Write-Host "强制重建镜像 ..."
        & $docker @composeArgs build --no-cache
        if ($LASTEXITCODE -ne 0) { throw "镜像构建失败" }
    }

    if ($NoDb) {
        Write-Host "启动 Redis ..."
        & $docker @composeArgs up -d --wait --wait-timeout 120 redis
        if ($LASTEXITCODE -ne 0) { throw "Redis 启动失败" }

        if ($NoFrontend) {
            Write-Host "启动后端（外部数据库）..."
            & $docker @composeArgs up -d --no-deps --wait --wait-timeout 300 @buildFlag backend
        }
        else {
            Write-Host "启动后端与前端（外部数据库）..."
            & $docker @composeArgs up -d --no-deps --wait --wait-timeout 300 @buildFlag backend frontend
        }
        if ($LASTEXITCODE -ne 0) { throw "后端或前端启动失败" }
    }
    else {
        if ($NoFrontend) {
            & $docker @composeArgs stop frontend 2>$null | Out-Null
        }
        $services = @("postgres", "redis", "backend")
        if (-not $NoFrontend) { $services += "frontend" }
        Write-Host ("构建并启动 Compose 服务：" + ($services -join ", "))
        & $docker @composeArgs up -d --wait --wait-timeout 300 @buildFlag @services
        if ($LASTEXITCODE -ne 0) { throw "docker compose up 失败" }
    }

    Write-Host ""
    Write-Host "经营管家开发环境已启动" -ForegroundColor Green
    Write-Host "  前端      http://127.0.0.1:$FrontendPort"
    Write-Host "  后端      http://127.0.0.1:$BackendPort"
    Write-Host "  数据库    127.0.0.1:$DbPort/$DbName"
    Write-Host "  管理员    $BootstrapUser"
    if ($generatedPassword) {
        Write-Host "  初始密码  $BootstrapPassword  (已保存到 $PasswordFile)" -ForegroundColor Yellow
    }
    elseif (Test-Path $PasswordFile) {
        Write-Host "  初始密码  见 $PasswordFile（仅库中无用户时生效）"
    }
    Write-Host "  停止      .\scripts\stop.ps1"
    Write-Host "  日志      docker compose logs -f backend"
}
catch {
    Write-Failure -Message $_.Exception.Message -Docker $docker
}
