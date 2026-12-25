# Tasbih API

Бэкенд приложения Tasbih: аккаунт, хранение данных в сети, «Поделиться» и недельная статистика.

## Запуск

```bash
python3.12 -m venv .venv
.venv/bin/pip install -r requirements-dev.txt
cp .env.example .env            # и вписать TASBIH_SECRET_KEY
.venv/bin/alembic upgrade head
.venv/bin/uvicorn app.main:app --reload
```

Документация с примерами — http://localhost:8000/docs. Тесты: `.venv/bin/python -m pytest`.

После изменения моделей: `.venv/bin/alembic revision --autogenerate -m "что изменилось"`, затем `upgrade head`.

## Соглашения

- JSON в camelCase — как Kotlin-классы приложения. Время — миллисекунды UTC.
- Вход: `Authorization: Bearer <accessToken>`. Токен живёт 30 дней (`TASBIH_ACCESS_TOKEN_DAYS`).
- id записей задаёт телефон (UUID). У разных пользователей id могут совпадать — это разные записи.

## Язык ошибок

Тексты ошибок — на языке из `Accept-Language`: `ru` (по умолчанию и для неизвестных языков), `en`, `ar`.
Ответ: `{"detail": "<текст>", "code": "<русский текст>"}` — `code` не зависит от языка, по нему клиент узнаёт ошибку.
У ошибок проверки полей (422) `detail` — список `{loc, type, msg}`, `msg` переведён. Переводы — `app/i18n.py`.

## Аккаунт

| Запрос | Что делает |
|---|---|
| `POST /auth/register` `{username, password}` | Регистрация → токен. Имя: 3–32 символа, латиница, цифры, `_ . -`, регистр не важен. Пароль от 8 символов |
| `POST /auth/login` | Вход → токен |
| `POST /auth/guest` | Вход без регистрации: новый аккаунт `guest-…` → токен и `secret`. Телефон хранит имя и секрет и при истечении токена входит ими через `/auth/login` |
| `POST /auth/claim` `{username, password}` | Гостевому аккаунту задать имя и пароль. Данные остаются, секрет перестаёт действовать |
| `GET /auth/me` | Кто вошёл |
| `POST /auth/password` `{currentPassword, newPassword}` | Сменить пароль; токены на других устройствах перестают действовать |
| `POST /auth/logout-all` | Выйти на всех устройствах |
| `POST /auth/delete` `{password}` | Удалить аккаунт и все данные |

## Синхронизация — `POST /sync`

Одним запросом телефон отправляет изменённое и забирает новое:

```json
{ "since": 42, "changes": { "zikrs": [...], "duas": [...], "sequences": [...],
                            "memorize": [...], "sessions": [...], "ringDays": [...] } }
```

Ответ: `{cursor, hasMore, changes, rejected}`.

- `since` — `cursor` из прошлого ответа. `null` — первая синхронизация: придёт всё, кроме удалённого.
- Удаление — та же запись с `deletedAt`, либо, если записи на телефоне уже нет, элемент
  `deletions: [{collection, id, deletedAt}]`. Так удаление доходит до других устройств.
- Конфликт: побеждает более позднее `updatedAt`, при равенстве — сервер (как `MemorizeMerge` в приложении).
  Непринятые id перечислены в `rejected`, их серверная версия лежит в `changes`.
- Только что принятые записи обратно не возвращаются.
- `hasMore: true` — пришла не вся история. Нужно повторить запрос с новым `cursor`.

| Коллекция | Что это | Поля, кроме `id, createdAt, updatedAt, deletedAt` |
|---|---|---|
| `zikrs` | Мои зикры | `title, text, transliteration, defaultTarget` |
| `duas` | Мои дуа | `title, text, transliteration, translation, source, note` |
| `sequences` | Поминания | `name, items: [{zikrId, target}]` (`target: null` — цель из зикра) |
| `memorize` | Заучивание | как `MemorizeItemDto`: `label, repetitions, completions, lastDoneAt, surah, ayahFrom, ayahTo, perAyah` |
| `sessions` | История занятий | `sequenceId, kind (ZIKR/MEMORIZE), title, status, currentIndex, startedAt, finishedAt, items: [{position, zikrId, title, text, transliteration, target, counted, completedAt, surah, ayah}]` |
| `ringDays` | Нажатия на кольце | `id` = дата `yyyy-MM-dd`, `taps, offlineTaps` |

Для просмотра есть списки без удалённого: `GET /zikrs`, `/duas`, `/sequences`, `/memorize`, `/ring/days`,
`/sessions?from=&to=&limit=`.

## Настройки кольца

- `GET /ring/settings`
- `PUT /ring/settings` с телом `{settings, updatedAt}`, где `settings` содержит:
  `goal, screenOffTime, screenFlipped, keepScreenOn, autoReconnect`,
  `zikrReminder {minutes, from, to}`, `prayer {enabled, method, hanafiAsr}`.

Если на сервере уже есть настройки новее, они вернутся с `accepted: false`.

**Координат здесь нет намеренно**: место остаётся на телефоне. Лишние поля, в том числе `latitude`, сервер отклоняет (422).

## Поделиться

| Запрос | Что делает |
|---|---|
| `POST /shares` `{kind: "dua" \| "sequence", itemId}` | Создать ссылку → `{token, url, ...}` |
| `GET /shares` | Мои ссылки и сколько раз их добавили |
| `GET /shares/{token}` | Открыть **без входа**: снимок дуа или поминания с текстами зикров, имя автора |
| `POST /shares/{token}/import` | Добавить себе копию с новыми id. Такой же зикр (название и текст), который уже есть у получателя, используется повторно |
| `DELETE /shares/{token}` | Отозвать |

Ссылка хранит снимок на момент публикации: правка или удаление оригинала её не меняют.

## Статистика — `GET /stats/weekly?tz=Asia/Damascus&weekStart=2026-12-14`

`weekStart` — любой день нужной недели (неделя с понедельника). Без него берётся текущая неделя.

Что приходит:
- `totals` и `previous` — итоги этой и прошлой недели: зикры, занятия, завершённые, повторения заучивания, нажатия на кольце, активные дни.
- `days` — 7 дней.
- `tasks` — по заданиям: каждое поминание или отдельный зикр.
- `zikrs` — по зикрам, через все поминания.
- `memorize` — по записям заучивания, с разбивкой по аятам. Отрывок, повторённый целиком, засчитывается каждому аяту диапазона.

Занятие относится к дню своего начала в поясе `tz`.

## Журнал диагностики

Раз в сутки телефон присылает новые строки своего журнала (`diag.log`) — чтобы разбирать случаи без телефона в руках.
Координаты телефон вырезает до отправки. Журналы хранятся сжатыми 30 дней, удаляются вместе с аккаунтом.

| Запрос | Что делает |
|---|---|
| `POST /diag/logs?device=&appVersion=&fromMs=&toMs=` | Тело — текст журнала, сжатый gzip (`Content-Type: application/gzip`), до 5 МБ |
| `GET /diag/logs` | Мои журналы: `id, receivedAt, fromMs, toMs, device, appVersion, lines, size` |
| `GET /diag/logs/{id}` | Текст журнала (`text/plain`) |

## Сервер tasbih.batipy.dev

С Mac, из папки проекта: `./deploy/deploy.sh`. Скрипт спросит пароль SSH и пароль sudo на сервере.

Он отправляет закоммиченный код на 176.57.150.104 и запускает `deploy/install.sh`. Тот делает:
- служебного пользователя `tasbih`;
- Python 3.12 через uv, отдельно от системного;
- `/etc/tasbih-api.env` со случайным ключом (только при первом запуске);
- миграции;
- службу `tasbih-api` на 127.0.0.1:8121;
- сайт nginx с ограничением частоты `/auth/`;
- сертификат Let's Encrypt;
- копию базы каждую ночь, хранятся 14 последних.

Повторный запуск — обновление: база, ключ и сертификат сохраняются.

| Что | Где |
|---|---|
| Код | `/opt/tasbih-api` |
| База | `/var/lib/tasbih-api/tasbih.db` |
| Копии базы | `/var/backups/tasbih-api` |
| Журнал | `journalctl -u tasbih-api` |

## Перед выкладкой

- Свой `TASBIH_SECRET_KEY` (без него токены можно подделать) и `TASBIH_PUBLIC_URL` для ссылок.
- HTTPS через обратный прокси (nginx/Caddy).
- Ограничение частоты `/auth/login`, `/auth/register` и `/auth/guest` на прокси: в самом сервере его нет.
- Для нескольких процессов — PostgreSQL (`postgresql+asyncpg://...`, `pip install asyncpg`).

## Обновление приложения

`GET /app/latest` — последняя сборка (versionCode, versionName, url, sha256, size, notes), `GET /app/apk/<файл>` — сама сборка.
Файлы лежат в `/srv/tasbih-releases` (создаёт `deploy/install.sh`). Выложить новую сборку с Mac: `scripts/publish-release.sh ["что нового"]` из корня репозитория приложения.
