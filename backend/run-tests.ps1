$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
& (Join-Path $scriptDir "test-db.ps1")
try {
    & (Join-Path $scriptDir "mvnw.cmd") test
    exit $LASTEXITCODE
}
finally {
    & (Join-Path $scriptDir "test-db-down.ps1")
}
