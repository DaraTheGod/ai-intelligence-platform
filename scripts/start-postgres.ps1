<#
.SYNOPSIS
  Start, stop or check the local PostgreSQL 18 server manually (no Windows service).

.DESCRIPTION
  Approved approach (DECISIONS.md #32): PostgreSQL is started by hand each work
  session using pg_ctl, the control program that ships with PostgreSQL.
  This script only wraps pg_ctl so the long paths don't have to be typed.

  It does NOT register a Windows service, change any configuration, or need
  administrator rights. It does not touch database contents.

.EXAMPLE
  .\scripts\start-postgres.ps1 status
  .\scripts\start-postgres.ps1 start
  .\scripts\start-postgres.ps1 stop
#>
param(
    [Parameter(Position = 0)]
    [ValidateSet('start', 'stop', 'status')]
    [string]$Action = 'status'
)

$PgHome  = 'C:\Program Files\PostgreSQL\18'
$PgCtl   = Join-Path $PgHome 'bin\pg_ctl.exe'
$DataDir = Join-Path $PgHome 'data'
# pg_ctl writes its own startup messages here. The server's normal logs still go to data\log.
$CtlLog  = Join-Path $DataDir 'log\pg_ctl-manual-start.log'

if (-not (Test-Path $PgCtl))   { throw "pg_ctl not found at $PgCtl" }
if (-not (Test-Path $DataDir)) { throw "PostgreSQL data directory not found at $DataDir" }

switch ($Action) {
    'status' {
        & $PgCtl status -D $DataDir
    }
    'start' {
        # -w = wait until the server accepts connections; -t 60 = give up after 60 seconds.
        & $PgCtl start -D $DataDir -l $CtlLog -w -t 60
        if ($LASTEXITCODE -ne 0) {
            Write-Warning "Start failed. Check the last lines of: $CtlLog"
            Write-Warning "Also check the newest file in: $(Join-Path $DataDir 'log')"
        }
    }
    'stop' {
        # -m fast = disconnect clients and stop cleanly (safe; no data loss).
        & $PgCtl stop -D $DataDir -m fast -w -t 60
    }
}
