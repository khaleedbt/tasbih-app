#!/usr/bin/env bash
# Установка и обновление Tasbih API на сервере. Запуск: sudo bash deploy/install.sh (из папки с исходниками).
# Повторный запуск обновляет код и применяет миграции; база, ключ и сертификат сохраняются.
set -euo pipefail

DOMAIN=tasbih.batipy.dev
PORT=8121
APP=/opt/tasbih-api
DATA=/var/lib/tasbih-api
BACKUPS=/var/backups/tasbih-api
ENV_FILE=/etc/tasbih-api.env
SRC="$(cd "$(dirname "$0")/.." && pwd)"

[ "$(id -u)" = 0 ] || { echo "Запускать через sudo"; exit 1; }

echo "== Пользователь и папки"
id tasbih >/dev/null 2>&1 || useradd --system --home "$DATA" --shell /usr/sbin/nologin tasbih
mkdir -p "$APP" "$DATA" "$BACKUPS"
chown tasbih:tasbih "$DATA" "$BACKUPS"
chmod 750 "$DATA" "$BACKUPS"
# Сборки приложения для автообновления: пишет scripts/publish-release.sh без sudo, служба только читает.
RELEASES=/srv/tasbih-releases
mkdir -p "$RELEASES"
chown "${SUDO_USER:-root}" "$RELEASES"
chmod 755 "$RELEASES"

echo "== Порт $PORT"
if ! systemctl is-active --quiet tasbih-api && ss -ltn | grep -q ":$PORT "; then
    echo "Порт $PORT занят другой программой — поменяйте PORT здесь, в tasbih-api.service и в конфиге nginx"; exit 1
fi

echo "== Код"
apt-get install -y -q rsync >/dev/null
rsync -a --delete --exclude .venv --exclude .env --exclude '*.db' --exclude .git --exclude __pycache__ "$SRC"/ "$APP"/

echo "== Python 3.12 (uv, отдельно от системного)"
command -v uv >/dev/null || curl -LsSf https://astral.sh/uv/install.sh | env UV_INSTALL_DIR=/usr/local/bin INSTALLER_NO_MODIFY_PATH=1 sh
export UV_PYTHON_INSTALL_DIR=/opt/uv-python
[ -x "$APP/.venv/bin/python" ] || uv venv --python 3.12 "$APP/.venv"
uv pip install --quiet --python "$APP/.venv/bin/python" -r "$APP/requirements.txt"

echo "== Настройки"
if [ ! -f "$ENV_FILE" ]; then
    umask 077
    cat > "$ENV_FILE" <<CONF
TASBIH_SECRET_KEY=$(openssl rand -base64 48 | tr -d '\n/+=')
TASBIH_PUBLIC_URL=https://$DOMAIN
TASBIH_DATABASE_URL=sqlite+aiosqlite:///$DATA/tasbih.db
CONF
    echo "создан $ENV_FILE"
fi
chown root:tasbih "$ENV_FILE"
chmod 640 "$ENV_FILE"

echo "== Миграции базы"
runuser -u tasbih -- bash -c "set -a; . '$ENV_FILE'; cd '$APP'; .venv/bin/alembic upgrade head"

echo "== Служба и ежедневная копия базы"
cp "$APP/deploy/tasbih-api.service" "$APP/deploy/tasbih-api-backup.service" "$APP/deploy/tasbih-api-backup.timer" /etc/systemd/system/
systemctl daemon-reload
systemctl enable --quiet --now tasbih-api tasbih-api-backup.timer
systemctl restart tasbih-api
for i in $(seq 15); do curl -fsS "http://127.0.0.1:$PORT/health" 2>/dev/null && echo && break; sleep 1; done
curl -fsS "http://127.0.0.1:$PORT/health" >/dev/null || { journalctl -u tasbih-api -n 30 --no-pager; exit 1; }

echo "== nginx"
if [ ! -e /etc/nginx/sites-available/$DOMAIN ]; then
    cp "$APP/deploy/nginx-$DOMAIN.conf" /etc/nginx/sites-available/$DOMAIN
    ln -sf /etc/nginx/sites-available/$DOMAIN /etc/nginx/sites-enabled/$DOMAIN
fi
nginx -t
systemctl reload nginx

echo "== HTTPS (Let's Encrypt)"
if [ ! -d /etc/letsencrypt/live/$DOMAIN ]; then
    command -v certbot >/dev/null || apt-get install -y -q certbot python3-certbot-nginx
    certbot --nginx -d "$DOMAIN" --non-interactive --agree-tos --register-unsafely-without-email --redirect
fi
nginx -t && systemctl reload nginx

curl -fsS "https://$DOMAIN/health" && echo && echo "Готово: https://$DOMAIN/docs"
