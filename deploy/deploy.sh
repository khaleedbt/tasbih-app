#!/usr/bin/env bash
# С Mac: отправить закоммиченный код на сервер и установить. Спросит пароль sudo на сервере.
set -euo pipefail
HOST=${1:-176.57.150.104}
cd "$(dirname "$0")/.."
git diff --quiet HEAD || echo "Внимание: незакоммиченные изменения не попадут на сервер"
git archive --format=tar HEAD | ssh "$HOST" 'rm -rf ~/tasbih-api-src && mkdir ~/tasbih-api-src && tar -x -C ~/tasbih-api-src'
ssh -t "$HOST" 'sudo bash ~/tasbih-api-src/deploy/install.sh'
