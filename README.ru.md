<div align="center">

<img src="public/assets/aistudio/ic_launcher_round_c1bef4d7.png" width="128" height="128" alt="ORCA App Icon" />

# ORCA

**Тёмный монохромный видеоклиент для Android (на базе notPipe)**

[English](README.md) / **Русский**

</div>

---

## Обзор

**ORCA** (`applicationId: com.malekhassan.orca`, `namespace: io.github.gohoski.orca`, версия `v1.1.0` / `versionCode 3`) — минималистичный Android-видеоклиент с тёмным монохромным интерфейсом, основанный на проекте [**notPipe**](LICENSE-NOTPIPE) (WTFPL v2) с доработками ORCA под лицензией [**GNU GPL v3.0 (`GPL-3.0-only`)**](LICENSE).

Приложение ориентировано на **Android 7.0 (`minSdk 24`) — `compileSdk / targetSdk 36`**, работает с несколькими бэкендами YouTube (**Invidious**, **yt2009**, **Piped**, **TypeType**, **YtAPILegacy**) со случайной балансировкой и отказоустойчивостью (`Manager`), поддерживает **ORCA Regional Discovery**, **ORCA Shorts**, **арабский язык и RTL-интерфейс**, Scoped Storage и подписанное HTTPS-обновление списка инстансов.

---

## Основные возможности

- **Отказоустойчивый роутинг (`Manager`)**: случайный выбор инстансов, разделение пулов качества (`360p` и `480p+`), исключение недоступных серверов при сетевых ошибках и переключение на резервный снимок (`res/raw/default_instances.json`).
- **ORCA Regional Discovery**: автоопределение страны при первом запуске по HTTPS IP-геолокации (`RegionDetector`, без разрешения GPS), ручной выбор кода страны ISO 3166-1 Alpha-2 (`CountryPickerDialog`), локальный SQLite-кэш и ранжирование на устройстве (`OrcaDatabaseHelper` v2, `RecommendationRanker`).
- **ORCA Shorts**: вертикальный плеер коротких видео (`ShortsActivity`) со строгой проверкой кандидатов (`ShortsDetector`, длительность `<= 180` сек.), автовоспроизведением, предзагрузкой и режимом экономии трафика.
- **Тёмный монохромный интерфейс и 7 разделов настроек**: **Общие**, **Воспроизведение**, **Загрузки**, **Сеть и сервисы**, **Приватность и безопасность**, **Хранилище**, **О приложении**.
- **Scoped Storage и безопасный обмен файлами**: публикация загрузок в `Downloads/ORCA` через `MediaStore.Downloads` на Android 10+ (без разрешений на хранилище) и выдача локальных файлов через `VideoContentProvider` (`content://com.malekhassan.orca.videos/...`).
- **Локализация и RTL**: интерфейс на английском, арабском (полный RTL в `values-ar`), русском, испанском и китайском языках с переключателем языка внутри приложения (`LocaleHelper`).

---

## Безопасность и известные ограничения

- **HTTPS и проверка сертификатов**: устаревший `SSLDisabler` удалён; HTTPS-запросы проверяются системными корневыми сертификатами Android (`res/xml/network_security_config.xml`).
- **Подписанные обновления списка инстансов**: `InstancesUpdater` принимает только `https://`-ссылку (по умолчанию `https://raw.githubusercontent.com/malek-hassan-ashour/ORCA/main/instances.json`), проверяет откреплённую подпись ECDSA P-256 (`SHA256withECDSA`, `.sig`) до разбора JSON, защищает от отката по полю `version`/`timestamp` и отклоняет весь пакет при любом некорректном URL.
- **Cleartext HTTP**: в `network_security_config.xml` по-прежнему разрешён `cleartextTrafficPermitted="true"`, так как часть пользовательских/сообщественных серверов (`yt2009`, `YtAPILegacy`) работает только по `http://`. При попытке входа на `http://`-инстанс `LoginActivity` выводит предупреждение пользователю.
- **Резервное копирование**: `android:allowBackup="false"` запрещает резервное копирование токенов `orca_auth` и кэша подписок `orca_subs`.
- **Тестирование и ключи подписи**: автоматические проверки выполнялись только в JVM/Robolectric (37 `@Test`-методов). Проверка воспроизведения, UI и MediaStore на реальных устройствах не проводилась (`docs/MANUAL_QA.md`). Для удалённых обновлений `instances.json` владелец репозитория должен сгенерировать собственный офлайн-ключ ECDSA P-256 по инструкции в `docs/INSTANCE_SIGNING.md`.

---

## Сборка и тестирование

Требования: **JDK 21**, **Android SDK 36** (`Build Tools 36.0.0`, `ANDROID_SDK_ROOT`), **Gradle 9.3.1** (`./gradlew`).

```bash
# Запуск всех 37 модульных и Robolectric-тестов
./gradlew :app:testDebugUnitTest --no-daemon

# Сборка Debug APK
./gradlew :app:assembleDebug --no-daemon
```

---

## Лицензия и атрибуция

- **Доработки ORCA**: `Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.` ([`LICENSE`](LICENSE)). Авторство отдельных файлов сохранено в заголовках исходного кода.
- **Базовый проект `notPipe`**: лицензия **WTFPL v2** ([`LICENSE-NOTPIPE`](LICENSE-NOTPIPE)).
- **Библиотека `NNJSON` (`cc.nnproject.json`)**: лицензия **MIT** ([`LICENSE-NNJSON`](LICENSE-NNJSON)).
- **Тестовые зависимости (`testImplementation`)**: JUnit 4 (`EPL-1.0`) и Robolectric (`MIT`), не включаются в собираемый APK.

Подробные отчёты: [`NOTICE`](NOTICE), [`ORCA_REPORT.md`](ORCA_REPORT.md), [`CHANGELOG.md`](CHANGELOG.md), [`FIXES_REPORT.md`](FIXES_REPORT.md).