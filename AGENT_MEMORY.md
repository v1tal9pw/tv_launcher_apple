# AGENT_MEMORY.md — Памятка агента для форка `v1tal9 TV Launcher`

Этот файл автоматически подключается через `GEMINI.md` и `CLAUDE.md` и хранит все важные правила, предпочтения владельца и архитектурные особенности личного форка, чтобы ничего не терялось между сессиями и сжатиями контекста.

## 1. Проект и окружение

- **Репозиторий:** `https://github.com/v1tal9pw/tv_launcher_apple.git` (ветка `main`).
- **Приложение:** `launcher/` — пакет `com.gathin.tvhome`, чистая Java (без Kotlin), `minSdk 26`, `targetSdk 34`, AndroidX `RecyclerView` и `DynamicAnimation`.
- **Целевой ТВ:** **TCL C6K (Google TV 14)**.
- **Локальный эмулятор:** `emulator-5554` (`1920×1080`, `320 dpi`, Android TV 14).
- **ОС разработки:** Windows, PowerShell 5.1 — команды разделять через `;` (никогда не `&&`).

## 2. Главные правила владельца (НЕ НАРУШАТЬ)

1. **Не обновлять эмулятор автоматически при выгрузке релиза.** Владелец сам проверяет OTA-обновление на эмуляторе (*Настройки → О лаунчере → Обновление системы*). Ставить APK на эмулятор через `adb install` только по прямой просьбе.
2. **Не ставить блокировки/защиты для эмулятора** (например, в `LocalAdbClient` и «Системной очистке» функции должны работать и на эмуляторе, и на реальном ТВ).
3. **Отвечать кратко и по делу на русском языке**, с кликабельными ссылками на файлы и символы.
4. **Не опрашивать `api.github.com` в цикле без токена** — на IP действует жёсткий лимит 60 запросов/час (`HTTP 403 rate limit`). Проверять публикацию релиза через GitHub Releases CDN:
   - `https://github.com/v1tal9pw/tv_launcher_apple/releases/latest/download/latest.json`
   - `https://github.com/v1tal9pw/tv_launcher_apple/releases/download/v<N>/latest.json`
5. **Безопасная системная очистка:** без `am kill-all`, без безлимитного `pm trim-caches`, без `force-stop` системных (`FLAG_SYSTEM`) пакетов; Play Store (`com.android.vending`) в списке защищённых.
6. **Не коммитить секреты и личные данные:** никаких реальных LAN IP (только `<tv ip>` или `192.168.1.50`), путей с именем пользователя ОС, Wi-Fi имён, аккаунтов, серийников и APK.

## 3. Чек-лист каждого релиза

При каждой выгрузке новой версии (`v<N>`) обновить **все 4 места**:
1. `launcher/app/build.gradle` — увеличить `versionCode <N>` и обновить `versionName` (для тестовых сборок суффикс `-test`, для стабильных — чистый номер вроде `3.75`).
2. `launcher/RELEASES.md` — добавить блок `## TCL C6K — v<N> (<versionName>)` **в самом верху** файла (его автоматически вырезает `.github/workflows/personal-tv-release.yml` для GitHub Release и `latest.json`).
3. `launcher/app/src/main/res/values-ru/features.xml` — обновить строку `installed_changes`.
4. `launcher/app/src/main/res/values/features.xml` — обновить строку `installed_changes`.

**Перед коммитом и пушем обязательно прогнать:**
- В `launcher/`: `.\gradlew.bat testReleaseUnitTest lintRelease assembleRelease --console=plain`
- 0 ошибок тестов, 0 ошибок Android Lint.
- Размер `launcher/app/build/outputs/apk/release/app-release.apk` строго `< 1,835,008` байт (`1792 KB`).

**Публикация:**
- Коммит в `main` + аннотированный тег `git tag -a v<N> -m "TV Home v<N> (<versionName>)"` + `git push origin main ; git push origin v<N>`.
- `.github/workflows/personal-tv-release.yml` сам соберёт, подпишет ключом из `TVHOME_DEBUG_KEYSTORE_B64`, проверит размер/сертификат и опубликует `tvhome-<N>.apk` + `latest.json`.
- Дождаться, пока редирект `releases/latest/download/latest.json` укажет на `/v<N>/latest.json` (CDN обновляется ~1–2 минуты).

## 4. Ключевая архитектура и грабли, о которых помнить

- **Обновления (`ReleaseUpdater.java`, `BootUpdateReceiver.java`, `UpdateActivity.java`):**
  - Основной источник — `releases/latest/download/latest.json` через GitHub CDN (без лимита API, строгая проверка HTTPS-редиректов на `github.com` / `*.githubusercontent.com`, SHA-256 и размера).
  - Резерв — `api.github.com` с `If-None-Match` (`ETag` → `304 Not Modified`).
  - `ReleaseUpdater` игнорирует `prerelease: true`, поэтому тестовые сборки публикуются обычным тегом `v<N>`.
  - При ошибке ручной проверки выводится причина через `ReleaseUpdater.describeError` (`timeout`, `DNS`, `SSL`, HTTP-код).
  - Фоновая проверка срабатывает при включении ТВ (`BOOT_COMPLETED`, `ACTION_SCREEN_ON`, автоповтор при появлении сети, дебаунс 15 с), на Home показывается мягкая плашка один раз на версию.
- **Обои и превью (`SceneFiles.java`, `PersonalWallpapers.java`, `WallpaperPlayer.java`, `HomePreviewView.java`, `FeatureSettingsActivity.java`):**
  - Видеообои `coast-video` (`coast-motion.mp4`) удалены в `v81` — не возвращать.
  - Встроенные 4K-сцены (`.webp` в `assets/scenes/`) можно удалять поштучно (`deleted_scenes` в `FeaturePreferences`) и восстанавливать кнопкой «Восстановить встроенные обои».
  - В `HomePreviewView` декодирование обоев идёт в отдельном потоке `WALLPAPER_LOADER` (через `ImageDecoder` на API 28+ с учётом EXIF), а `WallpaperPlayer.resolvePreviewFile` / `selectCurrent` синхронизируют превью и ротацию «Мои фото».
  - Ночное автозатемнение (`+20%` после заката) настраивается в `FeatureSettingsActivity` и применяется в `WallpaperPlayer` / `VideoWallpaper`.
- **Графика и UI (`AppAdapter.java`, `TileSheenDrawable.java`, `LiquidGlassIconDrawable.java`, `QuickSettingsPanel.java`, `NowPlayingController.java`, `SleepTimer.java`, `SettingsBackup.java`):**
  - Иконки и баннеры грузятся в `xxxhdpi` (`640 dpi`), включены GPU-мипмапы (`setHasMipMap(true)`), лимит кастомных баннеров `1024 px`, глиф Spotify `320 px`.
  - Включены 3D-наклон + блик на выбранной плитке, карточка «Сейчас играет», живые подписи плиток панели (`Wi-Fi`, `Bluetooth`, RAM), «Таймер сна» (`15–90 мин`), «Остановить приложение» в долгом меню плитки и бэкап/восстановление настроек в JSON.
  - В панели управления (`QuickSettingsPanel`) иконки оформлены как прозрачные стеклянные орбы iOS 26 Liquid Glass (`LiquidGlassIconDrawable` + `ic_cc_*.xml`), которые подсвечиваются цветом **только при включении** (`Wi-Fi`, `Bluetooth`, `Таймер сна`); плитки логично сгруппированы отступами без текстовых заголовков и рамок разделов.
- **Ограничения JVM-тестов и Lint:**
  - В `testImplementation` только `junit:junit` — нет реального `org.json` и `android.os.Looper`. Не инициализировать `new Handler(Looper.getMainLooper())` в `static`-полях (делать лениво) и выносить тестируемую логику в чистые Java-методы.
  - Для вызовов с `MissingPermission` (Bluetooth и др.) ловить `SecurityException` отдельным `catch`, не объединять в `SecurityException | RuntimeException` (Android Lint ругается на multi-catch).

## 5. Текущее состояние

- **Последний опубликованный релиз:** `v88` (`3.82`) — добавлена фоновая автоматизация VPN (`VpnAutomation.java`, *Настройки → Система → Автоматизация VPN*): тихое фоновое включение/выключение без открытия UI клиента (полная поддержка `INCY` `llc.itdev.incy` через `CONNECT`/`DISCONNECT`, а также `NekoBox`, `Clash Meta`, `FlClash`, `v2RayTun`, `v2rayNG`, `Happ`, `V2Box`, `olcng`, `Exclave`, `husi`, с авто-фолбэком на локальный ADB), авто-включение при запуске выбранных приложений (YouTube и др.) и авто-отключение через 2.5 с после выхода (не трогая ручной VPN); кнопка VPN в панели управления (на Home и в `RemoteControlOverlay`) переключает VPN в фоне, а удержание OK открывает сам VPN-клиент.
- **Обновляй этот раздел** после каждого важного изменения или нового правила владельца.
