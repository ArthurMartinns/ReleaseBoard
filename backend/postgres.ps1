param([switch]$Stop, [string]$Bin = "$env:ProgramFiles\PostgreSQL\18\bin")
$ErrorActionPreference = 'Stop'
$dir = Join-Path $PSScriptRoot 'data'
$cluster = Join-Path $dir 'pg18'
$admin = Join-Path $dir 'pg-admin.key'
$config = Join-Path $dir 'postgres.properties'
$ctl = Join-Path $Bin 'pg_ctl.exe'
function Assert-PgExit {
    if ($LASTEXITCODE -ne 0) { throw "PostgreSQL retornou $LASTEXITCODE" }
}
if ($Stop) {
    & $ctl -D $cluster stop -m smart
    Assert-PgExit
    return
}
New-Item -ItemType Directory -Force -Path $dir | Out-Null
if (!(Test-Path "$cluster/PG_VERSION")) {
    if (Test-Path $config) { throw "Configuracao existente sem cluster. Confira o diretorio data." }
    if (!(Test-Path $admin)) {
        [IO.File]::WriteAllText($admin,[guid]::NewGuid().ToString('N'))
    }
    & "$Bin/initdb.exe" -D $cluster -U rb_admin -A scram-sha-256 "--pwfile=$admin" -E UTF8 --locale=C
    Assert-PgExit
}
& $ctl -D $cluster status | Out-Null
if ($LASTEXITCODE -ne 0) {
    & $ctl -D $cluster -l "$dir/postgres.log" -o "-h 127.0.0.1 -p 55432" start
    Assert-PgExit
}
if (!(Test-Path $config)) {
    $password = [guid]::NewGuid().ToString('N')
    $previous = $env:PGPASSWORD
    try {
        $env:PGPASSWORD = [IO.File]::ReadAllText($admin)
        $argsPg = @('-X','-w','-v','ON_ERROR_STOP=1','-h','127.0.0.1','-p','55432','-U','rb_admin','-d','postgres')
        "CREATE ROLE releaseboard LOGIN PASSWORD '$password';" | & "$Bin/psql.exe" @argsPg
        Assert-PgExit
        & "$Bin/psql.exe" @argsPg -c 'CREATE DATABASE releaseboard OWNER releaseboard'
        Assert-PgExit
        [IO.File]::WriteAllText($config,"DB_PASSWORD=$password")
    } finally { $env:PGPASSWORD = $previous }
}
Write-Output 'PostgreSQL ReleaseBoard online em 127.0.0.1:55432'
