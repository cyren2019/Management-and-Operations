#requires -Version 5.1
<#
.SYNOPSIS
  启动经营管家开发环境：PostgreSQL 容器 + 后端 jar + Vite 前端。

.PARAMETER SkipBuild
  跳过 Maven 打包，直接使用已有 jar。

.PARAMETER ForceBuild
  强制重新打包后端。

.PARAMETER NoFrontend
  只启动数据库与后端。

.PARAMETER NoDb
  不启动 Docker 数据库，连接 dev.env 中配置的现有数据库。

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
$BackendDir = Join-Path $Root "backend"
$FrontendDir = Join-Path $Root "frontend"

if ($SkipBuild -and $ForceBuild) {
    throw "-SkipBuild 与 -ForceBuild 不能同时使用"
}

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

function Test-PidAlive {
    param([int]$ProcessId)
    return $null -ne (Get-Process -Id $ProcessId -ErrorAction SilentlyContinue)
}

function Read-PidFile {
    param([string]$Path)
    if (-not (Test-Path $Path)) { return 0 }
    $raw = (Get-Content -Path $Path -Raw).Trim()
    $value = 0
    if ([int]::TryParse($raw, [ref]$value)) { return $value }
    return 0
}

function Get-PortOwner {
    param([int]$Port)
    $connection = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($null -ne $connection) { return [int]$connection.OwningProcess }
    return 0
}

function Show-LogTail {
    param([string]$Path, [int]$Lines = 30)
    if (Test-Path $Path) {
        Write-Host "---- $Path (tail $Lines) ----" -ForegroundColor DarkYellow
        Get-Content -Path $Path -Tail $Lines
    }
}

function Test-NeedsBuild {
    param([string]$Jar)
    $jarTime = (Get-Item $Jar).LastWriteTimeUtc
    $targets = @(
        (Join-Path $BackendDir "src"),
        (Join-Path $BackendDir "pom.xml"),
        (Join-Path $Root "db\migration")
    )
    foreach ($target in $targets) {
        if (-not (Test-Path $target)) { continue }
        $item = Get-Item $target
        if ($item.PSIsContainer) {
            $newer = Get-ChildItem -Path $target -Recurse -File |
                Where-Object { $_.LastWriteTimeUtc -gt $jarTime } |
                Select-Object -First 1
            if ($null -ne $newer) { return $true }
        }
        elseif ($item.LastWriteTimeUtc -gt $jarTime) {
            return $true
        }
    }
    return $false
}

Import-DevEnv (Join-Path $ScriptDir "dev.env")

$DbContainer = Get-Setting "OPS_DB_CONTAINER" "ops-db"
$DbPort = [int](Get-Setting "OPS_DB_PORT" "55433")
$DbName = Get-Setting "OPS_DB_NAME" "ops"
$DbUser = Get-Setting "OPS_DB_USER" "postgres"
$DbPassword = Get-Setting "OPS_DB_PASSWORD" "postgres"
$BackendPort = [int](Get-Setting "OPS_BACKEND_PORT" "10080")
$FrontendPort = [int](Get-Setting "OPS_FRONTEND_PORT" "8089")
$FrontendHost = Get-Setting "OPS_FRONTEND_HOST" "127.0.0.1"
$BootstrapUser = Get-Setting "OPS_BOOTSTRAP_ADMIN_USERNAME" "admin"
$BootstrapDisplayName = Get-Setting "OPS_BOOTSTRAP_ADMIN_DISPLAY_NAME" "系统管理员"
$AttachmentRoot = Get-Setting "OPS_ATTACHMENT_ROOT" (Join-Path $BackendDir "data\attachments")

New-Item -ItemType Directory -Force -Path $RunDir | Out-Null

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

# ---------- 数据库 ----------
$dbCreated = $false
if (-not $NoDb) {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        throw "未找到 docker。请启动 Docker Desktop，或使用 -NoDb 连接现有数据库。"
    }
    & docker inspect $DbContainer 2>$null | Out-Null
    if ($LASTEXITCODE -eq 0) {
        $running = (& docker inspect -f "{{.State.Running}}" $DbContainer).Trim()
        if ($running -ne "true") {
            Write-Host "启动数据库容器 $DbContainer ..."
            & docker start $DbContainer | Out-Null
        }
        else {
            Write-Host "数据库容器 $DbContainer 已在运行"
        }
    }
    else {
        Write-Host "创建数据库容器 $DbContainer (postgres:16-alpine) ..."
        & docker run -d --name $DbContainer `
            -e "POSTGRES_PASSWORD=$DbPassword" `
            -e "POSTGRES_DB=$DbName" `
            -p "${DbPort}:5432" `
            --restart unless-stopped `
            postgres:16-alpine | Out-Null
        if ($LASTEXITCODE -ne 0) { throw "数据库容器创建失败" }
        $dbCreated = $true
    }

    Write-Host "等待数据库就绪 ..."
    $dbReady = $false
    for ($i = 0; $i -lt 40; $i++) {
        & docker exec $DbContainer pg_isready -U $DbUser 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { $dbReady = $true; break }
        Start-Sleep -Seconds 1
    }
    if (-not $dbReady) {
        & docker logs --tail 30 $DbContainer
        throw "数据库未在 40 秒内就绪"
    }
}
else {
    Write-Host "已跳过 Docker 数据库启动 (-NoDb)"
}

# ---------- 后端 ----------
$BackendPidFile = Join-Path $RunDir "backend.pid"
$BackendPid = Read-PidFile $BackendPidFile

if ($BackendPid -gt 0 -and (Test-PidAlive $BackendPid)) {
    Write-Host "后端已在运行 (PID $BackendPid)"
}
else {
    Remove-Item -Path $BackendPidFile -Force -ErrorAction SilentlyContinue
    $owner = Get-PortOwner $BackendPort
    if ($owner -gt 0) {
        $ownerName = (Get-Process -Id $owner -ErrorAction SilentlyContinue).ProcessName
        throw "端口 $BackendPort 已被进程 $owner ($ownerName) 占用，请修改 OPS_BACKEND_PORT"
    }

    $Jar = Join-Path $BackendDir "target\ops-backend-0.1.0-SNAPSHOT.jar"
    $shouldBuild = $false
    if ($ForceBuild) { $shouldBuild = $true }
    elseif (-not (Test-Path $Jar)) { $shouldBuild = $true }
    elseif (Test-NeedsBuild $Jar) { $shouldBuild = $true }

    if (-not $SkipBuild -and $shouldBuild) {
        Write-Host "打包后端 ..."
        Push-Location $BackendDir
        try {
            & .\mvnw.cmd -q -DskipTests package
            if ($LASTEXITCODE -ne 0) { throw "后端打包失败" }
        }
        finally {
            Pop-Location
        }
    }
    if (-not (Test-Path $Jar)) {
        throw "未找到 $Jar；请去掉 -SkipBuild 或先执行 mvnw package"
    }

    $java = (Get-Command java -ErrorAction SilentlyContinue)
    if ($null -eq $java) { throw "未找到 java，请安装 JDK 21 并配置 PATH" }

    $env:DB_URL = "jdbc:postgresql://127.0.0.1:$DbPort/$DbName"
    $env:DB_USER = $DbUser
    $env:DB_PASSWORD = $DbPassword
    $env:OPS_BOOTSTRAP_ADMIN_ENABLED = "true"
    $env:OPS_BOOTSTRAP_ADMIN_USERNAME = $BootstrapUser
    $env:OPS_BOOTSTRAP_ADMIN_PASSWORD = $BootstrapPassword
    $env:OPS_BOOTSTRAP_ADMIN_DISPLAY_NAME = $BootstrapDisplayName
    $env:OPS_RATE_LIMIT_STORE = Get-Setting "OPS_RATE_LIMIT_STORE" "memory"
    $env:OPS_CHECKS_ENABLED = Get-Setting "OPS_CHECKS_ENABLED" "false"
    $env:OPS_ATTACHMENT_ROOT = $AttachmentRoot

    Write-Host "启动后端 :$BackendPort ..."
    $backendOut = Join-Path $RunDir "backend.log"
    $backendErr = Join-Path $RunDir "backend.err.log"
    try {
        $process = Start-Process -FilePath $java.Source `
            -ArgumentList @("-jar", $Jar, "--server.port=$BackendPort") `
            -WorkingDirectory $BackendDir `
            -RedirectStandardOutput $backendOut `
            -RedirectStandardError $backendErr `
            -WindowStyle Hidden `
            -PassThru `
            -ErrorAction Stop
    }
    catch {
        throw "后端启动失败: $($_.Exception.Message)"
    }
    Set-Content -Path $BackendPidFile -Value $process.Id -Encoding ASCII
    $BackendPid = $process.Id

    $ready = $false
    for ($i = 0; $i -lt 90; $i++) {
        try {
            $response = Invoke-WebRequest -UseBasicParsing -TimeoutSec 2 `
                -Uri "http://127.0.0.1:$BackendPort/actuator/health"
            if ($response.StatusCode -eq 200) { $ready = $true; break }
        }
        catch { }
        if (-not (Test-PidAlive $BackendPid)) { break }
        Start-Sleep -Seconds 2
    }
    if (-not $ready) {
        Show-LogTail $backendOut
        Show-LogTail $backendErr
        throw "后端未在 180 秒内就绪，日志见 $RunDir"
    }
}

# ---------- 前端 ----------
if (-not $NoFrontend) {
    $FrontendPidFile = Join-Path $RunDir "frontend.pid"
    $FrontendPid = Read-PidFile $FrontendPidFile

    if ($FrontendPid -gt 0 -and (Test-PidAlive $FrontendPid)) {
        Write-Host "前端已在运行 (PID $FrontendPid)"
    }
    else {
        Remove-Item -Path $FrontendPidFile -Force -ErrorAction SilentlyContinue
        $owner = Get-PortOwner $FrontendPort
        if ($owner -gt 0) {
            $ownerName = (Get-Process -Id $owner -ErrorAction SilentlyContinue).ProcessName
            throw "端口 $FrontendPort 已被进程 $owner ($ownerName) 占用，请修改 OPS_FRONTEND_PORT"
        }

        $node = Get-Command node -ErrorAction SilentlyContinue
        if ($null -eq $node) { throw "未找到 node，请安装 Node.js 20+" }
        $viteBin = Join-Path $FrontendDir "node_modules\vite\bin\vite.js"
        if (-not (Test-Path $viteBin)) {
            Write-Host "安装前端依赖 ..."
            Push-Location $FrontendDir
            try {
                & npm.cmd install --no-fund --no-audit
                if ($LASTEXITCODE -ne 0) { throw "npm install 失败" }
            }
            finally {
                Pop-Location
            }
        }
        if (-not (Test-Path $viteBin)) {
            throw "未找到 vite；请在 frontend 目录执行 npm install"
        }

        $env:VITE_PROXY_TARGET = "http://127.0.0.1:$BackendPort"
        Write-Host "启动前端 http://${FrontendHost}:$FrontendPort ..."
        $frontendOut = Join-Path $RunDir "frontend.log"
        $frontendErr = Join-Path $RunDir "frontend.err.log"
        try {
            $process = Start-Process -FilePath $node.Source `
                -ArgumentList @($viteBin, "--host", $FrontendHost, "--port", "$FrontendPort") `
                -WorkingDirectory $FrontendDir `
                -RedirectStandardOutput $frontendOut `
                -RedirectStandardError $frontendErr `
                -WindowStyle Hidden `
                -PassThru `
                -ErrorAction Stop
        }
        catch {
            throw "前端启动失败: $($_.Exception.Message)"
        }
        Set-Content -Path $FrontendPidFile -Value $process.Id -Encoding ASCII
        $FrontendPid = $process.Id

        $ready = $false
        for ($i = 0; $i -lt 30; $i++) {
            try {
                $response = Invoke-WebRequest -UseBasicParsing -TimeoutSec 2 `
                    -Uri "http://${FrontendHost}:$FrontendPort/"
                if ($response.StatusCode -eq 200) { $ready = $true; break }
            }
            catch { }
            if (-not (Test-PidAlive $FrontendPid)) { break }
            Start-Sleep -Seconds 1
        }
        if (-not $ready) {
            Show-LogTail $frontendOut
            Show-LogTail $frontendErr
            throw "前端未在 30 秒内就绪，日志见 $RunDir"
        }
    }
}

Write-Host ""
Write-Host "经营管家开发环境已启动" -ForegroundColor Green
Write-Host "  前端      http://${FrontendHost}:$FrontendPort"
Write-Host "  后端      http://127.0.0.1:$BackendPort"
Write-Host "  数据库    127.0.0.1:$DbPort/$DbName"
Write-Host "  日志目录  $RunDir"
Write-Host "  管理员    $BootstrapUser"
if ($generatedPassword -or $dbCreated) {
    Write-Host "  初始密码  $BootstrapPassword  (已保存到 $PasswordFile)" -ForegroundColor Yellow
}
elseif (Test-Path $PasswordFile) {
    Write-Host "  初始密码  见 $PasswordFile（仅库中无用户时生效）"
}
Write-Host "  停止      .\scripts\stop.ps1"
