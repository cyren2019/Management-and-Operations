#requires -Version 5.1
<#
.SYNOPSIS
  停止经营管家开发环境。

.PARAMETER KeepDb
  保留数据库容器运行。

.PARAMETER RemoveDb
  停止并删除数据库容器（会清空开发数据），同时删除 .run/admin-password.txt。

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

if ($KeepDb -and $RemoveDb) {
    throw "-KeepDb 与 -RemoveDb 不能同时使用"
}

$ScriptDir = if ($PSScriptRoot) { $PSScriptRoot } else { Split-Path -Parent $MyInvocation.MyCommand.Path }
$Root = Split-Path -Parent $ScriptDir
$RunDir = Join-Path $Root ".run"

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

function Read-PidFile {
    param([string]$Path)
    if (-not (Test-Path $Path)) { return 0 }
    $raw = (Get-Content -Path $Path -Raw).Trim()
    $value = 0
    if ([int]::TryParse($raw, [ref]$value)) { return $value }
    return 0
}

function Stop-FromPidFile {
    param([string]$Path, [string]$Name)
    $processId = Read-PidFile $Path
    if ($processId -le 0) {
        Write-Host "$Name 未在运行（无 PID 文件）"
        Remove-Item -Path $Path -Force -ErrorAction SilentlyContinue
        return
    }
    $process = Get-Process -Id $processId -ErrorAction SilentlyContinue
    if ($null -eq $process) {
        Write-Host "$Name 未在运行（PID $processId 已退出）"
        Remove-Item -Path $Path -Force -ErrorAction SilentlyContinue
        return
    }
    Write-Host "停止 $Name (PID $processId) ..."
    & taskkill.exe /PID $processId /T /F 2>$null | Out-Null
    for ($i = 0; $i -lt 10; $i++) {
        if ($null -eq (Get-Process -Id $processId -ErrorAction SilentlyContinue)) { break }
        Start-Sleep -Milliseconds 500
    }
    if ($null -ne (Get-Process -Id $processId -ErrorAction SilentlyContinue)) {
        Stop-Process -Id $processId -Force -ErrorAction SilentlyContinue
    }
    Remove-Item -Path $Path -Force -ErrorAction SilentlyContinue
}

Import-DevEnv (Join-Path $ScriptDir "dev.env")
$DbContainer = Get-Setting "OPS_DB_CONTAINER" "ops-db"

if (-not (Test-Path $RunDir)) {
    Write-Host "未找到 .run 目录，可能尚未启动。"
}

Stop-FromPidFile (Join-Path $RunDir "frontend.pid") "前端"
Stop-FromPidFile (Join-Path $RunDir "backend.pid") "后端"

if ($KeepDb) {
    Write-Host "保留数据库容器 $DbContainer"
}
elseif ($RemoveDb) {
    if (Get-Command docker -ErrorAction SilentlyContinue) {
        Write-Host "删除数据库容器 $DbContainer ..."
        & docker rm -f $DbContainer 2>$null | Out-Null
    }
    $passwordFile = Join-Path $RunDir "admin-password.txt"
    Remove-Item -Path $passwordFile -Force -ErrorAction SilentlyContinue
}
else {
    if (Get-Command docker -ErrorAction SilentlyContinue) {
        & docker inspect $DbContainer 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) {
            Write-Host "停止数据库容器 $DbContainer（数据保留）..."
            & docker stop $DbContainer 2>$null | Out-Null
        }
        else {
            Write-Host "数据库容器 $DbContainer 不存在"
        }
    }
}

Write-Host "已停止。" -ForegroundColor Green
