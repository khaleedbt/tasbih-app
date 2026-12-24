#!/usr/bin/env bash
# С Mac: отправить закоммиченный код на сервер и установить. Спросит пароль sudo на сервере.
set -euo pipefail
HOST=${1:-halid@176.57.150.104}
# Ключ, который стоит на сервере; можно переопределить: SSH_KEY=~/.ssh/другой ./deploy/deploy.sh
KEY=${SSH_KEY:-$HOME/.ssh/id_ed25519_forgejo}
SSH=(ssh -i "$KEY" -o IdentitiesOnly=yes)
cd "$(dirname "$0")/.."
git diff --quiet HEAD || echo "Внимание: незакоммиченные изменения не попадут на сервер"
git archive --format=tar HEAD | "${SSH[@]}" "$HOST" 'rm -rf ~/tasbih-api-src && mkdir ~/tasbih-api-src && tar -x -C ~/tasbih-api-src'
"${SSH[@]}" -t "$HOST" 'sudo bash ~/tasbih-api-src/deploy/install.sh'
