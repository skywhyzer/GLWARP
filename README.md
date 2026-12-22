# GLWARP

Android-клиент и менеджер **своих VPS-серверов (AmneziaWG 3.1)**, а также генератор профилей **Cloudflare WARP** и **Proton VPN** (Kotlin, Jetpack Compose, Material 3) со встроенным нативным туннельным бэкендом на базе [`amneziawg-go/v3`](https://github.com/amnezia-vpn/amneziawg-go).

![Android](https://img.shields.io/badge/Android-API%2026--35-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-JVM%2017-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![AmneziaWG](https://img.shields.io/badge/AmneziaWG-3.1%20%2F%202.0-1E7E45)
![Proton VPN](https://img.shields.io/badge/Proton%20VPN-Free-6D4AFF)

---

## Возможности

- **Свой сервер (VPS · AmneziaWG 3.1) — основной режим работы**:
  - **Автоматическое развёртывание по SSH** (`VpsDeployScreen`) и ручная команда через скрипт [`scripts/install-awg31.sh`](scripts/install-awg31.sh) (автоматически встраивается в APK). Поднимается защищённый **HTTPS API v3** с Bearer-токеном и опциональным pinning по SHA-256 отпечатку TLS-сертификата.
  - **Отдельная вкладка «Сервер»** (`SelfHostedServerScreen`) в нижней навигации с 4 разделами:
    - **Обзор** — статус служб (`AWG`, `Nginx`, блоклист), копируемый внешний IP, активный UDP-порт / `port-hopping`, метрики (`Аптайм`, `Нагрузка`, `Активные пиры`, `Handshake`), быстрые действия 2×2, трафик (`Сегодня` / `Месяц` / `Всего`) с месячным лимитом, краткий статус AI-прокси и баннер доступного обновления API.
    - **AI-прокси** — прозрачный прокси для **Gemini, ChatGPT, Claude** и произвольных доменов на базе **Psiphon + sing-box TPROXY**:
      - точная проверка доступности Gemini (`generativelanguage.googleapis.com` + fallback `gemini.google.com/app`), OpenAI (`api.openai.com`) и Claude (`api.anthropic.com`) как **напрямую с VPS**, так и **через выход Psiphon** (без ложных срабатываний на `429 /sorry/` от Google Search и устаревшие RU-геобазы);
      - честная карточка вердикта (не сообщает об ошибке, если Gemini работает напрямую или через активный AI-прокси);
      - выбор страны выхода (с флагами, сгруппированными по Европе и другим регионам), пресетов сервисов до и после установки, своих доменов, мгновенный переключатель и смена IP выхода;
      - защита от blackhole трафика при сбое `sing-box` (`BindsTo=sing-box.service` в `warp-tproxy.service`, `meta nfproto ipv4` в `tproxy.nft`, `rp_filter=2`).
    - **Устройства** — список пиров с поиском, созданием новых конфигов (QR-код, `.conf`, `wg://`, импорт в GLWARP, «Поделиться»), бейджем **«Это устройство»**, переименованием (с проверкой дубликатов) и безопасным меню действий (`⋮`).
    - **Настройки** — смена UDP-порта и `port-hopping` диапазона (`1024–65535`) с **автосинхронизацией локального профиля** и переподключением, безопасное **обновление API до v3 по SSH** (без сброса `awg0`, пиров, токена и TLS-сертификата), форма параметров API и просмотр/копирование параметров AWG 3.1.
  - **Навигация на 4 вкладки**: `Подключение` · `Сервер` · `Локации` · `Настройки`.
- **Встроенный AmneziaWG 3.1 VPN (нативный модуль `:tunnel`, `amneziawg-go/v3`)**:
  - Запуск и переключение профилей в одно нажатие с главного экрана, живая статистика сессии (`Время`, `↓ RX`, `↑ TX`, `Handshake`) и фоновое уведомление.
  - Нативная поддержка параметров **AWG 3.1** (`ContentPaddingAddition`, таймеры `RekeyAfterTime`, `RekeyTimeout`, `RejectAfterTime`, `KeepaliveTimeout`, `MaxHandshakeAttempts`), а также импорт профилей с `HeaderProtectionKey` и `RandomTrailers`.
  - **Строгий валидатор AWG-конфигов** (`AwgConfigValidator`) до генерации, импорта и применения в туннеле.
  - **Восстановление при блокировках и DPI**: «Автоподбор порта и SNI», «Сменить SNI / порт / мусор» с обновлением профиля на месте, прогрессивный backoff (`15 → 30 → 60 → 120 с → пауза`), устойчивость idle-туннелей (без ложного разрыва при `txDelta == 0`), **«умная память»** отдельно для Wi-Fi и мобильной сети.
- **Экран «Локации» (`LocationsScreen`)**:
  - Единое переключение между **Cloudflare WARP**, **Proton VPN** и **своими VPS-серверами**.
  - **Сканер эндпоинтов WARP** (`WarpScannerScreen`) для поиска быстрых и рабочих IP:порт.
- **Генератор профилей AmneziaWG + Cloudflare WARP**:
  - Варианты обфускации: `Статическая маска`, `QUIC` (рекомендуется), `SIP`, `Комби (I1–I3)`.
  - Локальная генерация ключей X25519 (приватный ключ не покидает устройство) с fallback на 5 резервных зеркал при недоступности официального API.
- **Генератор профилей Proton VPN (Free)** через `https://warp-api.cfd`:
  - Гостевая сессия на 24 часа с кэшированием на устройстве, список серверов с флагами, сортировка по нагрузке, выбор порта и маскировки AWG.
- **Импорт и экспорт конфигов**:
  - Загрузка `.conf`, вставка текста или ссылки `wg://` с валидацией; экспорт в файл, буфер обмена, «Поделиться» и `wg://`.
- **Полноценное раздельное туннелирование**:
  - **По приложениям**: режимы «Все», «Исключить выбранные», «Только выбранные» и пресет **«Исключить РФ-приложения»** (не затрагивая Telegram, WhatsApp, Discord и Google-сервисы).
  - **По подсетям (`roscomvpn-geoip`) и LAN**: на **Android 13+ (API 33+)** нативное исключение через `VpnService.Builder.excludeRoute(IpPrefix)` для локальных сетей, CGNAT и российских/белорусских подсетей.
- **Встроенная диагностика и обновления**:
  - Честный детектор режима белых списков (БС), проверка DNS, зеркал WARP, Telegram (DC2/DC4/DC5), выходного IP и **провайдер-зависимое определение страны выхода** (`resolveExitCountryForProvider`) — для европейского VPS с устаревшим `loc=RU` учитывается зарубежный узел Cloudflare (`colo`).
  - Встроенная проверка и установка **обновлений приложения из GitHub Releases** (`GitHubUpdateClient`, `UpdateApkInstaller`).
  - Гибкие настройки тем (системная, светлая, тёмная, Material You) и встроенная справка `?` по всем разделам.

---

## Стек и требования

- **Язык**: Kotlin (JVM 17), Java 17 (модуль `:tunnel`)
- **UI**: Jetpack Compose (BOM `2024.12.01`), Material 3, Material Icons Extended
- **VPN-бэкенд**: локальный модуль `:tunnel` с нативной библиотекой `libwg-go.so` на базе `github.com/amnezia-vpn/amneziawg-go/v3` (`v3.1.20261116`, ABI: `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`)
- **Сеть и SSH**: `OkHttp 5.3.0`, Kotlin Coroutines `1.9.0`, `JSch` (SSH-деплой и обновление API), Proton API `https://warp-api.cfd`
- **Серверная часть**: `scripts/install-awg31.sh` (Ubuntu/Debian, AmneziaWG 3.1, Nginx HTTPS API v3, `glwarp-monitor.py`, опциональный Psiphon + sing-box TPROXY)
- **Android SDK**: `minSdk 26`, `targetSdk 35`, `compileSdk 35`

---

## Структура проекта

```text
├── app/src/main/java/com/glwarp/app/
│   ├── MainActivity.kt                  # Точка входа, разрешения VPN/уведомлений, выбор .conf
│   ├── core/
│   │   ├── AwgConfigValidator.kt        # Строгая валидация AWG-параметров, MTU и I1–I5
│   │   ├── ConfigGenerator.kt           # Генерация AWG 3.1/2.0 и Proton VPN, ротация портов/SNI и wg://
│   │   ├── ConfigImporter.kt            # Парсинг и валидация .conf и wg://
│   │   ├── DiagnosticsEngine.kt         # Диагностика сети, БС, DNS/Telegram и resolveExitCountryForProvider
│   │   ├── GitHubUpdateClient.kt        # Проверка релизов и загрузка APK с GitHub
│   │   ├── NetworkBucketResolver.kt     # Определение типа сети (Wi-Fi / Мобильная сеть)
│   │   ├── ProtocolMaskGenerator.kt     # Маскировка STUN / DNS / протоколов
│   │   ├── ProtonApiClient.kt           # Proton API: сессия 24ч, серверы, регистрация сертификата
│   │   ├── ProtonKeyGenerator.kt        # Ed25519 (tweetnacl-совместимо) и WireGuard X25519 из seed
│   │   ├── QuicMaskGenerator.kt         # Синтез и расшифровка QUIC Initial (I1 / SNI)
│   │   ├── ResilientDns.kt              # Отказоустойчивый DNS-резолвер
│   │   ├── RussianAppsCatalog.kt        # Поиск приложений и каталог РФ-сервисов
│   │   ├── ServerApiClient.kt           # HTTPS API v3 клиент своего VPS (IPv4-first, pinning, AI-прокси)
│   │   ├── SettingsTunerEngine.kt       # Мастер подбора рабочих рецептов под сеть
│   │   ├── SplitTunnelRepository.kt     # Загрузка CIDR-списков из assets/split_tunnel_ips.json
│   │   ├── TlsSplitSocketFactory.kt     # Фрагментация TLS ClientHello
│   │   ├── UpdateApkInstaller.kt        # Установка скачанного APK-обновления
│   │   ├── VpsDeployEngine.kt           # SSH-деплой VPS и обновление API без сброса туннеля
│   │   ├── WarpApiClient.kt             # Локальная регистрация ключей WARP + fallback на 5 зеркал
│   │   └── WarpEndpointScanner.kt       # Сканер быстрых эндпоинтов Cloudflare WARP
│   ├── data/
│   │   ├── ConfigExporter.kt            # Копирование, сохранение в Загрузки, Share Intent
│   │   ├── EndpointStatsRepository.kt   # Изолированная память Wi-Fi/LTE (порты, SNI, cooldown)
│   │   ├── HistoryRepository.kt         # Асинхронное хранение и in-place обновление профилей
│   │   ├── ProtonSessionRepository.kt   # Асинхронное хранение Proton-сессии, ключа и сертификата
│   │   ├── RoscomGeoIpRepository.kt     # Загрузка и кэш подсетей roscomvpn-geoip
│   │   ├── SelfHostedServerRepository.kt# Зашифрованное (Keystore) асинхронное хранение API VPS
│   │   └── SettingsRepository.kt        # Асинхронное хранение настроек (Dispatchers.IO)
│   ├── model/
│   │   ├── ConfigModels.kt              # Модели настроек, профилей, AppRoute, AppBackStack
│   │   ├── CountryCatalog.kt            # Страны, города, флаги и русские названия
│   │   ├── ProfilePresentation.kt       # Заголовки/подзаголовки профилей (флаги, ☁️ WARP)
│   │   ├── ProtonModels.kt              # VpnProvider, ProtonServer, сессия и credentials
│   │   ├── SelfHostedServerModels.kt    # Модели VPS API v3, AI-прокси и resolveAiProxyVerdict
│   │   ├── TunerModels.kt               # Модели мастера подбора настроек
│   │   ├── UpdateModels.kt              # Модели проверки и установки обновлений
│   │   ├── VpsDeployModels.kt           # Модели SSH-развёртывания VPS
│   │   └── WarpScannerModels.kt         # Модели сканера эндпоинтов WARP
│   ├── ui/
│   │   ├── GlwarpApp.kt                 # Корневой Scaffold, 4 вкладки и стек навигации
│   │   ├── components/                  # ConfigResultSheet, GlwarpChips, HelpComponents,
│   │   │                                # ImportConfigSheet, ProjectsBottomSheet,
│   │   │                                # SelfHostedServerComponents, VpnLogSheet
│   │   ├── screens/                     # ConnectScreen, SelfHostedServerScreen, LocationsScreen,
│   │   │                                # VpsDeployScreen, WarpScannerScreen, SettingsScreen,
│   │   │                                # SettingsTunerScreen, DiagnosticsScreen, AppSplitTunnelScreen
│   │   └── theme/                       # Цвета, GlwarpTokens, типографика и Material You тема
│   ├── viewmodel/
│   │   └── GlwarpViewModel.kt           # Единый ViewModel, управление сервером, автоподбор и VPN
│   └── vpn/
│       ├── AwgConfigSanitizer.kt        # Правка параметров конфига, split apps и извлечение ключей
│       ├── GlwarpTunnelService.kt       # Foreground Service для уведомления VPN
│       ├── GlwarpVpnManager.kt          # Управление GoBackend, восстановление, ротация и уведомления
│       ├── TunnelHealthTracker.kt       # Детектор зависаний и AutoRecoveryBackoff
│       └── VpnLogStore.kt               # Журнал событий VPN с маскировкой секретов
├── tunnel/                              # Встроенный Android-модуль бэкенда AmneziaWG 3.1
│   ├── src/main/java/org/amnezia/awg/   # GoBackend (excludeRoute на API 33+ с учётом DNS), парсер
│   ├── src/main/jniLibs/                # Скомпилированные libwg-go.so для 4 ABI
│   └── tools/libwg-go/                  # Go-обёртка вокруг amneziawg-go/v3
└── scripts/
    ├── install-awg31.sh                 # Установщик AWG 3.1 VPS, API v3 и AI-прокси
    ├── build-libwg-go.ps1               # Пересборка libwg-go.so через Android NDK
    └── generate_icons.py                # Генерация иконок приложения
```

---

## Сборка и запуск

```powershell
# Прогнать юнит-тесты и собрать release APK (подписывается через локальный keystore.properties)
.\gradlew.bat testDebugUnitTest assembleRelease

# Установить на подключённое по ADB устройство
adb install -r app\build\outputs\apk\release\app-release.apk

# (Опционально) Пересобрать нативную библиотеку libwg-go.so под все ABI (нужны Go и Android NDK)
.\scripts\build-libwg-go.ps1
```

---

## Сообщество и проекты

- Telegram-канал **Generation Liberty**: [t.me/gen_liberty](https://t.me/gen_liberty)
- **GhostNodeVPN**: [t.me/ghostnode_vpnbot](https://t.me/ghostnode_vpnbot)
- **TurnPlus**: [t.me/turnplusbot](https://t.me/turnplusbot)
- Исходный код на GitHub: [github.com/skywhyzer/GLWARP](https://github.com/skywhyzer/GLWARP)
