param(
    [int]$Port = 55432
)

$name = "ops-test-db"
docker rm -f $name 2>$null | Out-Null
docker run -d --rm --name $name `
    -e POSTGRES_PASSWORD=postgres `
    -e POSTGRES_DB=ops_test `
    -p "${Port}:5432" `
    postgres:16-alpine | Out-Null

$ready = $false
for ($i = 0; $i -lt 30; $i++) {
    Start-Sleep -Seconds 1
    docker exec $name pg_isready -U postgres | Out-Null
    if ($?) { $ready = $true; break }
}
if (-not $ready) {
    throw "ops-test-db did not become ready on port $Port"
}
Write-Output "ops-test-db ready on localhost:$Port (db=ops_test)"
