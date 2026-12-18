# Starts the relay on this laptop in LAN mode. Point the dock at one of the URLs it prints.
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
if (-not (Test-Path node_modules)) { npm ci --no-audit --no-fund }
npm run hall
