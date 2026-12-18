#!/bin/sh
# Starts the relay on this laptop in LAN mode. Point the dock at one of the URLs it prints.
set -e
cd "$(dirname "$0")/.."
[ -d node_modules ] || npm ci --no-audit --no-fund
npm run hall
