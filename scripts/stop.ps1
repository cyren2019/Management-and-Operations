#requires -Version 5.1
<#
.SYNOPSIS
  停止经营管家开发环境（Docker Compose）。

.PARAMETER KeepDb
  保留数据库容器运行。

.PARAMETER RemoveDb
  停止 Compose 并删除数据库数据卷（会清空开发数据），同时删除 .run/admin-password.txt。

.EXAMPLE
  .\scripts\stop.ps1
  .\scripts\stop.ps1 -KeepDb
  .\scripts\stop.ps1 -RemoveDb
#>
[CmdletBinding()]
param(
    [switch]$KeepDb,
    [switch]$RemoveDb
)

# Keep native stderr (docker) from becoming terminating errors under PS 5.1.
$ErrorActionPreference = "Continue"

$ScriptDir = if ($PSScriptRoot) { $PSScriptRoot } else { Split-Path -Parent $MyInvocation.MyCommand.Path }
$Root = Split-Path -Parent $ScriptDir
$RunDir = Join-Path $Root ".run"
$ComposeFile = Join-Path $Root "docker-compose.yml"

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

if ($KeepDb -and $RemoveDb) {
    throw "-KeepDb 与 -RemoveDb 不能同时使用"
}

Import-DevEnv (Join-Path $ScriptDir "dev.env")
$DbContainer = Get-Setting "OPS_DB_CONTAINER" "ops-db"

$docker = Resolve-DockerCommand
if (-not $docker) {
    Write-Host "未找到 docker：请安装并启动 Docker Desktop。" -ForegroundColor Red
    exit 1
}
& $docker compose version 2>$null | Out-Null
if ($LASTEXITCODE -ne 0) {
    Write-Host "docker compose 不可用：请升级 Docker Desktop。" -ForegroundColor Red
    exit 1
}

Stop-LegacyHostProcess (Join-Path $RunDir "frontend.pid") "前端"
Stop-LegacyHostProcess (Join-Path $RunDir "backend.pid") "后端"

$composeArgs = @("compose", "-f", $ComposeFile)

if ($KeepDb) {
    Write-Host "停止前端、后端与 Redis，保留数据库容器 ..."
    & $docker @composeArgs stop backend frontend redis 2>$null | Out-Null
    Write-Host "数据库容器继续运行（数据保留）。" -ForegroundColor Green
}
elseif ($RemoveDb) {
    Write-Host "停止并删除 Compose 容器 ..."
    & $docker @composeArgs down --remove-orphans 2>$null | Out-Null

    Write-Host "删除数据库数据卷 ops_pgdata ..."
    & $docker volume rm ops_pgdata 2>$null | Out-Null

    # 兼容旧版 start.ps1 创建的数据库容器
    $raw = & $docker inspect $DbContainer 2>$null | Out-String
    if (-not [string]::IsNullOrWhiteSpace($raw)) {
        try {
            $info = (@($raw | ConvertFrom-Json) | Select-Object -First 1)
            $project = $info.Config.Labels.'com.docker.compose.project'
            if ($project -ne "opsdev") {
                & $docker rm -f $DbContainer 2>$null | Out-Null
            }
        }
        catch { }
    }

    $passwordFile = Join-Path $RunDir "admin-password.txt"
    Remove-Item -Path $passwordFile -Force -ErrorAction SilentlyContinue
    Write-Host "数据库数据已删除（附件与 Redis 数据卷保留）。" -ForegroundColor Yellow
}
else {
    & $docker @composeArgs down --remove-orphans 2>$null | Out-Null
    Write-Host "服务已停止，数据卷保留。" -ForegroundColor Green
}
