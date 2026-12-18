# GLWARP

Android-клиент и генератор профилей **AmneziaWG 3.1 / 2.0 + Cloudflare WARP + Proton VPN** (Kotlin, Jetpack Compose, Material 3) со встроенным нативным туннельным бэкендом на базе [`amneziawg-go/v3`](https://github.com/amnezia-vpn/amneziawg-go).

![Android](https://img.shields.io/badge/Android-API%2026--35-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-JVM%2017-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![AmneziaWG](https://img.shields.io/badge/AmneziaWG-3.1%20%2F%202.0-1E7E45)
![Proton VPN](https://img.shields.io/badge/Proton%20VPN-Free-6D4AFF)

---

## Скриншоты

<table>
  <tr>
    <td align="center">
      <img src="docs/screenshots/connect.png" width="230" alt="Главный экран подключения GLWARP"/><br/>
      <sub><b>Подключение</b></sub>
    </td>
    <td align="center">
      <img src="docs/screenshots/configs.png" width="230" alt="Список сохранённых профилей"/><br/>
      <sub><b>Конфиги</b></sub>
    </td>
    <td align="center">
      <img src="docs/screenshots/generator.png" width="230" alt="Генератор профилей AmneziaWG"/><br/>
      <sub><b>Создать конфиг</b></sub>
    </td>
  </tr>
  <tr>
    <td align="center">
      <img src="docs/screenshots/settings.png" width="230" alt="Настройки AWG 3.1, мусора и DNS"/><br/>
      <sub><b>Настройки</b></sub>
    </td>
    <td align="center">
      <img src="docs/screenshots/split_apps.png" width="230" alt="Раздельное туннелирование по приложениям"/><br/>
      <sub><b>Приложения для VPN</b></sub>
    </td>
    <td align="center">
      <img src="docs/screenshots/diagnostics.png" width="230" alt="Встроенная диагностика соединения"/><br/>
      <sub><b>Диагностика</b></sub>
    </td>
  </tr>
</table>

---

## Возможности

- **Встроенный AmneziaWG 3.1 VPN (нативный модуль `:tunnel`, `amneziawg-go/v3`)**:
  - Запуск и переключение профилей в одно нажатие с главного экрана, живая статистика сессии (`Время`, `↓ RX`, `↑ TX`, `Handshake`) и фоновое уведомление.
  - Нативная поддержка параметров **AWG 3.1** (`ContentPaddingAddition`, плавающие тайминги `RekeyAfterTime`, `RekeyTimeout`, `RejectAfterTime`, `KeepaliveTimeout`, `MaxHandshakeAttempts`, `DisableCookies`), а также импорт полных профилей с `HeaderProtectionKey` и `RandomTrailers`.
  - Быстрое восстановление при блокировках и DPI:
    - **«Автоподбор порта и SNI»** — последовательно проверяет пары `IP:port + SNI` (начиная с текущего порта и свежего `.ru`-домена) и подтверждает не только `Handshake`, но и реальный HTTPS-трафик (`1.1.1.1/cdn-cgi/trace`) и доступность серверов **Telegram (DC2 / DC5)**.
    - **«Сменить SNI»** — в одно нажатие подставляет новый QUIC-пакет `I1` с российским `.ru`-доменом без сброса ключей и настроек.
    - **«Сменить порт»** (перебор из 54 портов и подсетей WARP) и **«Сменить мусор»**.
  - **Раздельная «умная память» для Wi-Fi и мобильной сети (LTE)**:
    - Удачные эндпоинты (`Verified Seeds`), рабочий `SNI` и 30-минутный cooldown провалившихся SNI/портов хранятся изолированно для **Wi-Fi** и **Мобильной сети**, чтобы `SNI` с домашнего Wi-Fi не залипал на LTE.
    - Запись в «успешные» происходит только после реального приёма трафика (`RX >= 2 KB`), а не по одному `Handshake`.
    - Автоматическая расшифровка и отображение `SNI` из `I1` в карточке активного профиля, списке конфигов и деталях (в том числе для старых и импортированных профилей).
- **Генератор профилей AmneziaWG + WARP**:
  - **2 вариант · QUIC (рекомендуется)** — динамическая маскировка под HTTPS/QUIC-трафик; при создании нового профиля всегда выбирается свежий SNI с приоритетом российских `.ru`-доменов на мобильных сетях (и 70% `.ru` / 30% Cloudflare на Wi-Fi).
  - **1 вариант · Статическая маска** — классический стабильный пресет.
  - **3 вариант · SIP маска** — маскировка под VoIP/SIP-пакеты.
  - **4 вариант · Комби (`I1–I3`)** — комбинированная обфускация с QUIC-пакетом (`I1`), фрагментом заголовка (`I2`) и энтропией `<r 53>` (`I3`) для жёстких DPI-фильтров.
  - **Локальная регистрация ключей WARP**: пара ключей X25519 создаётся локально на устройстве через `KeyPair()`, в официальный `POST https://api.cloudflareclient.com/v0a2158/reg` уходит только публичный ключ (приватный ключ не покидает телефон); при недоступности API срабатывает fallback на 5 резервных зеркал с индикацией источника ключей в UI.
- **Генератор профилей Proton VPN (Free)** через `https://warp-api.cfd`:
  - Переключатель провайдера **`Cloudflare WARP` | `Proton VPN`** в генераторе, гостевая сессия Proton на 24 часа с таймером и кнопкой «Сбросить / Обновить»; сессия, WireGuard-ключ и сертификат сохраняются на устройстве между запусками.
  - Список серверов Proton с фильтром по странам (флаги и русские названия), группировкой по странам и сортировкой по нагрузке (`load%`).
  - Выбор порта Endpoint (`80`, `88`, `123`, `443`, `500`, `1194`, `1224`, `4500`, `4569`, `5060`, `51820`; по умолчанию `51820`) и варианта маскировки AWG (`1`–`4`).
  - Полное переиспользование настроек **AWG 1.0 / 2.0 / 3.0 / 3.1**, QUIC/SIP-масок, MTU, маршрутизации и сплит-туннелирования; конфиги Proton помечаются бейджем **Proton** в истории и подключаются через встроенный туннель или экспортируются как `.conf`.
  - Криптография совместима с `tweetnacl`: Ed25519-пара выводится из 32-байтного seed для PEM-сертификата, а WireGuard-ключ — это `SHA-512(seed)` с clamping. При истечении сессии (`401/403` или `token`/`session` в ответе) кэш сбрасывается с понятным сообщением «Сессия устарела, подключитесь заново».
- **Импорт и экспорт конфигов**:
  - Загрузка своих конфигов (WireGuard / AWG 2.0 / AWG 3.1) из файла `.conf`, вставкой текста или ссылки `wg://`.
  - Экспорт: «Поделиться (.conf)», сохранение в «Загрузки», копирование текста и ссылки `wg://` (с сохранением всех параметров AWG 3.1).
- **Полноценное раздельное туннелирование**:
  - **По приложениям** (работает для любых профилей, включая импортированные `.conf`): режимы «Все», «Исключить выбранные», «Только выбранные» и кнопка **«Исключить РФ-приложения»** в одно нажатие (банки, Госуслуги, маркетплейсы и др., не затрагивая Telegram, WhatsApp, Discord и YouTube).
  - **По сайтам и локальной сети (`Исключить LAN`)**: на **Android 13+ (API 33+)** используется нативный `VpnService.Builder.excludeRoute(IpPrefix)` для локальных сетей и операторского CGNAT (`100.64.0.0/10`) с сохранением полноценного маршрута по умолчанию (`0.0.0.0/0`, `::/0`).
- **Гибкие настройки профиля и интерфейса**:
  - Режимы AWG 3.1 (`Выкл (AWG 2.0)`, `Стандарт 3.1`, `Усиленный 3.1`, `Свой`), профили мусора `Jc / Jmin / Jmax` (`Стандарт`, `Декабрь`, `Большой`, `МГТС/МТС`, `Мин`, `Свой`) с предупреждением при `Jmax >= MTU`.
  - Выбор DNS (`1.1.1.1`, `8.8.8.8`, транзитный пул `4.2.2.1`, DNS с разблокировкой), `MTU` (`1280` / `1360` / `1420`), `IPv6`, `PersistentKeepalive`, собственный `I1` (SNI), выбор сервера (`Стандартный` WARP и серверы `llimonix`).
  - Контекстная справка `?` во всех разделах, темы оформления (системная, светлая, тёмная, Material You) и окно «Наши проекты».
- **Встроенная диагностика**:
  - Проверка сети устройства, косвенный **детектор режима белых списков (БС)** (`1.1.1.1:443` и `8.8.8.8:443` при отключённом VPN), DNS-резолвер, доступность 5 зеркал WARP, туннель и `Handshake`, UDP-эндпоинт, проверка серверов **Telegram (DC2 / DC5)**, а также выходной IP, страна, узел Cloudflare (`colo`) и статус WARP через `cdn-cgi/trace`.

---

## Стек и требования

- **Язык**: Kotlin (JVM 17), Java 17 (модуль `:tunnel`)
- **UI**: Jetpack Compose (BOM `2024.12.01`), Material 3, Material Icons Extended
- **VPN-бэкенд**: локальный модуль `:tunnel` с нативной библиотекой `libwg-go.so` на базе `github.com/amnezia-vpn/amneziawg-go/v3` (`v3.1.20261116`, ABI: `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`)
- **Сеть**: `OkHttp 5.3.0`, Kotlin Coroutines `1.9.0`, Proton API `https://warp-api.cfd` (сессии, серверы, сертификаты)
- **Android SDK**: `minSdk 26`, `targetSdk 35`, `compileSdk 35`

---

## Структура проекта

```text
├── app/src/main/java/com/glwarp/app/
│   ├── MainActivity.kt                  # Точка входа, разрешения VPN/уведомлений, выбор .conf
│   ├── core/
│   │   ├── ConfigGenerator.kt           # Генерация AWG 3.1/2.0 и Proton VPN, ротация портов/SNI и wg://
│   │   ├── ConfigImporter.kt            # Парсинг и валидация .conf и wg://
│   │   ├── DiagnosticsEngine.kt         # Диагностика сети, БС, Telegram DC2/DC5 и Cloudflare trace
│   │   ├── NetworkBucketResolver.kt     # Определение типа сети (Wi-Fi / Мобильная сеть)
│   │   ├── ProtonApiClient.kt           # Proton API: сессия 24ч, серверы, регистрация сертификата
│   │   ├── ProtonKeyGenerator.kt        # Ed25519 (tweetnacl-совместимо) и WireGuard X25519 из seed
│   │   ├── QuicMaskGenerator.kt         # Синтез и расшифровка QUIC Initial (I1 / SNI)
│   │   ├── RussianAppsCatalog.kt        # Поиск приложений и каталог РФ-сервисов
│   │   ├── SplitTunnelRepository.kt     # Загрузка CIDR-списков из assets/split_tunnel_ips.json
│   │   └── WarpApiClient.kt             # Локальная регистрация ключей WARP + fallback на 5 зеркал
│   ├── data/
│   │   ├── ConfigExporter.kt            # Копирование, сохранение в Загрузки, Share Intent
│   │   ├── EndpointStatsRepository.kt   # Изолированная память Wi-Fi/LTE (порты, SNI, cooldown)
│   │   ├── HistoryRepository.kt         # Асинхронное хранение профилей (Dispatchers.IO)
│   │   ├── ProtonSessionRepository.kt   # Асинхронное хранение Proton-сессии, ключа и сертификата
│   │   └── SettingsRepository.kt        # Асинхронное хранение настроек (Dispatchers.IO)
│   ├── model/
│   │   ├── ConfigModels.kt              # Модели настроек, профилей, NetworkBucket, AppBackStack
│   │   └── ProtonModels.kt              # VpnProvider, ProtonServer, сессия и хранилище credentials
│   ├── ui/
│   │   ├── GlwarpApp.kt                 # Корневой Scaffold, 3 вкладки и стек навигации
│   │   ├── components/                  # ConfigResultSheet, ImportConfigSheet, HelpComponents, ProjectsBottomSheet
│   │   ├── screens/                     # ConnectScreen, HistoryScreen, GeneratorScreen, SettingsScreen,
│   │   │                                # DiagnosticsScreen, AppSplitTunnelScreen
│   │   └── theme/                       # Цвета, типографика и Material You тема
│   ├── viewmodel/
│   │   └── GlwarpViewModel.kt           # Единый ViewModel, автоподбор порта+SNI и сценарии VPN
│   └── vpn/
│       ├── AwgConfigSanitizer.kt        # Определение AWG 3.1 и инъекция Excluded/IncludedApplications
│       ├── GlwarpTunnelService.kt       # Foreground Service для уведомления VPN
│       └── GlwarpVpnManager.kt          # Управление GoBackend, статистикой RX>=2KB и уведомлением
├── tunnel/                              # Встроенный Android-модуль бэкенда AmneziaWG 3.1
│   ├── src/main/java/org/amnezia/awg/   # GoBackend (excludeRoute на API 33+ с учётом DNS туннеля), парсер конфигов
│   ├── src/main/jniLibs/                # Скомпилированные libwg-go.so для 4 ABI
│   └── tools/libwg-go/                  # Go-обёртка вокруг amneziawg-go/v3
├── scripts/
│   └── build-libwg-go.ps1               # Скрипт пересборки libwg-go.so через Android NDK
└── docs/screenshots/                    # Скриншоты интерфейса для README
```

---

## Сборка и запуск

```powershell
# Прогнать юнит-тесты и собрать debug APK
.\gradlew.bat testDebugUnitTest assembleDebug

# Установить на подключённое по ADB устройство
adb install -r app\build\outputs\apk\debug\app-debug.apk

# (Опционально) Пересобрать нативную библиотеку libwg-go.so под все ABI (нужны Go и Android NDK)
.\scripts\build-libwg-go.ps1
```

---

## Сообщество и проекты

- Telegram-канал **Generation Liberty**: [t.me/gen_liberty](https://t.me/gen_liberty)
- **GhostNodeVPN**: [t.me/ghostnode_vpnbot](https://t.me/ghostnode_vpnbot)
- **TurnPlus**: [t.me/turnplusbot](https://t.me/turnplusbot)
- Исходный код на GitHub: [github.com/skywhyzer/GLWARP](https://github.com/skywhyzer/GLWARP)
