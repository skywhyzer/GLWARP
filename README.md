# GLWARP

Android-клиент и генератор профилей **AmneziaWG 2.0 + Cloudflare WARP** (Kotlin, Jetpack Compose, Material 3, встроенный VPN на базе [`amneziawg-android`](https://github.com/zaneschepke/amneziawg-android)).

---

## Возможности

- **Встроенный AmneziaWG VPN**:
  - Запуск и переключение профилей в одно нажатие с главного экрана.
  - Живая статистика сессии (`Время`, `↓ RX`, `↑ TX`, `Handshake`) и быстрое восстановление при блокировках: **«Сменить порт»** (перебор из 54 портов и подсетей WARP без потери ключей) и **«Сменить мусор»**.
- **Генератор профилей AmneziaWG + WARP**:
  - **2 вариант · QUIC (рекомендуется)** — динамическая маскировка под HTTPS/QUIC-трафик.
  - **1 вариант · Статическая маска** — классический стабильный пресет.
  - **3 вариант · SIP маска** — маскировка под VoIP/SIP-пакеты.
  - Кэширование и ручное обновление ключей Cloudflare WARP.
- **Импорт и экспорт конфигов**:
  - Загрузка собственных конфигов из файла `.conf`, вставкой текста или ссылки `wg://`.
  - Экспорт: «Поделиться (.conf)», сохранение в «Загрузки», копирование текста и ссылки `wg://` для импорта в сторонние клиенты (например, WgTunnel).
- **Полноценное раздельное туннелирование**:
  - **По приложениям** (работает для любых профилей, включая загруженные `.conf`): режимы «Все», «Исключить выбранные», «Только выбранные» и кнопка **«Исключить РФ-приложения»** в одно нажатие (банки, Госуслуги, маркетплейсы и др., не затрагивая Telegram, WhatsApp, Discord и YouTube).
  - **По сайтам и локальной сети** (`AllowedIPs`): «Исключить LAN» или маршрутизация выбранных сервисов.
- **Гибкие настройки профиля и интерфейса**:
  - Профили мусора `Jc / Jmin / Jmax` (`Стандарт`, `Декабрь`, `Большой`, `МГТС/МТС`, `Мин`, `Свой`).
  - Выбор DNS (`1.1.1.1`, `8.8.8.8`, транзитный `4.2.2.1`, DNS с разблокировкой), `MTU` (`1280` / `1360` / `1420`), `IPv6`, `PersistentKeepalive`, собственный `I1` (SNI), выбор сервера (`Стандартный` WARP и серверы `llimonix`).
  - Контекстная справка `?` во всех разделах и темы оформления (системная, светлая, тёмная, Material You).
- **Встроенная диагностика**:
  - Проверка сети устройства, DNS-резолвера, доступности 5 зеркал выдачи ключей WARP, состояния туннеля и `Handshake`, UDP-эндпоинта, а также выходного IP, страны, узла Cloudflare (`colo`) и статуса WARP через `cdn-cgi/trace`.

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
│   └── WarpApiClient.kt         # Получение и кэширование ключей WARP с зеркал
├── data/
│   ├── ConfigExporter.kt        # Копирование, сохранение в Загрузки, Share Intent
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
