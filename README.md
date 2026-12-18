# GLWARP

Android-клиент и генератор профилей **AmneziaWG 2.0 + Cloudflare WARP** (Kotlin, Jetpack Compose, Material 3, встроенный VPN на базе [`amneziawg-android`](https://github.com/zaneschepke/amneziawg-android)).

---

## Возможности

- **Встроенный AmneziaWG VPN**:
  - Запуск и переключение профилей в одно нажатие с главного экрана.
  - Живая статистика сессии (`Время`, `↓ RX`, `↑ TX`, `Handshake`) и быстрое восстановление при блокировках: **«Автоподбор порта»** (пошаговый перебор до 6 кандидатов из разных подсетей и портов с проверкой UDP и ожиданием живого `Handshake`), **«Сменить порт»** (перебор из 54 портов и подсетей WARP без потери ключей) и **«Сменить мусор»**.
  - **«Умная память» эндпоинтов (`Verified Seeds`)** и запоминание удачного QUIC SNI: подтверждённые по реальному `Handshake` пары `IP:port` и рабочий SNI-домен сохраняются и получают приоритет при следующей генерации и переподборе, а недавно провалившиеся эндпоинты временно пропускаются.
- **Генератор профилей AmneziaWG + WARP**:
  - **2 вариант · QUIC (рекомендуется)** — динамическая маскировка под HTTPS/QUIC-трафик с очищенным пулом SNI (приоритетные домены на Cloudflare и нейтральные/РФ домены без заблокированных адресов).
  - **1 вариант · Статическая маска** — классический стабильный пресет.
  - **3 вариант · SIP маска** — маскировка под VoIP/SIP-пакеты.
  - **4 вариант · Комби (`I1–I3`)** — комбинированная обфускация с коротким QUIC-пакетом (`I1`), фрагментом заголовка (`I2`) и энтропией `<r 53>` (`I3`) для жёстких DPI-фильтров.
  - **Локальная регистрация ключей WARP**: пара ключей X25519 генерируется локально на устройстве через `KeyPair()` и отправляется только публичный ключ на официальный `POST https://api.cloudflareclient.com/v0a2158/reg` (приватный ключ не покидает телефон); при недоступности API выполняется автоматический fallback на 5 резервных зеркал, а источник ключей отображается в UI.
- **Импорт и экспорт конфигов**:
  - Загрузка собственных конфигов из файла `.conf`, вставкой текста или ссылки `wg://`.
  - Экспорт: «Поделиться (.conf)», сохранение в «Загрузки», копирование текста и ссылки `wg://` для импорта в сторонние клиенты (например, WgTunnel).
- **Полноценное раздельное туннелирование**:
  - **По приложениям** (работает для любых профилей, включая загруженные `.conf`): режимы «Все», «Исключить выбранные», «Только выбранные» и кнопка **«Исключить РФ-приложения»** в одно нажатие (банки, Госуслуги, маркетплейсы и др., не затрагивая Telegram, WhatsApp, Discord и YouTube).
  - **По сайтам и локальной сети** (`AllowedIPs`): «Исключить LAN» или маршрутизация выбранных сервисов.
- **Гибкие настройки профиля и интерфейса**:
  - Профили мусора `Jc / Jmin / Jmax` (`Стандарт`, `Декабрь`, `Большой`, `МГТС/МТС`, `Мин`, `Свой`) с предупреждением, если `Jmax >= MTU` (фрагментированный мусор хуже проходит DPI).
  - Выбор DNS (`1.1.1.1`, `8.8.8.8`, расширенный пул транзитных DNS `4.2.2.1, 4.2.2.2, 74.82.42.42, 129.250.35.250, 64.6.64.6`, DNS с разблокировкой), `MTU` (`1280` / `1360` / `1420`), `IPv6`, `PersistentKeepalive`, собственный `I1` (SNI), выбор сервера (`Стандартный` WARP и серверы `llimonix`).
  - Контекстная справка `?` во всех разделах и темы оформления (системная, светлая, тёмная, Material You).
- **Встроенная диагностика**:
  - Проверка сети устройства, косвенный **детектор режима белых списков (БС)** (проверка `1.1.1.1:443` и `8.8.8.8:443` при активной сети и отключённом VPN), DNS-резолвера, доступности 5 зеркал выдачи ключей WARP, состояния туннеля и `Handshake`, UDP-эндпоинта, а также выходного IP, страны, узла Cloudflare (`colo`) и статуса WARP через `cdn-cgi/trace`.

---

## Стек и требования

- **Язык**: Kotlin (JVM 17)
- **UI**: Jetpack Compose (BOM `2024.12.01`), Material 3, Material Icons Extended
- **VPN-бэкенд**: `com.zaneschepke:amneziawg-android:2.3.7`
- **Сеть**: `OkHttp 5.3.0`, Kotlin Coroutines `1.9.0`
- **Android SDK**: `minSdk 26`, `targetSdk 35`, `compileSdk 35`

---

## Структура проекта

```text
app/src/main/java/com/glwarp/app/
├── MainActivity.kt              # Точка входа, разрешения VPN/уведомлений, выбор .conf файлов
├── core/
│   ├── ConfigGenerator.kt       # Генерация AmneziaWG-конфигов, ротация портов и wg://
│   ├── ConfigImporter.kt        # Парсинг и валидация пользовательских .conf и wg://
│   ├── DiagnosticsEngine.kt     # Многошаговая сетевая диагностика и Cloudflare trace
│   ├── QuicMaskGenerator.kt     # Генерация динамической QUIC I1-маски по домену
│   ├── RussianAppsCatalog.kt    # Поиск приложений и каталог РФ-сервисов для исключения
│   ├── SplitTunnelRepository.kt # Загрузка CIDR-списков из assets/split_tunnel_ips.json
│   └── WarpApiClient.kt         # Локальная регистрация ключей WARP в Cloudflare API + fallback на зеркала
├── data/
│   ├── ConfigExporter.kt        # Копирование, сохранение в Загрузки, Share Intent
│   ├── EndpointStatsRepository.kt # Память рабочих эндпоинтов (Verified Seeds) и удачного SNI
│   ├── HistoryRepository.kt     # Асинхронное хранение истории конфигов (Dispatchers.IO)
│   └── SettingsRepository.kt    # Асинхронное хранение настроек (Dispatchers.IO)
├── model/
│   └── ConfigModels.kt          # Модели настроек, конфигов, маршрутов AppBackStack, диагностики
├── ui/
│   ├── GlwarpApp.kt             # Корневой Scaffold, 3 вкладки и стек навигации
│   ├── components/              # ConfigResultSheet, ImportConfigSheet, HelpComponents
│   ├── screens/                 # ConnectScreen, HistoryScreen, GeneratorScreen, SettingsScreen,
│   │                            # DiagnosticsScreen, AppSplitTunnelScreen
│   └── theme/                   # Цвета, типографика и Material You тема
├── viewmodel/
│   └── GlwarpViewModel.kt       # Единый ViewModel для UI-состояния и сценариев
└── vpn/
    ├── AwgConfigSanitizer.kt    # Очистка AWG 3.x ключей и инъекция Excluded/IncludedApplications
    ├── GlwarpTunnelService.kt   # Foreground Service для уведомления VPN
    └── GlwarpVpnManager.kt      # Управление GoBackend, статистикой и уведомлением
```

---

## Сборка и запуск

```powershell
# Прогнать юнит-тесты и собрать debug APK
.\gradlew.bat testDebugUnitTest assembleDebug

# Установить на подключённое по ADB устройство
adb install -r app\build\outputs\apk\debug\app-debug.apk
```
