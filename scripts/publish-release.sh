#!/usr/bin/env bash
# Собрать release и выложить на сервер для автообновления в приложении.
# Запуск из корня репозитория: scripts/publish-release.sh ["что нового"]
# Без текста «что нового» берётся первая строка последнего коммита.
set -euo pipefail
HOST=${HOST:-halid@176.57.150.104}
KEY=${SSH_KEY:-$HOME/.ssh/id_ed25519_forgejo}
SSH=(ssh -i "$KEY" -o IdentitiesOnly=yes)
DIR=/srv/tasbih-releases
cd "$(dirname "$0")/.."

git diff --quiet HEAD -- app gradle build.gradle.kts settings.gradle.kts || { echo "Сначала закоммитьте изменения в приложении: номер версии берётся из числа коммитов"; exit 1; }
export JAVA_HOME=${JAVA_HOME:-"/Applications/Android Studio.app/Contents/jbr/Contents/Home"}
./gradlew -q testDebugUnitTest assembleRelease

APK=app/build/outputs/apk/release/app-release.apk
CODE=$(git rev-list --count HEAD)
NAME="0.4.$CODE"
NOTES=${1:-$(git log -1 --format=%s)}
FILE="tasbih-$CODE.apk"
SHA=$(shasum -a 256 "$APK" | cut -d' ' -f1)
SIZE=$(stat -f%z "$APK")
JSON=$(python3 -c 'import json,sys; print(json.dumps({"versionCode": int(sys.argv[1]), "versionName": sys.argv[2], "file": sys.argv[3], "sha256": sys.argv[4], "size": int(sys.argv[5]), "notes": sys.argv[6]}, ensure_ascii=False))' \
    "$CODE" "$NAME" "$FILE" "$SHA" "$SIZE" "$NOTES")

# Сначала сборка, потом latest.json — телефон не увидит версию, которой ещё нет.
scp -q -i "$KEY" -o IdentitiesOnly=yes "$APK" "$HOST:$DIR/$FILE.part"
"${SSH[@]}" "$HOST" "set -e; cd $DIR; mv $FILE.part $FILE; cat > latest.json.part; mv latest.json.part latest.json; ls -t tasbih-*.apk | tail -n +4 | xargs -r rm --" <<<"$JSON"
curl -fsS https://tasbih.batipy.dev/app/latest && echo
echo "Выложено: $NAME ($((SIZE / 1024 / 1024)) МБ)"
