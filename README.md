# Tasbih — свои зикры с кольцом iQibla

Android-приложение, чтобы считать свои зикры физическим кольцом iQibla по Bluetooth.
Работает локально: без регистрации и без сервера.

**Текущий этап: 1, диагностика.** Приложение умеет найти кольцо, подключиться к нему,
показать GATT-сервисы, отправить диагностические запросы и показать сырые и разобранные
ответы. Счёт идёт по изменениям счётчика, журнал можно экспортировать. Экраны зикров появятся
на этапе 2, после того как подтвердится работа с кольцом.

- Протокол: [docs/iqibla-protocol.md](docs/iqibla-protocol.md)
- Что проверено: [docs/verification.md](docs/verification.md)

## Требования

- macOS, VS Code.
- JDK 17 или новее. Подойдёт JDK из Android Studio.
- Android SDK с платформой **android-36.1** и build-tools 36.
- Телефон на Android 8.0 (API 26) или новее, с Bluetooth LE.

## Установка JDK и Android SDK на macOS

### Вариант А: через Android Studio (проще всего)

1. Установите Android Studio и запустите её один раз. Мастер установит SDK
   в `~/Library/Android/sdk`.
2. В SDK Manager отметьте **Android 16 (API 36.1)**, **Android SDK Build-Tools 36**
   и **Android SDK Platform-Tools**.
3. Используйте встроенный JDK. Добавьте в `~/.zshrc`:

   ```sh
   export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
   export ANDROID_HOME="$HOME/Library/Android/sdk"
   export PATH="$ANDROID_HOME/platform-tools:$PATH"
   ```

Дальше Android Studio не нужна: вся работа идёт в VS Code и терминале.

### Вариант Б: без Android Studio

```sh
brew install --cask temurin@17 android-commandlinetools
export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
export ANDROID_HOME="$HOME/Library/Android/sdk"
sdkmanager --sdk_root="$ANDROID_HOME" "platform-tools" "platforms;android-36.1" "build-tools;36.0.0"
yes | sdkmanager --sdk_root="$ANDROID_HOME" --licenses
```

### Путь к SDK для проекта

Создайте в корне проекта файл `local.properties` (он не попадает в git):

```
sdk.dir=/Users/<имя>/Library/Android/sdk
```

## Если Google Maven недоступен

Из некоторых сетей `dl.google.com` отвечает 404. На этот случай в `settings.gradle.kts`
после `google()` подключено зеркало Aliyun (`maven.aliyun.com/repository/google`).
Если `google()` у вас работает, строку с зеркалом можно удалить.

Если сборка ищет `.aar` на `dl.google.com` и падает, значит, в кэше Gradle лежат старые
метаданные. Один раз соберите с флагом `--refresh-dependencies`.

SDK Manager тоже ходит на `dl.google.com`, поэтому без доступа к нему новые платформы
не скачать. Проект собирается на уже установленной `android-36.1`.

## Сборка в терминале

```sh
./gradlew assembleDebug          # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # модульные тесты
./gradlew installDebug           # собрать и установить на подключённый телефон
```

## Установка APK через ADB

1. На телефоне включите «Для разработчиков»: семь раз нажмите «Номер сборки».
   Затем включите «Отладка по USB».
2. Подключите телефон кабелем и подтвердите запрос на отладку.
3. Выполните:

   ```sh
   adb devices                                   # телефон должен быть в списке
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   adb shell am start -n app.tasbih.debug/app.tasbih.MainActivity
   ```

Отладка по Wi-Fi на Android 11+: «Для разработчиков» → «Отладка по Wi-Fi» →
«Подключить с кодом», затем `adb pair <ip:порт>` и `adb connect <ip:порт>`.

## Логи

Журнал обмена с кольцом виден во вкладке «Журнал», кнопка «Поделиться» отправляет его файлом.
Системный лог приложения:

```sh
adb logcat --pid=$(adb shell pidof app.tasbih.debug)
adb logcat -s BluetoothGatt:D BtGatt.GattService:D   # события Bluetooth-стека
```

## Работа в VS Code

Рекомендуемые расширения: **Kotlin** (fwcd.kotlin или официальное JetBrains Kotlin LSP)
и **Gradle for Java**. Сборка, тесты и установка — командами выше во встроенном терминале.

## Проверка кольца (этап 1)

1. Остановите приложение iQIBLA Life: Настройки → Приложения → iQIBLA Life → Остановить.
2. Откройте Tasbih и дайте разрешение «Устройства поблизости».
3. Вкладка «Поиск» → «Искать устройства». Разбудите кольцо нажатием и выберите его в списке.
4. Вкладка «Кольцо»: дождитесь состояния «Готово» и нажмите P02, P12, P13.
5. Нажмите на кольце 1 раз, потом 2 раза, потом 10 раз. Сверьте «Подсчёт по изменениям»
   и поля последнего Q07. Если раскладка не совпала, поправьте индексы в карточке
   «Раскладка полей Q07».
6. Проверьте работу при погасшем экране кольца, «Переподключить», сброс счётчика и смену канала.
7. «Журнал» → «Поделиться». Приложите файл к результатам и отметьте пункты в
   [docs/verification.md](docs/verification.md).

Режим «Имитатор» на вкладке «Поиск» позволяет проверить интерфейс и логику без кольца.
Записи имитатора помечены в журнале как `ИМИТАТОР`.

## Зикры и занятия (этап 2)

- Главный экран: «Поминания» (наборы зикров по порядку), «Один зикр», «Мои зикры», «История»,
  «Кольцо» (диагностика из этапа 1).
- У зикра нет отдельного названия: в списках он подписан транскрипцией, а без неё — самим текстом.
- Занятие считает нажатия кольца. Пока кольцо подключено, экранная кнопка не считает,
  чтобы не было двойного счёта. Без кольца можно нажимать в любом месте экрана.
- Если сбросить счётчик на кольце, текущий зикр в приложении тоже начинается заново.
- Если не нажимать «Отключить», приложение само подключается к последнему кольцу при запуске
  и переподключается после потери связи (через 1, 1, 2, 5, 10, 20, 30 с). Отключить это можно
  на экране «Кольцо», переключатель «Переподключаться автоматически».
- Занятие сохраняется после каждого нажатия. После перезапуска приложения оно продолжается
  с того же места. Незаконченное занятие можно продолжить из «Истории».

## Устройство кода

```
app/src/main/java/app/tasbih/
  protocol/   кодек: временные метки, команды, разбор сообщений (чистый Kotlin)
  ring/       логика: CounterTracker (подсчёт), AckPolicy (P07), RingController (связка)
  ble/        транспорт: GattRingTransport, BleScanner, SimulatedRingTransport
  diag/       журнал и экспорт
  settings/   DataStore
  data/       Room: зикры, последовательности, занятия
  session/    SessionEngine (пункты, перенос остатка), RingCountReconciler, SessionController
  ui/         Compose-экраны
```

Транспорт, кодек и логика подсчёта разделены. Кодек и логика покрыты модульными тестами
в `app/src/test`.
