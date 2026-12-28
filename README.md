<div align="center">

<img src="ico.png" width="96" alt="GLWARP" />

# GLWARP

**Личный менеджер AmneziaWG 3.1 VPS, VLESS / `WARP → VLESS`, Cloudflare WARP и Proton VPN для Android**

[![Android](https://img.shields.io/badge/Android-8.0%E2%80%9315_(API_26%E2%80%9335)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-JVM_17-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![AmneziaWG](https://img.shields.io/badge/AmneziaWG-3.1_%2F_2.0-1E7E45?style=for-the-badge)](https://github.com/amnezia-vpn/amneziawg-go)
[![sing-box](https://img.shields.io/badge/sing--box-VLESS_%2F_Cascade-0F766E?style=for-the-badge)](https://github.com/SagerNet/sing-box)
[![Releases](https://img.shields.io/badge/GitHub-Releases-181717?style=for-the-badge&logo=github&logoColor=white)](https://github.com/skywhyzer/GLWARP/releases)

[🖥️ Свой сервер](#-управление-своим-сервером) · [🔀 VLESS и каскад](#-vless-и-каскад-warp--vless) · [🤖 AI-прокси](#-как-работает-сервер-и-ai-прокси) · [🛡️ Обход DPI](#-обход-dpi-и-amneziawg-31) · [✂️ Сплит-туннель](#️-раздельное-туннелирование) · [⚡ Быстрый старт](#-быстрый-старт) · [🔨 Сборка](#-сборка-и-установка)

</div>

---

## ✨ Четыре режима в одном приложении

| Режим | Назначение | Ключевые фишки |
| :--- | :--- | :--- |
| 🖥️ **Свой VPS (AWG 3.1)** | **Основной режим** — личный сервер без чужих лимитов | SSH-деплой из приложения, API v3, устройства и QR, AI-прокси для Gemini/ChatGPT/Claude, ротация портов |
| 🔀 **VLESS · Каскад** | Подписки `vless://` напрямую или поверх WARP | Переключатель `Обычный VLESS` / `WARP → VLESS`, выбор WARP-моста, пинг всех узлов, изолированный процесс `:glbox` (`sing-box`) |
| ☁️ **Cloudflare WARP** | Быстрый бесплатный профиль на каждый день | Локальная генерация ключей X25519, 5 резервных зеркал, сканер эндпоинтов |
| 🛡️ **Proton VPN (Free)** | Гостевой профиль с выбором страны | Сессия на 24 часа, список серверов с нагрузкой, маскировка AWG 3.1 |

> 🧭 Нижняя навигация состоит из **4 вкладок**: **Подключение** · **Сервер** · **Локации** · **Настройки** (раздел **VLESS · Каскад** открывается из карточки выбора маршрута на главном экране).

---

## 🔀 VLESS и каскад `WARP → VLESS`

Встроенный клиент VLESS работает на базе **`sing-box`** в отдельном изолированном процессе `:glbox` (`libglbox.so` + AIDL IPC через `GlBoxVpnService` и `GlBoxControlService`).

- **Подписки и ссылки:** импорт URL-подписок (с отображением трафика и даты обновления) и ручных ссылок `vless://`, быстрое обновление и удаление подписок.
- **Два режима маршрута:**
  - **Обычный VLESS** — прямое подключение к выбранному узлу.
  - **`WARP → VLESS`** — каскад через входной мост Cloudflare WARP (AmneziaWG), когда провайдер ограничивает хостинг VLESS по ASN или DPI. Если WARP-профилей ещё нет, мост создаётся автоматически.
- **Проверка задержки:** пинг отдельного узла или всех серверов сразу с цветовой индикацией в списке.
- **Изоляция ядра:** нативная библиотека `libglbox.so` (`arm64-v8a`, `armeabi-v7a`) вынесена в процесс `:glbox`, чтобы не мешать основному UI и туннелю AmneziaWG.

---

## 🖥️ Управление своим сервером

Управление VPS вынесено в отдельную вкладку **«Сервер»** — всё нужное под рукой, без перегруженных шторок и лишних переходов.

| Вкладка | Что внутри |
| :--- | :--- |
| 📊 **Обзор** | Статус служб (`AWG`, `Nginx`, блоклист), копируемый IP, UDP-порт / `port-hopping`, метрики (`Аптайм`, `Нагрузка`, `Пиры`, `Handshake`), быстрые действия 2×2, трафик с месячным лимитом и краткий статус AI-прокси |
| 🤖 **AI-прокси** | Честная диагностика доступности **Gemini / ChatGPT / Claude** напрямую и через Psiphon, выбор страны выхода с флагами (`Европа` / `Другие регионы`), пресеты сервисов, свои домены, переключатель и смена IP |
| 📱 **Устройства** | Создание новых конфигов (**QR-код**, `.conf`, `wg://`, импорт в GLWARP, «Поделиться»), поиск, бейдж **«Это устройство»**, переименование и безопасное меню действий (`⋮`) |
| ⚙️ **Настройки** | Смена UDP-порта и `port-hopping` (`1024–65535`) с **автосинхронизацией локального профиля**, обновление **API v3 по SSH**, параметры API и копирование конфига AWG 3.1 |

> [!TIP]
> **Безопасное обновление существующего сервера:** кнопка **«Обновить API до v3 по SSH»** во вкладке **Сервер → Настройки** (или баннер в **Обзоре**) обновляет только `glwarp-api`, `glwarp-monitor` и модуль AI-прокси — интерфейс `awg0`, пиры, токен и TLS-сертификат остаются нетронутыми.

---

## 🧭 Как работает сервер и AI-прокси

```mermaid
flowchart LR
    Phone["📱 GLWARP (Android)"] -->|"🔒 AWG 3.1 (UDP / Port-Hopping)"| Vps["🖥️ Твой VPS (awg0)"]
    Vps -->|"🔀 sing-box TPROXY"| Split{"Маршрутизация"}
    Split -->|"Обычные сайты"| Direct["🌍 Интернет напрямую"]
    Split -->|"Gemini / ChatGPT / Claude"| Psiphon["✨ Psiphon SOCKS5 (NL / DE / US)"]
    Psiphon --> Ai["🤖 ИИ-сервисы без гео-блоков"]

    Mgmt["📱 Вкладка «Сервер»"] -->|"🔐 HTTPS API v3 (TLS Pin)"| Api["⚙️ Nginx + glwarp-api"]
    Api --> Vps
```

- **Точная проверка ИИ вместо ложных тревог:** `API v3` проверяет реальную гео-блокировку `generativelanguage.googleapis.com` (fallback `gemini.google.com/app`), `api.openai.com` и `api.anthropic.com` — отдельно **напрямую с VPS** и **через выход Psiphon**. Обычный `429 /sorry/` на `google.com/search` и устаревшая метка `RU` в гео-базе больше не ломают статус.
- **Защита от обрыва VPN при сбое прокси:** `warp-tproxy.service` привязан к `sing-box` через `BindsTo=sing-box.service` — если `sing-box` остановится, правила `TPROXY` снимутся автоматически и обычный трафик не зависнет.
- **Открытые серверные компоненты:** `sing-box` и `psiphon-tunnel-core` скачиваются напрямую на VPS во время установки (в APK бинарники не вшиваются).

---

## 🛡️ Обход DPI и AmneziaWG 3.1

Встроенный нативный модуль `:tunnel` работает на базе [`amneziawg-go/v3`](https://github.com/amnezia-vpn/amneziawg-go) (`libwg-go.so` для `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`).

| Пресет маскировки | Описание |
| :--- | :--- |
| **QUIC** *(рекомендуется)* | Динамический пакет Initial под HTTPS/QUIC с выбором SNI |
| **Статическая маска** | Классический стабильный профиль обфускации |
| **SIP маска** | Маскировка под голосовой VoIP/SIP-трафик |
| **Комби (`I1–I3`)** | Многопакетная обфускация для жёстких DPI-фильтров |

- **Строгий валидатор (`AwgConfigValidator`)** — проверяет `Jc`, `Jmin/Jmax`, размеры `I1–I5`, `S1–S4`, таймеры и `MTU` до запуска туннеля.
- **Правка на месте** — смена `SNI`, порта и мусора обновляет текущий профиль без создания дублей.
- **Умное авто-восстановление** — прогрессивный backoff (`15 → 30 → 60 → 120 с → пауза`), устойчивость idle-туннелей без `keepalive` и отдельная память рабочих эндпоинтов для **Wi-Fi** и **мобильной сети**.
- **Импорт и экспорт** — `.conf`, вставка текста, ссылки `wg://`, сохранение в «Загрузки» и отправка через «Поделиться».

---

## ✂️ Раздельное туннелирование

| Уровень | Как работает |
| :--- | :--- |
| 📱 **По приложениям** | Режимы «Все», «Исключить выбранные», «Только выбранные» + пресет **«Исключить РФ-приложения»** (не трогает Telegram, WhatsApp, Discord и Google-сервисы) |
| 🌐 **По подсетям и LAN** | На **Android 13+** нативное исключение через `VpnService.Builder.excludeRoute(IpPrefix)` для локальных сетей, CGNAT и базы **`roscomvpn-geoip`** (РФ/РБ) |

---

## 🩺 Диагностика и инструменты

- 🔍 **Детектор белых списков (БС)** — честно различает отсутствие интернета, полный БС, частичную фильтрацию и норму (при отключённом VPN).
- 🔐 **Надёжная диагностика API VPS** — разворачивает цепочку `SSLHandshakeException` и показывает точные префиксы ожидаемого/полученного TLS SHA-256 при несовпадении пина, распознаёт пустой ответ сервера (`EOFException`/`ProtocolException`), пишет безопасные логи (без токенов) в журнал, автообновляет статус после переключения VPN и добавляет кнопку **«Настройки API»** прямо в баннер ошибки.
- 🌍 **Умное определение страны выхода** — для европейского VPS с устаревшим `loc=RU` учитывается зарубежный узел Cloudflare (`colo`), а в диагностике отображается бейдж **«Свой VPS»**.
- ⚡ **Сканер эндпоинтов WARP** — поиск быстрых и рабочих пар `IP:port`.
- 🎛️ **Мастер подбора настроек** — автоматический поиск рабочей связки пресета, порта и SNI под текущую сеть.
- 🔄 **Обновления из GitHub Releases** — встроенная проверка, загрузка и установка свежих релизов.
- 🎨 **Новый дизайн (Material 3 / Pixel + Telegram)** — спокойные нейтральные поверхности (светлая и тёмная темы + Material You), сгруппированные карточки без лишних обводок, мягкие разделители, плавная анимированная кнопка подключения, изолированная живая панель статистики (`VpnLiveStatsCard`) и единый стиль всех шторок.

---

## ⚡ Быстрый старт

### Вариант 1 · Авто-деплой по SSH *(рекомендуется)*

1. Откройте в приложении вкладку **Сервер → Развернуть новый VPS (SSH)**.
2. Введите IP, SSH-порт, логин и пароль (или ключ) от чистого Ubuntu/Debian VPS.
3. Выберите порт (`443`), маскировку (`QUIC`) и при желании сразу включите **AI-прокси**.
4. Готово — конфиг и данные API сохранятся автоматически.

### Вариант 2 · Ручная установка на VPS

```bash
curl -fsSL https://raw.githubusercontent.com/skywhyzer/GLWARP/master/scripts/install-awg31.sh | sudo bash -s -- --port 443
```

---

## 🧰 Технологический стек

| Компонент | Технологии |
| :--- | :--- |
| **Android-клиент** | Kotlin (JVM 17), Jetpack Compose (BOM `2024.12.01`), Material 3, Coroutines `1.9.0`, AIDL IPC |
| **VPN-ядро (`:tunnel`)** | Java 17, Go, `amneziawg-go/v3` (`v3.1.20261116`, 4 ABI), `sing-box` (GPLv3, `libglbox.so`, `arm64-v8a` / `armeabi-v7a`, процесс `:glbox`) |
| **Сеть и SSH** | `OkHttp 5.3.0` (IPv4-first, TLS Pinning), `JSch` (SSH), `roscomvpn-geoip` |
| **Серверная часть** | `scripts/install-awg31.sh`, AmneziaWG 3.1, Nginx HTTPS API v3, `glwarp-monitor.py`, Psiphon + `sing-box` |
| **Платформа** | `minSdk 26` · `targetSdk 35` · `compileSdk 35` |

---

## 📂 Структура проекта

<details>
<summary><b>Раскрыть дерево репозитория</b></summary>

```text
├── app/src/main/
│   ├── aidl/com/glwarp/app/vpn/         # AIDL-интерфейсы IPC для процесса :glbox
│   └── java/com/glwarp/app/
│       ├── MainActivity.kt              # Точка входа, разрешения, выбор .conf
│       ├── core/
│       │   ├── AwgConfigValidator.kt    # Валидация AWG-параметров, MTU и I1–I5
│       │   ├── ConfigGenerator.kt       # Генерация AWG 3.1/2.0 и Proton VPN, wg://
│       │   ├── ConfigImporter.kt        # Парсинг и валидация .conf и wg://
│       │   ├── DiagnosticsEngine.kt     # Диагностика сети, БС, DNS/TG и resolveExitCountryForProvider
│       │   ├── GitHubUpdateClient.kt    # Проверка релизов и загрузка APK с GitHub
│       │   ├── NetworkBucketResolver.kt # Определение типа сети (Wi-Fi / LTE)
│       │   ├── ProtocolMaskGenerator.kt # Маскировка STUN / DNS / протоколов
│       │   ├── ProtonApiClient.kt       # Proton API (сессия 24ч, серверы, сертификаты)
│       │   ├── ProtonKeyGenerator.kt    # Ed25519 и WireGuard X25519 из seed
│       │   ├── QuicMaskGenerator.kt     # Синтез и расшифровка QUIC Initial (I1 / SNI)
│       │   ├── ResilientDns.kt          # Отказоустойчивый DNS-резолвер
│       │   ├── RussianAppsCatalog.kt    # Поиск приложений и каталог РФ-сервисов
│       │   ├── ServerApiClient.kt       # HTTPS API v3 клиент (TLS pin unwrap, EOF-диагностика, AI-прокси)
│       │   ├── SettingsTunerEngine.kt   # Мастер подбора рабочих рецептов
│       │   ├── SplitTunnelRepository.kt # CIDR-списки из assets/split_tunnel_ips.json
│       │   ├── TlsSplitSocketFactory.kt # Фрагментация TLS ClientHello
│       │   ├── UpdateApkInstaller.kt    # Установка скачанного APK-обновления
│       │   ├── VlessSingBoxConfigBuilder.kt # Генератор конфигов sing-box (VLESS / WARP → VLESS)
│       │   ├── VlessSubscriptionFetcher.kt   # Загрузка и парсинг VLESS-подписок
│       │   ├── VlessUriParser.kt        # Парсер ссылок vless://
│       │   ├── VpsDeployEngine.kt       # SSH-деплой VPS и обновление API без сброса VPN
│       │   ├── WarpApiClient.kt         # Регистрация ключей WARP + 5 резервных зеркал
│       │   └── WarpEndpointScanner.kt   # Сканер быстрых эндпоинтов Cloudflare WARP
│       ├── data/
│       │   ├── ConfigExporter.kt        # Копирование, сохранение в Загрузки, Share Intent
│       │   ├── EndpointStatsRepository.kt # Изолированная память Wi-Fi/LTE
│       │   ├── HistoryRepository.kt     # Асинхронное хранение профилей
│       │   ├── ProtonSessionRepository.kt # Кэш Proton-сессии и сертификата
│       │   ├── RoscomGeoIpRepository.kt # База подсетей roscomvpn-geoip
│       │   ├── SelfHostedServerRepository.kt # Keystore-шифрование API VPS (async IO)
│       │   ├── SettingsRepository.kt    # Асинхронное хранение настроек
│       │   └── VlessRepository.kt       # Хранение VLESS-подписок и выбранного узла
│       ├── model/                       # ConfigModels, SelfHostedServerModels, VlessModels, ...
│       ├── ui/
│       │   ├── GlwarpApp.kt             # Корневой Scaffold, 4 вкладки и навигация
│       │   ├── components/              # GlwarpSurface, SelfHostedServerComponents, ConfigResultSheet, ...
│       │   ├── screens/                 # ConnectScreen, VlessScreen, SelfHostedServerScreen,
│       │   │                            # LocationsScreen, VpsDeployScreen, WarpScannerScreen, SettingsScreen, ...
│       │   └── theme/                   # Палитра Pixel/Telegram, GlwarpTokens, GlwarpTheme.colors
│       ├── viewmodel/GlwarpViewModel.kt # Единый ViewModel, сервер, VLESS, автоподбор и VPN
│       └── vpn/                         # AwgConfigSanitizer, GlwarpVpnManager, GlBoxClient,
│                                        # GlBoxControlService, GlBoxVpnService, TunnelHealthTracker, ...
├── tunnel/                              # Встроенные ядра AmneziaWG 3.1 (libwg-go.so) и sing-box (libglbox.so)
│   ├── src/main/java/org/glwarp/box/    # JNI-обёртка GlBoxNative.kt
│   └── tools/libglbox/                  # Исходники моста libglbox (Go + C)
└── scripts/
    ├── install-awg31.sh                 # Установщик AWG 3.1 VPS, API v3 и AI-прокси
    ├── build-libwg-go.ps1               # Пересборка libwg-go.so через Android NDK
    └── generate_icons.py                # Генерация иконок приложения
```

</details>

---

## 🔨 Сборка и установка

```powershell
# Юнит-тесты и сборка подписанного release APK (локальный keystore.properties)
.\gradlew.bat testDebugUnitTest assembleRelease

# Установка на подключённое по ADB устройство
adb install -r app\build\outputs\apk\release\app-release.apk

# (Опционально) Пересборка нативной libwg-go.so под все ABI (нужны Go и Android NDK)
.\scripts\build-libwg-go.ps1
```

---

## 📄 Лицензии

- Проект **GLWARP** распространяется по лицензии **[GNU General Public License v3.0 (GPLv3)](LICENSE)**.
- Встроенное ядро **[`sing-box`](https://github.com/SagerNet/sing-box)** (`libglbox.so`, процесс `:glbox`, исходники моста в `tunnel/tools/libglbox/`) распространяется по лицензии **[GNU General Public License v3.0 (GPLv3)](https://www.gnu.org/licenses/gpl-3.0.html)**.
- Полный список сторонних компонентов и их лицензий: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

---

## 💬 Сообщество и проекты

<div align="center">

[![Generation Liberty](https://img.shields.io/badge/Telegram-Generation_Liberty-26A5E4?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/gen_liberty)
[![GhostNodeVPN](https://img.shields.io/badge/Bot-GhostNodeVPN-26A5E4?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/ghostnode_vpnbot)
[![TurnPlus](https://img.shields.io/badge/Bot-TurnPlus-26A5E4?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/turnplusbot)
[![GitHub](https://img.shields.io/badge/Source-skywhyzer%2FGLWARP-181717?style=for-the-badge&logo=github&logoColor=white)](https://github.com/skywhyzer/GLWARP)

<sub>Сторонние компоненты и лицензии: <a href="THIRD_PARTY_NOTICES.md">THIRD_PARTY_NOTICES.md</a></sub>

</div>
