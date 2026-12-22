#!/usr/bin/env bash
# GLWARP: Idempotent installer for userspace AmneziaWG 3.1 server on Ubuntu/Debian (amd64/arm64).
# Includes nginx TCP/443 decoy + TLS reverse proxy, localhost management/stats API agent,
# stateful nftables/iptables firewall with handshake rate-limit & UDP port hopping,
# AWG 3.1 validation, automated config backups, and periodic health/blocklist monitoring.
# Requires root privileges. Supports --add-client, --remove-client, and --rotate-port without downtime.

set -euo pipefail

# ---------------------------------------------------------------------------
# Constants & defaults
# ---------------------------------------------------------------------------
readonly AWG_GO_VERSION="v3.1.20261116"
readonly AWG_GO_REPO="https://github.com/amnezia-vpn/amneziawg-go.git"
readonly AWG_TOOLS_VERSION="v3.1.20260812"
readonly AWG_TOOLS_REPO="https://github.com/amnezia-vpn/amneziawg-tools.git"

readonly MIN_GO_MAJOR=1
readonly MIN_GO_MINOR=25
readonly FALLBACK_GO_VERSION="1.25.5"

readonly AWG_BIN="/usr/bin/awg"
readonly AWG_QUICK_BIN="/usr/bin/awg-quick"
readonly AWG_GO_BIN="/usr/bin/amneziawg-go"

readonly CONFIG_DIR="/etc/amnezia/amneziawg"
readonly CONF_FILE="${CONFIG_DIR}/awg0.conf"
readonly CLIENTS_DIR="${CONFIG_DIR}/clients"
readonly TLS_DIR="${CONFIG_DIR}/tls"
readonly TLS_CERT_FILE="${TLS_DIR}/server.crt"
readonly TLS_KEY_FILE="${TLS_DIR}/server.key"
readonly API_TOKEN_FILE="${CONFIG_DIR}/api.token"
readonly SERVER_META_FILE="${CONFIG_DIR}/server.meta.json"
readonly TRAFFIC_STATE_FILE="${CONFIG_DIR}/traffic_state.json"
readonly MONITOR_STATE_FILE="${CONFIG_DIR}/monitor_state.json"
readonly MONITOR_ENV_FILE="${CONFIG_DIR}/monitor.env"
readonly NFT_RULES_FILE="${CONFIG_DIR}/firewall.nft"
readonly BACKUP_DIR="/var/backups/glwarp-awg"
readonly MAX_BACKUPS=14

readonly GO_VERSION_MARKER="${CONFIG_DIR}/.glwarp-go-version"
readonly TOOLS_VERSION_MARKER="${CONFIG_DIR}/.glwarp-tools-version"
readonly SYSCTL_FILE="/etc/sysctl.d/99-glwarp-awg.conf"
readonly SYSTEMD_DROPIN_DIR="/etc/systemd/system/awg-quick@awg0.service.d"
readonly SYSTEMD_DROPIN_FILE="${SYSTEMD_DROPIN_DIR}/userspace.conf"
readonly INSTALL_SELF_PATH="/usr/local/sbin/glwarp-awg31"
readonly LOCK_FILE="/run/glwarp-awg31.lock"

readonly DECOY_WEB_DIR="/var/www/glwarp-decoy"
readonly NGINX_SITE_AVAIL="/etc/nginx/sites-available/glwarp-decoy.conf"
readonly NGINX_SITE_ENABLED="/etc/nginx/sites-enabled/glwarp-decoy.conf"
readonly LIBEXEC_DIR="/usr/local/libexec"
readonly FIREWALL_SCRIPT="${LIBEXEC_DIR}/glwarp-firewall.sh"
readonly FIREWALL_SERVICE="/etc/systemd/system/glwarp-firewall.service"
readonly API_SCRIPT="${LIBEXEC_DIR}/glwarp-api.py"
readonly API_SERVICE="/etc/systemd/system/glwarp-api.service"
readonly API_LISTEN_HOST="127.0.0.1"
readonly API_LISTEN_PORT="18443"
readonly AI_PROXY_SCRIPT="${LIBEXEC_DIR}/glwarp-ai-proxy.sh"
readonly AI_PROXY_STATE_FILE="${CONFIG_DIR}/ai_proxy.json"
readonly MONITOR_SCRIPT="${LIBEXEC_DIR}/glwarp-monitor.py"
readonly MONITOR_SERVICE="/etc/systemd/system/glwarp-monitor.service"
readonly MONITOR_TIMER="/etc/systemd/system/glwarp-monitor.timer"
readonly MONITOR_LOG="/var/log/glwarp-monitor.log"

readonly SERVER_SUBNET_PREFIX="10.66.66"
readonly SERVER_IP="${SERVER_SUBNET_PREFIX}.1"
readonly SERVER_CIDR="${SERVER_SUBNET_PREFIX}.0/24"
readonly INTERFACE_NAME="awg0"
readonly NFT_TABLE="glwarp_fw"
readonly LEGACY_NFT_TABLE="glwarp_awg"

readonly DEFAULT_CLIENT_NAME="glwarp-1"
readonly DEFAULT_DNS="1.1.1.1, 1.0.0.1"
readonly DEFAULT_MTU="1280"
readonly DEFAULT_KEEPALIVE="25"
readonly DEFAULT_SSH_PORT="2222"

readonly DEFAULT_I1="<b 0xc00000000108><r 32><t><r 24>"
readonly DEFAULT_I2="<b 0xc00000000108><r 24>"
readonly DEFAULT_I3="<r 48>"
readonly DEFAULT_I4="<r 32>"
readonly DEFAULT_I5="<r 16>"

# Mutable CLI options
AWG_PORT="${AWG_PORT:-443}"
CLIENT_NAME="${DEFAULT_CLIENT_NAME}"
ADD_CLIENT_MODE=0
ADD_CLIENT_NAME=""
REMOVE_CLIENT_TARGET=""
ROTATE_PORT_ARG=""
ENDPOINT_ARG=""
DNS_SERVERS="${DEFAULT_DNS}"
DNS_EXPLICIT=0
MTU_VALUE="${DEFAULT_MTU}"
MTU_EXPLICIT=0
NON_INTERACTIVE=0

CLIENT_SNI=""
CLIENT_JUNK_PRESET="standard"
CLIENT_AWG_MODE="standard"
CLIENT_PORT_OVERRIDE=""

HOPPING_RANGE=""
SSH_PORT_ARG=""
SSH_PORT_RESOLVED=""
DOMAIN_ARG=""
LE_EMAIL=""
ENABLE_RANDOM_TRAILERS=0
ROTATE_API_TOKEN=0
DISABLE_IPV6=1
SKIP_FIREWALL=0
APPLY_FIREWALL_ONLY=0
SKIP_NGINX=0
SKIP_API=0
ENABLE_AI_PROXY=0
AI_PROXY_COUNTRY="NL"
UPDATE_API_ONLY=0

TELEGRAM_BOT_TOKEN=""
TELEGRAM_CHAT_ID=""
WEBHOOK_URL=""

GO_ARCH=""
TMP_DIR=""
ACTIVE_CERT_SHA256=""

# ---------------------------------------------------------------------------
# Cleanup & logging helpers
# ---------------------------------------------------------------------------
cleanup() {
    if [[ -n "${TMP_DIR}" && -d "${TMP_DIR}" ]]; then
        rm -rf "${TMP_DIR}"
    fi
}
trap cleanup EXIT

log_info() {
    printf '[INFO] %s\n' "$*" >&2
}

log_warn() {
    printf '[WARN] %s\n' "$*" >&2
}

die() {
    printf '[ERROR] %s\n' "$*" >&2
    exit 1
}

step() {
    printf '%s\n' "$1"
}

ensure_tmp_dir() {
    if [[ -z "${TMP_DIR}" || ! -d "${TMP_DIR}" ]]; then
        TMP_DIR="$(mktemp -d -t glwarp-awg31.XXXXXX)"
        chmod 700 "${TMP_DIR}"
    fi
}

print_help() {
    cat <<'EOF'
Использование: install-awg31.sh [опции]

Устанавливает userspace-сервер AmneziaWG 3.1 на Ubuntu/Debian (amd64/arm64)
с nginx-заглушкой на TCP/443, защищённым API управления на localhost,
файрволом nftables/iptables, rate-limit handshake, port hopping и мониторингом.
Скрипт идемпотентен: повторный запуск сохраняет ключи, пиры и API-токен.

Основные опции:
  --port <1..65535|random>      UDP-порт сервера (по умолчанию: AWG_PORT или 443).
  --hopping-range <start-end>   Диапазон UDP port hopping (например, 20000-25000).
  --rotate-port <port|start-end|random>
                                Живая смена активного UDP-порта/диапазона без сброса conntrack.
  --ssh-port <1..65535>         SSH-порт для файрвола (по умолчанию: автоопределение или 2222).
  --endpoint <ip-or-host>       Внешний IP или домен сервера для клиентских конфигов.
  --domain <fqdn>               Домен для Let's Encrypt TLS на TCP/443 (иначе self-signed).
  --le-email <email>            Email для certbot Let's Encrypt.
  --dns <servers>               DNS-серверы клиента (по умолчанию: "1.1.1.1, 1.0.0.1").
  --mtu <mtu>                   MTU интерфейса (по умолчанию: 1280).
  --random-trailers             Экспериментально включить RandomTrailers (выключено по умолчанию).
  --disable-ipv6 / --keep-ipv6  Закрыть/отключить IPv6 (по умолчанию: закрыт).
  --rotate-api-token            Принудительно перевыпустить API Bearer token.
  --non-interactive             Неинтерактивный режим (DEBIAN_FRONTEND=noninteractive).

Управление клиентами (без рестарта awg0):
  --client <name>               Имя первого клиента при первичной установке (по умолчанию: glwarp-1).
  --add-client [name]           Добавить нового клиента (можно в паре с --name <name>).
  --remove-client <name-or-id>  Удалить пир по имени или префиксу публичного ключа.
  --name <name>                 Имя клиента для --add-client / --remove-client.
  --sni <domain>                SNI-домен для клиентской маскировки QUIC I1.
  --junk-preset <preset>        standard | balanced | light | minimal | none.
  --awg-mode <mode>             standard | enhanced | custom | awg2.
  --client-port <1..65535>      Порт в Endpoint клиентского конфига (удобно с port hopping).

Мониторинг и модульность:
  --telegram-bot-token <token>  Токен Telegram-бота для алертов мониторинга.
  --telegram-chat-id <id>       Chat ID для Telegram-алертов.
  --webhook-url <url>           URL webhook для алертов мониторинга.
  --apply-firewall              Только обновить и применить правила файрвола.
  --skip-firewall               Не менять правила файрвола.
  --skip-nginx                  Не настраивать nginx-заглушку.
  --skip-api                    Не настраивать API-агент и таймер мониторинга.
  --enable-ai-proxy             Установить и включить AI-прокси (Psiphon + sing-box TPROXY).
  --ai-proxy-country <CC>       Страна выхода Psiphon (NL, DE, GB, FR, CH, SE, FI, AT, US, CA, JP, SG; по умолчанию: NL).
  --update-api-only             Обновить только glwarp-api и хелперы без сброса awg0/пиров/TLS/токена.
  -h, --help                    Показать эту справку и выйти.
EOF
}

# ---------------------------------------------------------------------------
# Validation helpers
# ---------------------------------------------------------------------------
validate_client_name() {
    local name="$1"
    if [[ -z "${name}" ]]; then
        die "Имя клиента не может быть пустым."
    fi
    if (( ${#name} > 64 )); then
        die "Имя клиента '${name}' слишком длинное (максимум 64 символа)."
    fi
    if [[ ! "${name}" =~ ^[a-zA-Z0-9._-]+$ ]] || [[ "${name}" == *".."* ]] || [[ "${name}" == -* ]]; then
        die "Некорректное имя клиента '${name}'. Разрешены латинские буквы, цифры, точка, '_' и '-' (не в начале)."
    fi
}

validate_port_number() {
    local port="$1"
    local label="${2:-порт}"
    if [[ ! "${port}" =~ ^[0-9]+$ ]] || (( port < 1 || port > 65535 )); then
        die "Некорректный ${label} '${port}'. Укажите число от 1 до 65535."
    fi
}

validate_port_arg() {
    local port="$1"
    if [[ "${port}" == "random" ]]; then
        return 0
    fi
    validate_port_number "${port}" "порт"
}

validate_hopping_range() {
    local range="$1"
    if [[ -z "${range}" ]]; then
        return 0
    fi
    if [[ ! "${range}" =~ ^([0-9]{2,5})-([0-9]{2,5})$ ]]; then
        die "Некорректный диапазон port hopping '${range}'. Ожидается формат START-END (например, 20000-25000)."
    fi
    local start="${BASH_REMATCH[1]}"
    local end="${BASH_REMATCH[2]}"
    if (( start < 1024 || end > 65535 || start >= end )); then
        die "Некорректный диапазон port hopping '${range}': требуется 1024 <= START < END <= 65535."
    fi
}

validate_mtu() {
    local mtu="$1"
    if [[ ! "${mtu}" =~ ^[0-9]+$ ]] || (( mtu < 576 || mtu > 9000 )); then
        die "Некорректный MTU '${mtu}'. Укажите число от 576 до 9000."
    fi
}

validate_domain_value() {
    local domain="$1"
    local label="${2:-домен}"
    if [[ -z "${domain}" ]] || (( ${#domain} > 253 )); then
        die "Некорректный ${label}: '${domain}'."
    fi
    if [[ ! "${domain}" =~ ^[a-zA-Z0-9]([a-zA-Z0-9.-]*[a-zA-Z0-9])?$ ]] || [[ "${domain}" == *".."* ]]; then
        die "Некорректный ${label}: '${domain}'."
    fi
}

validate_junk_preset() {
    local preset="${1,,}"
    case "${preset}" in
        standard|std|balanced|bal|light|minimal|min|none)
            ;;
        *)
            die "Неизвестный junk-preset '${1}'. Допустимые: standard, balanced, light, minimal, none."
            ;;
    esac
}

validate_awg_mode() {
    local mode="${1,,}"
    case "${mode}" in
        standard|enhanced|custom|awg2|off)
            ;;
        *)
            die "Неизвестный awg-mode '${1}'. Допустимые: standard, enhanced, custom, awg2."
            ;;
    esac
}

is_valid_ipv4() {
    local ip="$1"
    if [[ ! "${ip}" =~ ^([0-9]{1,3})\.([0-9]{1,3})\.([0-9]{1,3})\.([0-9]{1,3})$ ]]; then
        return 1
    fi
    local o1="${BASH_REMATCH[1]}" o2="${BASH_REMATCH[2]}" o3="${BASH_REMATCH[3]}" o4="${BASH_REMATCH[4]}"
    (( o1 <= 255 && o2 <= 255 && o3 <= 255 && o4 <= 255 ))
}

validate_endpoint_value() {
    local ep="$1"
    if [[ -z "${ep}" ]]; then
        die "Параметр --endpoint не может быть пустым."
    fi
    if [[ "${ep}" =~ [[:space:]\;\|\&\`\$\'\"\\] ]]; then
        die "Некорректный --endpoint '${ep}': недопустимые символы."
    fi
}

# ---------------------------------------------------------------------------
# Argument parsing
# ---------------------------------------------------------------------------
parse_args() {
    while (( $# > 0 )); do
        case "$1" in
            --port)
                (( $# >= 2 )) || die "Для --port требуется значение."
                AWG_PORT="$2"
                shift 2
                ;;
            --port=*)
                AWG_PORT="${1#*=}"
                shift
                ;;
            --client)
                (( $# >= 2 )) || die "Для --client требуется имя клиента."
                CLIENT_NAME="$2"
                shift 2
                ;;
            --client=*)
                CLIENT_NAME="${1#*=}"
                shift
                ;;
            --add-client)
                ADD_CLIENT_MODE=1
                if (( $# >= 2 )) && [[ "$2" != -* ]]; then
                    ADD_CLIENT_NAME="$2"
                    shift 2
                else
                    shift
                fi
                ;;
            --add-client=*)
                ADD_CLIENT_MODE=1
                ADD_CLIENT_NAME="${1#*=}"
                shift
                ;;
            --name)
                (( $# >= 2 )) || die "Для --name требуется значение."
                ADD_CLIENT_NAME="$2"
                shift 2
                ;;
            --name=*)
                ADD_CLIENT_NAME="${1#*=}"
                shift
                ;;
            --remove-client)
                (( $# >= 2 )) || die "Для --remove-client требуется имя или ID пира."
                REMOVE_CLIENT_TARGET="$2"
                shift 2
                ;;
            --remove-client=*)
                REMOVE_CLIENT_TARGET="${1#*=}"
                shift
                ;;
            --rotate-port)
                (( $# >= 2 )) || die "Для --rotate-port требуется порт, диапазон или 'random'."
                ROTATE_PORT_ARG="$2"
                shift 2
                ;;
            --rotate-port=*)
                ROTATE_PORT_ARG="${1#*=}"
                shift
                ;;
            --sni)
                (( $# >= 2 )) || die "Для --sni требуется домен."
                CLIENT_SNI="$2"
                shift 2
                ;;
            --sni=*)
                CLIENT_SNI="${1#*=}"
                shift
                ;;
            --junk-preset)
                (( $# >= 2 )) || die "Для --junk-preset требуется значение."
                CLIENT_JUNK_PRESET="${2,,}"
                shift 2
                ;;
            --junk-preset=*)
                CLIENT_JUNK_PRESET="${1#*=}"
                CLIENT_JUNK_PRESET="${CLIENT_JUNK_PRESET,,}"
                shift
                ;;
            --awg-mode)
                (( $# >= 2 )) || die "Для --awg-mode требуется значение."
                CLIENT_AWG_MODE="${2,,}"
                shift 2
                ;;
            --awg-mode=*)
                CLIENT_AWG_MODE="${1#*=}"
                CLIENT_AWG_MODE="${CLIENT_AWG_MODE,,}"
                shift
                ;;
            --client-port)
                (( $# >= 2 )) || die "Для --client-port требуется номер порта."
                CLIENT_PORT_OVERRIDE="$2"
                shift 2
                ;;
            --client-port=*)
                CLIENT_PORT_OVERRIDE="${1#*=}"
                shift
                ;;
            --hopping-range)
                (( $# >= 2 )) || die "Для --hopping-range требуется диапазон START-END."
                HOPPING_RANGE="$2"
                shift 2
                ;;
            --hopping-range=*)
                HOPPING_RANGE="${1#*=}"
                shift
                ;;
            --ssh-port)
                (( $# >= 2 )) || die "Для --ssh-port требуется номер порта."
                SSH_PORT_ARG="$2"
                shift 2
                ;;
            --ssh-port=*)
                SSH_PORT_ARG="${1#*=}"
                shift
                ;;
            --domain)
                (( $# >= 2 )) || die "Для --domain требуется FQDN."
                DOMAIN_ARG="$2"
                shift 2
                ;;
            --domain=*)
                DOMAIN_ARG="${1#*=}"
                shift
                ;;
            --le-email)
                (( $# >= 2 )) || die "Для --le-email требуется адрес."
                LE_EMAIL="$2"
                shift 2
                ;;
            --le-email=*)
                LE_EMAIL="${1#*=}"
                shift
                ;;
            --endpoint)
                (( $# >= 2 )) || die "Для --endpoint требуется IP или хост."
                ENDPOINT_ARG="$2"
                shift 2
                ;;
            --endpoint=*)
                ENDPOINT_ARG="${1#*=}"
                shift
                ;;
            --dns)
                (( $# >= 2 )) || die "Для --dns требуется список серверов."
                DNS_SERVERS="$2"
                DNS_EXPLICIT=1
                shift 2
                ;;
            --dns=*)
                DNS_SERVERS="${1#*=}"
                DNS_EXPLICIT=1
                shift
                ;;
            --mtu)
                (( $# >= 2 )) || die "Для --mtu требуется числовое значение."
                MTU_VALUE="$2"
                MTU_EXPLICIT=1
                shift 2
                ;;
            --mtu=*)
                MTU_VALUE="${1#*=}"
                MTU_EXPLICIT=1
                shift
                ;;
            --random-trailers)
                ENABLE_RANDOM_TRAILERS=1
                shift
                ;;
            --rotate-api-token)
                ROTATE_API_TOKEN=1
                shift
                ;;
            --disable-ipv6)
                DISABLE_IPV6=1
                shift
                ;;
            --keep-ipv6)
                DISABLE_IPV6=0
                shift
                ;;
            --apply-firewall)
                APPLY_FIREWALL_ONLY=1
                shift
                ;;
            --skip-firewall)
                SKIP_FIREWALL=1
                shift
                ;;
            --skip-nginx)
                SKIP_NGINX=1
                shift
                ;;
            --skip-api)
                SKIP_API=1
                shift
                ;;
            --enable-ai-proxy)
                ENABLE_AI_PROXY=1
                shift
                ;;
            --ai-proxy-country)
                (( $# >= 2 )) || die "Для --ai-proxy-country требуется код страны (NL, DE, GB, FR, CH, SE, FI, AT, US, CA, JP, SG)."
                AI_PROXY_COUNTRY="${2^^}"
                shift 2
                ;;
            --ai-proxy-country=*)
                AI_PROXY_COUNTRY="${1#*=}"
                AI_PROXY_COUNTRY="${AI_PROXY_COUNTRY^^}"
                shift
                ;;
            --update-api-only)
                UPDATE_API_ONLY=1
                shift
                ;;
            --telegram-bot-token)
                (( $# >= 2 )) || die "Для --telegram-bot-token требуется значение."
                TELEGRAM_BOT_TOKEN="$2"
                shift 2
                ;;
            --telegram-chat-id)
                (( $# >= 2 )) || die "Для --telegram-chat-id требуется значение."
                TELEGRAM_CHAT_ID="$2"
                shift 2
                ;;
            --webhook-url)
                (( $# >= 2 )) || die "Для --webhook-url требуется URL."
                WEBHOOK_URL="$2"
                shift 2
                ;;
            --non-interactive)
                NON_INTERACTIVE=1
                export DEBIAN_FRONTEND=noninteractive
                shift
                ;;
            -h|--help)
                print_help
                exit 0
                ;;
            *)
                die "Неизвестный аргумент: $1. Используйте --help для справки."
                ;;
        esac
    done

    validate_port_arg "${AWG_PORT}"
    validate_client_name "${CLIENT_NAME}"
    if (( ADD_CLIENT_MODE == 1 )); then
        [[ -n "${ADD_CLIENT_NAME}" ]] || die "Укажите имя клиента: --add-client <name> или --add-client --name <name>."
        validate_client_name "${ADD_CLIENT_NAME}"
    fi
    if [[ -n "${REMOVE_CLIENT_TARGET}" ]]; then
        [[ "${REMOVE_CLIENT_TARGET}" =~ ^[a-zA-Z0-9._/+=-]{1,64}$ ]] \
            || die "Некорректный идентификатор пира для удаления."
    fi
    if [[ -n "${CLIENT_SNI}" ]]; then
        validate_domain_value "${CLIENT_SNI}" "SNI-домен"
    fi
    validate_junk_preset "${CLIENT_JUNK_PRESET}"
    validate_awg_mode "${CLIENT_AWG_MODE}"
    if [[ -n "${CLIENT_PORT_OVERRIDE}" ]]; then
        validate_port_number "${CLIENT_PORT_OVERRIDE}" "client-port"
    fi
    if [[ -n "${HOPPING_RANGE}" ]]; then
        validate_hopping_range "${HOPPING_RANGE}"
    fi
    if [[ -n "${SSH_PORT_ARG}" ]]; then
        validate_port_number "${SSH_PORT_ARG}" "SSH-порт"
    fi
    if [[ -n "${DOMAIN_ARG}" ]]; then
        validate_domain_value "${DOMAIN_ARG}" "домен"
    fi
    if [[ -n "${ENDPOINT_ARG}" ]]; then
        validate_endpoint_value "${ENDPOINT_ARG}"
    fi
    validate_mtu "${MTU_VALUE}"
    if [[ -z "${DNS_SERVERS// /}" ]]; then
        die "Параметр --dns не может быть пустым."
    fi
    case "${AI_PROXY_COUNTRY}" in
        NL|DE|GB|FR|CH|SE|FI|AT|US|CA|JP|SG) ;;
        *) die "Некорректная страна AI-прокси '${AI_PROXY_COUNTRY}'. Допустимые: NL, DE, GB, FR, CH, SE, FI, AT, US, CA, JP, SG." ;;
    esac
}

# ---------------------------------------------------------------------------
# System checks & helpers
# ---------------------------------------------------------------------------
check_root() {
    if [[ "${EUID}" -ne 0 ]]; then
        die "Скрипт необходимо запускать от имени root (sudo bash $0 ...)."
    fi
}

check_os_and_arch() {
    if [[ ! -r /etc/os-release ]]; then
        die "Файл /etc/os-release не найден. Поддерживаются только Ubuntu и Debian (64-bit)."
    fi

    # shellcheck source=/dev/null
    . /etc/os-release
    local os_id="${ID:-}"
    local os_like="${ID_LIKE:-}"
    os_id="${os_id,,}"
    os_like="${os_like,,}"

    if [[ "${os_id}" != "ubuntu" && "${os_id}" != "debian" \
       && "${os_like}" != *"ubuntu"* && "${os_like}" != *"debian"* ]]; then
        die "Неподдерживаемая ОС: ${PRETTY_NAME:-${os_id:-unknown}}. Поддерживаются только Ubuntu/Debian (64-bit)."
    fi

    local arch
    arch="$(uname -m)"
    case "${arch}" in
        x86_64|amd64)
            GO_ARCH="amd64"
            ;;
        aarch64|arm64)
            GO_ARCH="arm64"
            ;;
        *)
            die "Неподдерживаемая архитектура: ${arch}. Поддерживаются только x86_64/amd64 и aarch64/arm64."
            ;;
    esac

    if [[ ! -c /dev/net/tun ]]; then
        die "Устройство /dev/net/tun недоступно. Включите TUN/TAP в панели управления VPS и повторите попытку."
    fi

    log_info "Система: ${PRETTY_NAME:-${os_id}} (${arch} -> Go ${GO_ARCH}), TUN доступен."
}

has_systemd() {
    command -v systemctl >/dev/null 2>&1 && [[ -d /run/systemd/system ]]
}

resolve_ssh_port() {
    if [[ -n "${SSH_PORT_ARG}" ]]; then
        SSH_PORT_RESOLVED="${SSH_PORT_ARG}"
        return 0
    fi
    if [[ -n "${SSH_CONNECTION:-}" ]]; then
        local conn_port
        conn_port="$(printf '%s' "${SSH_CONNECTION}" | awk '{print $4}')"
        if [[ "${conn_port}" =~ ^[0-9]+$ ]] && (( conn_port >= 1 && conn_port <= 65535 )); then
            SSH_PORT_RESOLVED="${conn_port}"
            log_info "SSH-порт определён из текущей сессии: ${SSH_PORT_RESOLVED}"
            return 0
        fi
    fi
    if command -v sshd >/dev/null 2>&1; then
        local sshd_port
        sshd_port="$(sshd -T 2>/dev/null | awk '$1 == "port" {print $2; exit}' || true)"
        if [[ "${sshd_port}" =~ ^[0-9]+$ ]] && (( sshd_port >= 1 && sshd_port <= 65535 )); then
            SSH_PORT_RESOLVED="${sshd_port}"
            log_info "SSH-порт определён из sshd -T: ${SSH_PORT_RESOLVED}"
            return 0
        fi
    fi
    SSH_PORT_RESOLVED="${DEFAULT_SSH_PORT}"
    log_warn "SSH-порт не обнаружен автоматически; используется безопасный дефолт ${SSH_PORT_RESOLVED}."
}

backup_awg_config() {
    [[ -d "${CONFIG_DIR}" ]] || return 0
    mkdir -p "${BACKUP_DIR}"
    chmod 700 "${BACKUP_DIR}"
    local ts
    ts="$(date -u '+%Y%m%dT%H%M%SZ')"
    local archive="${BACKUP_DIR}/awg-backup-${ts}.tar.gz"
    local tmp_archive="${BACKUP_DIR}/.tmp-${ts}.tar.gz"
    if tar -czf "${tmp_archive}" -C /etc/amnezia amneziawg 2>/dev/null; then
        chmod 600 "${tmp_archive}"
        mv -f "${tmp_archive}" "${archive}"
        # Keep only the latest MAX_BACKUPS archives
        find "${BACKUP_DIR}" -maxdepth 1 -type f -name 'awg-backup-*.tar.gz' \
            | sort -r | tail -n +"$((MAX_BACKUPS + 1))" | xargs -r rm -f
        log_info "Создан защищённый бэкап конфигурации: ${archive}"
    else
        rm -f "${tmp_archive}"
        log_warn "Не удалось создать бэкап конфигурации."
    fi
}

# ---------------------------------------------------------------------------
# Metadata helpers (server.meta.json)
# ---------------------------------------------------------------------------
read_meta_value() {
    local key="$1"
    python3 -c '
import json, sys
path, key = sys.argv[1], sys.argv[2]
try:
    with open(path, "r", encoding="utf-8") as fh:
        data = json.load(fh)
    val = data.get(key, "")
    if val is None:
        val = ""
    print(val)
except Exception:
    pass
' "${SERVER_META_FILE}" "${key}"
}

write_meta_json() {
    local endpoint="$1"
    local listen_port="$2"
    local hopping_range="$3"
    local ssh_port="$4"
    local egress_if="$5"
    local domain="$6"
    local disable_ipv6="$7"
    local cert_sha256="$8"
    python3 -c '
import json, os, sys, tempfile, time
(path, endpoint, listen_port, hopping_range, ssh_port, egress_if,
 domain, disable_ipv6, cert_sha256) = sys.argv[1:10]
data = {}
if os.path.exists(path):
    try:
        with open(path, "r", encoding="utf-8") as fh:
            data = json.load(fh)
    except Exception:
        data = {}
data.update({
    "endpoint": endpoint,
    "listen_port": int(listen_port),
    "hopping_range": hopping_range,
    "ssh_port": int(ssh_port),
    "egress_if": egress_if,
    "domain": domain,
    "disable_ipv6": disable_ipv6 == "1",
    "cert_sha256": cert_sha256,
    "updated_at": int(time.time()),
})
os.makedirs(os.path.dirname(path), exist_ok=True)
fd, tmp = tempfile.mkstemp(dir=os.path.dirname(path), prefix=".meta.")
try:
    with os.fdopen(fd, "w", encoding="utf-8") as fh:
        json.dump(data, fh, indent=2, ensure_ascii=False)
    os.chmod(tmp, 0o600)
    os.replace(tmp, path)
except Exception:
    try:
        os.unlink(tmp)
    except OSError:
        pass
    raise
' "${SERVER_META_FILE}" "${endpoint}" "${listen_port}" "${hopping_range}" \
  "${ssh_port}" "${egress_if}" "${domain}" "${disable_ipv6}" "${cert_sha256}"
}

# ---------------------------------------------------------------------------
# Package installation
# ---------------------------------------------------------------------------
install_dependencies() {
    local -a required_pkgs=(
        ca-certificates
        curl
        git
        build-essential
        pkg-config
        iproute2
        tar
        gzip
        python3
        openssl
    )

    if (( SKIP_NGINX == 0 )); then
        required_pkgs+=(nginx)
    fi

    if ! command -v nft >/dev/null 2>&1; then
        required_pkgs+=(nftables)
    fi
    if ! command -v iptables >/dev/null 2>&1; then
        required_pkgs+=(iptables)
    fi

    local -a missing_pkgs=()
    local pkg
    for pkg in "${required_pkgs[@]}"; do
        if ! dpkg-query -W -f='${Status}' "${pkg}" 2>/dev/null | grep -q "install ok installed"; then
            missing_pkgs+=("${pkg}")
        fi
    done

    if (( ${#missing_pkgs[@]} > 0 )); then
        log_info "Установка пакетов: ${missing_pkgs[*]}"
        export DEBIAN_FRONTEND=noninteractive
        apt-get update -qq
        apt-get install -y --no-install-recommends \
            -o Dpkg::Options::=--force-confdef \
            -o Dpkg::Options::=--force-confold \
            "${missing_pkgs[@]}"
    else
        log_info "Все системные зависимости уже установлены."
    fi

    # Optional packages (non-fatal if absent in mirror)
    if ! command -v qrencode >/dev/null 2>&1; then
        export DEBIAN_FRONTEND=noninteractive
        apt-get install -y --no-install-recommends qrencode >/dev/null 2>&1 || true
    fi
    if [[ -n "${DOMAIN_ARG}" ]] && ! command -v certbot >/dev/null 2>&1; then
        export DEBIAN_FRONTEND=noninteractive
        apt-get install -y --no-install-recommends certbot python3-certbot-nginx >/dev/null 2>&1 || true
    fi
}

# ---------------------------------------------------------------------------
# Self-install into /usr/local/sbin/glwarp-awg31
# ---------------------------------------------------------------------------
install_self_copy() {
    local self_src="${BASH_SOURCE[0]:-}"
    if [[ -n "${self_src}" && -f "${self_src}" && -r "${self_src}" ]]; then
        local resolved_src
        resolved_src="$(readlink -f "${self_src}" 2>/dev/null || true)"
        if [[ -n "${resolved_src}" && -f "${resolved_src}" && "${resolved_src}" != "${INSTALL_SELF_PATH}" ]]; then
            mkdir -p /usr/local/sbin
            install -m 755 "${resolved_src}" "${INSTALL_SELF_PATH}"
            log_info "Копия скрипта сохранена в ${INSTALL_SELF_PATH}."
        fi
    else
        log_warn "Скрипт запущен не из обычного файла (stdin/pipe); копирование в ${INSTALL_SELF_PATH} пропущено."
    fi
}

# ---------------------------------------------------------------------------
# Go 1.25.x & amneziawg-go build
# ---------------------------------------------------------------------------
go_version_ok() {
    command -v go >/dev/null 2>&1 || return 1
    local raw_ver
    raw_ver="$(go version 2>/dev/null || true)"
    if [[ "${raw_ver}" =~ go([0-9]+)\.([0-9]+)(\.[0-9]+)? ]]; then
        local major="${BASH_REMATCH[1]}"
        local minor="${BASH_REMATCH[2]}"
        if (( major > MIN_GO_MAJOR || (major == MIN_GO_MAJOR && minor >= MIN_GO_MINOR) )); then
            return 0
        fi
    fi
    return 1
}

install_go_125() {
    export PATH="/usr/local/go/bin:${PATH}"

    if go_version_ok; then
        log_info "Установлена подходящая версия Go: $(go version)"
        return 0
    fi

    ensure_tmp_dir
    local dl_info="" go_filename="" go_sha256="" go_url=""

    dl_info="$(curl -fsSL --max-time 20 'https://go.dev/dl/?mode=json' 2>/dev/null | python3 -c '
import json, re, sys
go_arch = sys.argv[1]
pattern = re.compile(rf"^go1\.25\.(\d+)\.linux-{re.escape(go_arch)}\.tar\.gz$")
try:
    releases = json.load(sys.stdin)
except Exception:
    sys.exit(0)
best = None
for rel in releases:
    if not rel.get("stable"):
        continue
    for f in rel.get("files", []):
        if f.get("os") != "linux" or f.get("arch") != go_arch or f.get("kind") != "archive":
            continue
        name = f.get("filename", "")
        m = pattern.match(name)
        if m:
            patch = int(m.group(1))
            if best is None or patch > best[0]:
                best = (patch, name, f.get("sha256", ""))
if best:
    print(f"{best[1]} {best[2]}")
' "${GO_ARCH}" 2>/dev/null || true)"

    if [[ -n "${dl_info}" ]]; then
        read -r go_filename go_sha256 <<< "${dl_info}"
        go_url="https://go.dev/dl/${go_filename}"
        log_info "Найдена последняя стабильная версия Go 1.25: ${go_filename}"
    else
        go_filename="go${FALLBACK_GO_VERSION}.linux-${GO_ARCH}.tar.gz"
        go_sha256=""
        go_url="https://go.dev/dl/${go_filename}"
        log_warn "Не удалось получить список релизов go.dev/dl; используется fallback: ${go_filename}"
    fi

    local tarball="${TMP_DIR}/${go_filename}"
    log_info "Скачивание ${go_url}..."
    curl -fsSL --retry 3 --retry-delay 2 --max-time 300 -o "${tarball}" "${go_url}" \
        || die "Не удалось скачать Go из ${go_url}."

    if [[ -n "${go_sha256}" && "${go_sha256}" =~ ^[0-9a-f]{64}$ ]]; then
        log_info "Проверка SHA-256 архива Go..."
        printf '%s  %s\n' "${go_sha256}" "${tarball}" | sha256sum -c - >/dev/null \
            || die "Ошибка проверки контрольной суммы SHA-256 для ${go_filename}."
    fi

    rm -rf /usr/local/go
    tar -C /usr/local -xzf "${tarball}"
    export PATH="/usr/local/go/bin:${PATH}"

    go_version_ok || die "После установки Go версия не соответствует требованию >= ${MIN_GO_MAJOR}.${MIN_GO_MINOR}: $(go version 2>/dev/null || echo 'не найден')"
    log_info "Установлен $(go version)"
}

install_amneziawg_go() {
    export PATH="/usr/local/go/bin:${PATH}"

    if [[ -x "${AWG_GO_BIN}" && -f "${GO_VERSION_MARKER}" ]] \
        && [[ "$(cat "${GO_VERSION_MARKER}" 2>/dev/null || true)" == "${AWG_GO_VERSION}" ]]; then
        log_info "amneziawg-go ${AWG_GO_VERSION} уже установлен — пересборка пропущена."
        return 0
    fi

    install_go_125
    ensure_tmp_dir

    local src_dir="${TMP_DIR}/amneziawg-go"
    rm -rf "${src_dir}"
    log_info "Клонирование amneziawg-go (${AWG_GO_VERSION})..."
    git clone --depth 1 --branch "${AWG_GO_VERSION}" "${AWG_GO_REPO}" "${src_dir}"

    log_info "Сборка amneziawg-go для linux/${GO_ARCH}..."
    (
        cd "${src_dir}"
        export GOOS=linux
        export GOARCH="${GO_ARCH}"
        if [[ -f Makefile ]]; then
            make
        else
            go build -trimpath -o amneziawg-go .
        fi
        if [[ ! -f amneziawg-go ]]; then
            go build -trimpath -o amneziawg-go .
        fi
    )

    install -m 755 "${src_dir}/amneziawg-go" "${AWG_GO_BIN}"
    mkdir -p "${CONFIG_DIR}"
    chmod 700 "${CONFIG_DIR}"
    printf '%s\n' "${AWG_GO_VERSION}" > "${GO_VERSION_MARKER}"
    chmod 644 "${GO_VERSION_MARKER}"
    log_info "amneziawg-go установлен в ${AWG_GO_BIN} (${AWG_GO_VERSION})."
}

# ---------------------------------------------------------------------------
# amneziawg-tools build
# ---------------------------------------------------------------------------
install_amneziawg_tools() {
    if [[ -x "${AWG_BIN}" && -x "${AWG_QUICK_BIN}" && -f "${TOOLS_VERSION_MARKER}" ]] \
        && [[ "$(cat "${TOOLS_VERSION_MARKER}" 2>/dev/null || true)" == "${AWG_TOOLS_VERSION}" ]]; then
        log_info "amneziawg-tools ${AWG_TOOLS_VERSION} уже установлен — пересборка пропущена."
        return 0
    fi

    ensure_tmp_dir
    local src_dir="${TMP_DIR}/amneziawg-tools"
    rm -rf "${src_dir}"
    log_info "Клонирование amneziawg-tools (${AWG_TOOLS_VERSION})..."
    git clone --depth 1 --branch "${AWG_TOOLS_VERSION}" "${AWG_TOOLS_REPO}" "${src_dir}"

    log_info "Сборка и установка amneziawg-tools..."
    make -C "${src_dir}/src"
    make -C "${src_dir}/src" WITH_WGQUICK=yes WITH_SYSTEMDUNITS=yes install

    [[ -x "${AWG_BIN}" ]] || die "Бинарник ${AWG_BIN} не найден после установки amneziawg-tools."
    [[ -x "${AWG_QUICK_BIN}" ]] || die "Бинарник ${AWG_QUICK_BIN} не найден после установки amneziawg-tools."

    mkdir -p "${CONFIG_DIR}"
    chmod 700 "${CONFIG_DIR}"
    printf '%s\n' "${AWG_TOOLS_VERSION}" > "${TOOLS_VERSION_MARKER}"
    chmod 644 "${TOOLS_VERSION_MARKER}"
    log_info "amneziawg-tools установлен (${AWG_TOOLS_VERSION})."
}

install_systemd_dropin() {
    mkdir -p "${SYSTEMD_DROPIN_DIR}"
    cat > "${SYSTEMD_DROPIN_FILE}" <<EOF
[Service]
Environment=WG_QUICK_USERSPACE_IMPLEMENTATION=${AWG_GO_BIN}
EOF
    chmod 644 "${SYSTEMD_DROPIN_FILE}"
    export WG_QUICK_USERSPACE_IMPLEMENTATION="${AWG_GO_BIN}"

    if has_systemd; then
        systemctl daemon-reload
    fi
}

# ---------------------------------------------------------------------------
# Networking, port, endpoint & sysctl helpers
# ---------------------------------------------------------------------------
choose_random_udp_port() {
    python3 -c '
import secrets, subprocess, re
used = set()
try:
    out = subprocess.check_output(["ss", "-lun"], stderr=subprocess.DEVNULL, text=True)
    for line in out.splitlines():
        parts = line.split()
        if len(parts) >= 4:
            m = re.search(r":(\d+)$", parts[3])
            if m:
                used.add(int(m.group(1)))
except Exception:
    pass
for _ in range(1000):
    p = secrets.randbelow(40001) + 20000
    if p not in used:
        print(p)
        break
else:
    print(secrets.randbelow(40001) + 20000)
'
}

resolve_endpoint() {
    if [[ -n "${ENDPOINT_ARG}" ]]; then
        printf '%s\n' "${ENDPOINT_ARG}"
        return 0
    fi
    if [[ -n "${DOMAIN_ARG}" ]]; then
        printf '%s\n' "${DOMAIN_ARG}"
        return 0
    fi

    local -a services=(
        "https://ifconfig.me"
        "https://api.ipify.org"
        "https://icanhazip.com"
    )
    local url candidate
    for url in "${services[@]}"; do
        candidate="$(curl -4 -fsS --max-time 5 "${url}" 2>/dev/null | tr -d '[:space:]' || true)"
        if is_valid_ipv4 "${candidate}"; then
            printf '%s\n' "${candidate}"
            return 0
        fi
    done

    candidate="$(ip -4 route get 1.1.1.1 2>/dev/null | awk '{for(i=1;i<=NF;i++) if($i=="src"){print $(i+1); exit}}' || true)"
    candidate="$(printf '%s' "${candidate}" | tr -d '[:space:]')"
    if is_valid_ipv4 "${candidate}"; then
        log_warn "Внешний IPv4 через HTTP-сервисы не определён; используется локальный исходящий IPv4: ${candidate}"
        printf '%s\n' "${candidate}"
        return 0
    fi

    die "Не удалось автоматически определить IPv4-адрес сервера. Укажите его явно через --endpoint <ip-or-host>."
}

detect_egress_iface() {
    local iface
    iface="$(ip -4 route show default 2>/dev/null | awk '/default/ {print $5; exit}' || true)"
    if [[ -z "${iface}" ]]; then
        die "Не удалось определить сетевой интерфейс по умолчанию (ip -4 route show default)."
    fi
    printf '%s\n' "${iface}"
}

nft_works() {
    command -v nft >/dev/null 2>&1 && nft list ruleset >/dev/null 2>&1
}

configure_sysctl() {
    {
        printf 'net.ipv4.ip_forward = 1\n'
        printf 'net.ipv4.conf.all.rp_filter = 1\n'
        printf 'net.ipv4.conf.default.rp_filter = 1\n'
        if (( DISABLE_IPV6 == 1 )); then
            printf 'net.ipv6.conf.all.forwarding = 0\n'
            printf 'net.ipv6.conf.default.forwarding = 0\n'
        fi
    } > "${SYSCTL_FILE}"
    chmod 644 "${SYSCTL_FILE}"
    sysctl -p "${SYSCTL_FILE}" >/dev/null 2>&1 || true
    log_info "Настроен IPv4 forwarding и sysctl (${SYSCTL_FILE})."
}

# ---------------------------------------------------------------------------
# Firewall (nftables with iptables fallback), handshake rate-limit & port hopping
# ---------------------------------------------------------------------------
install_firewall_script() {
    mkdir -p "${LIBEXEC_DIR}"
    cat > "${FIREWALL_SCRIPT}" <<'FWEOF'
#!/usr/bin/env bash
# GLWARP stateful firewall: default DROP input, TCP/443 decoy/API, SSH rate-limit,
# AWG UDP handshake/new-flow rate-limit (NOT global tunnel cap), port hopping redirect,
# dynamic scanner blocklist excluding RFC1918 and CGNAT ranges.
set -euo pipefail

META_FILE="/etc/amnezia/amneziawg/server.meta.json"
CONF_FILE="/etc/amnezia/amneziawg/awg0.conf"
NFT_RULES="/etc/amnezia/amneziawg/firewall.nft"
NFT_TABLE="glwarp_fw"
LEGACY_TABLE="glwarp_awg"
IFACE="awg0"
SERVER_CIDR="10.66.66.0/24"

if [[ ! -f "${META_FILE}" ]]; then
    echo "[ERROR] Missing ${META_FILE}" >&2
    exit 1
fi

eval "$(python3 -c '
import json, shlex, sys
with open(sys.argv[1], "r", encoding="utf-8") as fh:
    m = json.load(fh)
def out(k, v):
    print(f"{k}={shlex.quote(str(v))}")
out("LISTEN_PORT", int(m.get("listen_port", 443)))
out("HOPPING_RANGE", m.get("hopping_range", "") or "")
out("SSH_PORT", int(m.get("ssh_port", 2222)))
out("EGRESS_IF", m.get("egress_if", ""))
out("DISABLE_IPV6", "1" if m.get("disable_ipv6", True) else "0")
out("ACME_DOMAIN", m.get("domain", "") or "")
' "${META_FILE}")"

if [[ -z "${EGRESS_IF}" ]]; then
    EGRESS_IF="$(ip -4 route show default 2>/dev/null | awk '/default/ {print $5; exit}' || true)"
fi
[[ -n "${EGRESS_IF}" ]] || { echo "[ERROR] Cannot detect egress interface" >&2; exit 1; }

HOP_START=""
HOP_END=""
if [[ "${HOPPING_RANGE}" =~ ^([0-9]+)-([0-9]+)$ ]]; then
    HOP_START="${BASH_REMATCH[1]}"
    HOP_END="${BASH_REMATCH[2]}"
fi

apply_nft() {
    # Remove legacy PostUp table if it still exists
    nft delete table inet "${LEGACY_TABLE}" >/dev/null 2>&1 || true

    local udp_ports_expr="${LISTEN_PORT}"
    local hop_redirect_rule=""
    if [[ -n "${HOP_START}" && -n "${HOP_END}" ]]; then
        if (( 10#${HOP_START} == 10#${HOP_END} )); then
            if (( 10#${HOP_START} != 10#${LISTEN_PORT} )); then
                udp_ports_expr="${LISTEN_PORT}, ${HOP_START}"
                hop_redirect_rule="iifname \"${EGRESS_IF}\" udp dport ${HOP_START} redirect to :${LISTEN_PORT}"
            fi
        else
            udp_ports_expr="${LISTEN_PORT}, ${HOP_START}-${HOP_END}"
            hop_redirect_rule="iifname \"${EGRESS_IF}\" udp dport ${HOP_START}-${HOP_END} redirect to :${LISTEN_PORT}"
        fi
    fi

    local acme_rule=""
    if [[ -n "${ACME_DOMAIN}" ]]; then
        acme_rule="tcp dport 80 ct state new accept"
    fi

    local ipv6_rules=""
    if [[ "${DISABLE_IPV6}" == "0" ]]; then
        ipv6_rules="meta l4proto ipv6-icmp icmpv6 type { nd-neighbor-solicit, nd-neighbor-advert, nd-router-advert, echo-request, destination-unreachable, packet-too-big, time-exceeded } limit rate 15/second burst 30 packets accept"
    fi

    cat > "${NFT_RULES}" <<EOF
table inet ${NFT_TABLE}
delete table inet ${NFT_TABLE}

table inet ${NFT_TABLE} {
    set scanner_blocklist_v4 {
        type ipv4_addr
        flags dynamic, timeout
        timeout 15m
    }

    set exempt_v4 {
        type ipv4_addr
        flags interval
        elements = { 10.0.0.0/8, 127.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16, 100.64.0.0/10 }
    }

    chain input {
        type filter hook input priority filter; policy drop;

        iifname "lo" accept
        ct state invalid drop
        # Drop fragmented IPv4 UDP packets
        ip frag-off & 0x1fff != 0 meta l4proto udp drop
        # Active tunnel/established traffic bypasses all rate limits (preserves 150+ Mbps)
        ct state established,related accept

        # Drop flagged scanners early
        ip saddr @scanner_blocklist_v4 drop

        # Limited ICMP
        ip protocol icmp icmp type { echo-request, destination-unreachable, time-exceeded } limit rate 5/second burst 10 packets accept
        ${ipv6_rules}

        # Decoy nginx + HTTPS API on TCP/443 (never conflicts with AWG UDP/443)
        tcp dport 443 ct state new accept
        ${acme_rule}

        # SSH with per-source-IP new-connection rate limit
        tcp dport ${SSH_PORT} ct state new meter ssh_rl { ip saddr limit rate 10/minute burst 15 packets } accept

        # AWG UDP handshake / new-flow rate limit ONLY (per source IP, generous burst for Jc + I1..I5)
        udp dport { ${udp_ports_expr} } ct state new meter awg_hs_rl { ip saddr limit rate 30/second burst 80 packets } accept

        # Allow loopback traffic from tunnel interface if needed
        iifname "${IFACE}" accept

        # Dynamic scanner auto-block (excludes RFC1918 and CGNAT 100.64.0.0/10)
        ip saddr != @exempt_v4 meta l4proto { tcp, udp } ct state new meter scan_probe { ip saddr limit rate over 40/minute burst 60 packets } add @scanner_blocklist_v4 { ip saddr } drop
    }

    chain forward {
        type filter hook forward priority filter; policy drop;

        ct state invalid drop
        iifname "${IFACE}" tcp flags syn / syn,rst tcp option maxseg size set rt mtu
        oifname "${IFACE}" tcp flags syn / syn,rst tcp option maxseg size set rt mtu
        iifname "${IFACE}" accept
        oifname "${IFACE}" ct state established,related accept
        oifname "${IFACE}" accept
    }

    chain output {
        type filter hook output priority filter; policy accept;
    }

    chain prerouting {
        type nat hook prerouting priority dstnat; policy accept;
        ${hop_redirect_rule}
    }

    chain postrouting {
        type nat hook postrouting priority srcnat; policy accept;
        oifname "${EGRESS_IF}" ip saddr ${SERVER_CIDR} masquerade
    }
}
EOF
    chmod 600 "${NFT_RULES}"
    nft -f "${NFT_RULES}"
}

apply_iptables() {
    # Flush only our custom chains without touching conntrack table
    iptables -N GLWARP_INPUT 2>/dev/null || iptables -F GLWARP_INPUT
    iptables -D INPUT -j GLWARP_INPUT 2>/dev/null || true
    iptables -I INPUT 1 -j GLWARP_INPUT

    iptables -A GLWARP_INPUT -i lo -j ACCEPT
    iptables -A GLWARP_INPUT -m conntrack --ctstate INVALID -j DROP
    iptables -A GLWARP_INPUT -f -p udp -j DROP
    iptables -A GLWARP_INPUT -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT
    iptables -A GLWARP_INPUT -p icmp -m limit --limit 5/sec --limit-burst 10 -j ACCEPT
    iptables -A GLWARP_INPUT -p tcp --dport 443 -m conntrack --ctstate NEW -j ACCEPT
    if [[ -n "${ACME_DOMAIN}" ]]; then
        iptables -A GLWARP_INPUT -p tcp --dport 80 -m conntrack --ctstate NEW -j ACCEPT
    fi
    iptables -A GLWARP_INPUT -p tcp --dport "${SSH_PORT}" -m conntrack --ctstate NEW \
        -m hashlimit --hashlimit-name glwarp_ssh --hashlimit-above 10/min --hashlimit-burst 15 \
        --hashlimit-mode srcip -j DROP
    iptables -A GLWARP_INPUT -p tcp --dport "${SSH_PORT}" -m conntrack --ctstate NEW -j ACCEPT

    iptables -A GLWARP_INPUT -p udp --dport "${LISTEN_PORT}" -m conntrack --ctstate NEW \
        -m hashlimit --hashlimit-name glwarp_awg --hashlimit-above 30/sec --hashlimit-burst 80 \
        --hashlimit-mode srcip -j DROP
    iptables -A GLWARP_INPUT -p udp --dport "${LISTEN_PORT}" -m conntrack --ctstate NEW -j ACCEPT

    local hop_dport=""
    if [[ -n "${HOP_START}" && -n "${HOP_END}" ]]; then
        if (( 10#${HOP_START} == 10#${HOP_END} )); then
            if (( 10#${HOP_START} != 10#${LISTEN_PORT} )); then
                hop_dport="${HOP_START}"
            fi
        else
            hop_dport="${HOP_START}:${HOP_END}"
        fi
    fi

    if [[ -n "${hop_dport}" ]]; then
        iptables -A GLWARP_INPUT -p udp --dport "${hop_dport}" -m conntrack --ctstate NEW \
            -m hashlimit --hashlimit-name glwarp_hop --hashlimit-above 30/sec --hashlimit-burst 80 \
            --hashlimit-mode srcip -j DROP
        iptables -A GLWARP_INPUT -p udp --dport "${hop_dport}" -m conntrack --ctstate NEW -j ACCEPT
    fi

    iptables -A GLWARP_INPUT -i "${IFACE}" -j ACCEPT
    iptables -P INPUT DROP

    # NAT / Port Hopping / Forwarding
    iptables -t nat -N GLWARP_PREROUTING 2>/dev/null || iptables -t nat -F GLWARP_PREROUTING
    iptables -t nat -D PREROUTING -j GLWARP_PREROUTING 2>/dev/null || true
    iptables -t nat -I PREROUTING 1 -j GLWARP_PREROUTING
    if [[ -n "${hop_dport}" ]]; then
        iptables -t nat -A GLWARP_PREROUTING -i "${EGRESS_IF}" -p udp --dport "${hop_dport}" \
            -j REDIRECT --to-ports "${LISTEN_PORT}"
    fi

    iptables -t nat -C POSTROUTING -s "${SERVER_CIDR}" -o "${EGRESS_IF}" -j MASQUERADE 2>/dev/null \
        || iptables -t nat -A POSTROUTING -s "${SERVER_CIDR}" -o "${EGRESS_IF}" -j MASQUERADE

    iptables -C FORWARD -i "${IFACE}" -j ACCEPT 2>/dev/null || iptables -I FORWARD 1 -i "${IFACE}" -j ACCEPT
    iptables -C FORWARD -o "${IFACE}" -m conntrack --ctstate RELATED,ESTABLISHED -j ACCEPT 2>/dev/null \
        || iptables -I FORWARD 1 -o "${IFACE}" -m conntrack --ctstate RELATED,ESTABLISHED -j ACCEPT
    iptables -C FORWARD -o "${IFACE}" -j ACCEPT 2>/dev/null || iptables -I FORWARD 1 -o "${IFACE}" -j ACCEPT
    iptables -t mangle -C FORWARD -p tcp --tcp-flags SYN,RST SYN -i "${IFACE}" -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null \
        || iptables -t mangle -A FORWARD -p tcp --tcp-flags SYN,RST SYN -i "${IFACE}" -j TCPMSS --clamp-mss-to-pmtu
    iptables -t mangle -C FORWARD -p tcp --tcp-flags SYN,RST SYN -o "${IFACE}" -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null \
        || iptables -t mangle -A FORWARD -p tcp --tcp-flags SYN,RST SYN -o "${IFACE}" -j TCPMSS --clamp-mss-to-pmtu

    if [[ "${DISABLE_IPV6}" == "1" ]] && command -v ip6tables >/dev/null 2>&1; then
        ip6tables -C INPUT -i lo -j ACCEPT 2>/dev/null || ip6tables -A INPUT -i lo -j ACCEPT
        ip6tables -C INPUT -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT 2>/dev/null \
            || ip6tables -A INPUT -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT
        ip6tables -P INPUT DROP 2>/dev/null || true
        ip6tables -P FORWARD DROP 2>/dev/null || true
    fi
}

if command -v nft >/dev/null 2>&1 && nft list ruleset >/dev/null 2>&1; then
    apply_nft
elif command -v iptables >/dev/null 2>&1; then
    apply_iptables
else
    echo "[ERROR] Neither nft nor iptables is available." >&2
    exit 1
fi
FWEOF
    chmod 755 "${FIREWALL_SCRIPT}"

    if has_systemd; then
        cat > "${FIREWALL_SERVICE}" <<EOF
[Unit]
Description=GLWARP Stateful Firewall & Port Hopping
After=network-online.target
Wants=network-online.target

[Service]
Type=oneshot
RemainAfterExit=yes
ExecStart=${FIREWALL_SCRIPT}
ExecReload=${FIREWALL_SCRIPT}

[Install]
WantedBy=multi-user.target
EOF
        chmod 644 "${FIREWALL_SERVICE}"
        systemctl daemon-reload
        systemctl enable glwarp-firewall.service >/dev/null 2>&1 || true
    fi
}

apply_firewall_now() {
    if (( SKIP_FIREWALL == 1 )); then
        log_info "Применение файрвола пропущено (--skip-firewall)."
        return 0
    fi
    "${FIREWALL_SCRIPT}"
    # Synchronize ufw only if active so rules never silently conflict
    if command -v ufw >/dev/null 2>&1 && ufw status 2>/dev/null | grep -q "Status: active"; then
        ufw allow 443/tcp >/dev/null 2>&1 || true
        ufw allow "${SSH_PORT_RESOLVED}/tcp" >/dev/null 2>&1 || true
        ufw allow "${AWG_PORT}/udp" >/dev/null 2>&1 || true
        if [[ -n "${HOPPING_RANGE}" ]]; then
            local hr_colon="${HOPPING_RANGE//-/:}"
            ufw allow "${hr_colon}/udp" >/dev/null 2>&1 || true
        fi
        log_info "Обновлены правила ufw для TCP/443, SSH ${SSH_PORT_RESOLVED}/tcp и AWG UDP."
    fi
    log_info "Файрвол применён (TCP/443, SSH=${SSH_PORT_RESOLVED}, UDP=${AWG_PORT}${HOPPING_RANGE:+, hopping=${HOPPING_RANGE}})."
}

build_firewall_hooks() {
    local egress_if="$1"
    # Forwarding/NAT is managed atomically by glwarp-firewall.sh; PostUp simply invokes it when present.
    POST_UP_RULE="test -x ${FIREWALL_SCRIPT} && ${FIREWALL_SCRIPT} || true"
    POST_DOWN_RULE="true"
    log_info "Бэкенд NAT/firewall настроен через ${FIREWALL_SCRIPT} (egress=${egress_if})."
}

# ---------------------------------------------------------------------------
# Nginx decoy site on TCP/443 + TLS + /api/glwarp/ reverse proxy
# ---------------------------------------------------------------------------
install_decoy_and_nginx() {
    if (( SKIP_NGINX == 1 )); then
        log_info "Настройка nginx-заглушки пропущена (--skip-nginx)."
        return 0
    fi

    mkdir -p "${DECOY_WEB_DIR}" "${TLS_DIR}"
    chmod 700 "${TLS_DIR}"

    if [[ ! -f "${DECOY_WEB_DIR}/index.html" ]]; then
        cat > "${DECOY_WEB_DIR}/index.html" <<'HTMLEOF'
<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>Northline Digital Studio</title>
  <style>
    :root{color-scheme:light dark}
    body{font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;margin:0;line-height:1.6;color:#1f2937;background:#f8fafc}
    @media(prefers-color-scheme:dark){body{color:#e5e7eb;background:#0f172a}.card{background:#1e293b;border-color:#334155}}
    header{max-width:860px;margin:0 auto;padding:64px 24px 32px}
    h1{font-size:2.1rem;margin:0 0 12px;letter-spacing:-0.02em}
    p{max-width:620px;margin:0 0 16px;opacity:.85}
    main{max-width:860px;margin:0 auto;padding:0 24px 64px;display:grid;gap:16px;grid-template-columns:repeat(auto-fit,minmax(220px,1fr))}
    .card{background:#fff;border:1px solid #e2e8f0;border-radius:12px;padding:20px}
    .card h2{font-size:1.05rem;margin:0 0 8px}
    footer{max-width:860px;margin:0 auto;padding:24px;font-size:.875rem;opacity:.65;border-top:1px solid rgba(148,163,184,.25)}
  </style>
</head>
<body>
  <header>
    <h1>Northline Digital Studio</h1>
    <p>Independent web engineering, interface design, and technical consulting for growing teams.</p>
  </header>
  <main>
    <section class="card">
      <h2>Product Engineering</h2>
      <p>Clean, maintainable web applications and API integrations built for reliability.</p>
    </section>
    <section class="card">
      <h2>Design Systems</h2>
      <p>Accessible component libraries, documentation, and responsive layout architecture.</p>
    </section>
    <section class="card">
      <h2>Contact</h2>
      <p>General inquiries: hello@northline.example</p>
    </section>
  </main>
  <footer>&copy; 2026 Northline Digital Studio</footer>
</body>
</html>
HTMLEOF
        chmod 644 "${DECOY_WEB_DIR}/index.html"
    fi

    local cert_path="${TLS_CERT_FILE}"
    local key_path="${TLS_KEY_FILE}"
    local endpoint_val="$1"

    # Attempt Let's Encrypt if --domain provided and certbot available
    if [[ -n "${DOMAIN_ARG}" ]] && command -v certbot >/dev/null 2>&1; then
        local le_dir="/etc/letsencrypt/live/${DOMAIN_ARG}"
        if [[ ! -f "${le_dir}/fullchain.pem" ]]; then
            local -a email_args=(--register-unsafely-without-email)
            if [[ -n "${LE_EMAIL}" ]]; then
                email_args=(--email "${LE_EMAIL}")
            fi
            log_info "Запрос TLS-сертификата Let's Encrypt для ${DOMAIN_ARG}..."
            certbot certonly --standalone --non-interactive --agree-tos "${email_args[@]}" \
                -d "${DOMAIN_ARG}" >/dev/null 2>&1 || log_warn "Let's Encrypt не удался; будет использован self-signed сертификат."
        fi
        if [[ -f "${le_dir}/fullchain.pem" && -f "${le_dir}/privkey.pem" ]]; then
            cert_path="${le_dir}/fullchain.pem"
            key_path="${le_dir}/privkey.pem"
        fi
    fi

    # Fallback: self-signed ECDSA P-256 certificate (neutral subject, SAN matching IP/domain)
    if [[ "${cert_path}" == "${TLS_CERT_FILE}" ]] && [[ ! -f "${TLS_CERT_FILE}" || ! -f "${TLS_KEY_FILE}" ]]; then
        local san="DNS:edge-node.local"
        if [[ -n "${DOMAIN_ARG}" ]]; then
            san="DNS:${DOMAIN_ARG}"
        elif is_valid_ipv4 "${endpoint_val}"; then
            san="IP:${endpoint_val},DNS:edge-node.local"
        elif [[ -n "${endpoint_val}" ]]; then
            san="DNS:${endpoint_val}"
        fi
        openssl req -x509 -nodes -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 \
            -keyout "${TLS_KEY_FILE}" -out "${TLS_CERT_FILE}" \
            -days 825 -subj "/CN=edge-node.local" -addext "subjectAltName=${san}" >/dev/null 2>&1
        chmod 600 "${TLS_KEY_FILE}"
        chmod 644 "${TLS_CERT_FILE}"
        log_info "Сгенерирован self-signed ECDSA TLS-сертификат (${san})."
    fi

    if [[ -f "${cert_path}" ]]; then
        ACTIVE_CERT_SHA256="$(openssl x509 -in "${cert_path}" -noout -fingerprint -sha256 2>/dev/null \
            | sed 's/.*=//;s/://g' | tr '[:upper:]' '[:lower:]' || true)"
    fi

    local server_name_val="${DOMAIN_ARG:-_}"
    mkdir -p /etc/nginx/sites-available /etc/nginx/sites-enabled
    cat > "${NGINX_SITE_AVAIL}" <<EOF
server {
    listen 443 ssl http2;
    listen [::]:443 ssl http2;
    server_name ${server_name_val};

    server_tokens off;

    ssl_certificate ${cert_path};
    ssl_certificate_key ${key_path};
    ssl_protocols TLSv1.2 TLSv1.3;
    ssl_prefer_server_ciphers off;

    root ${DECOY_WEB_DIR};
    index index.html;

    location ^~ /api/glwarp/ {
        proxy_pass http://${API_LISTEN_HOST}:${API_LISTEN_PORT}/api/glwarp/;
        proxy_http_version 1.1;
        proxy_set_header Host \$host;
        proxy_set_header X-Real-IP \$remote_addr;
        proxy_set_header X-Forwarded-Proto https;
        proxy_connect_timeout 5s;
        proxy_read_timeout 180s;
        client_max_body_size 64k;
        access_log off;
    }

    location / {
        try_files \$uri \$uri/ =404;
    }
}
EOF
    chmod 644 "${NGINX_SITE_AVAIL}"
    ln -sf "${NGINX_SITE_AVAIL}" "${NGINX_SITE_ENABLED}"
    # Disable default site if it exists to avoid conflicting listeners
    rm -f /etc/nginx/sites-enabled/default

    if nginx -t >/dev/null 2>&1; then
        if has_systemd; then
            systemctl enable nginx >/dev/null 2>&1 || true
            systemctl reload nginx >/dev/null 2>&1 || systemctl restart nginx >/dev/null 2>&1 || true
        else
            nginx -s reload >/dev/null 2>&1 || nginx >/dev/null 2>&1 || true
        fi
        log_info "nginx-заглушка и HTTPS-прокси /api/glwarp/ настроены на TCP/443."
    else
        log_warn "Проверка nginx -t завершилась с ошибкой — проверьте /etc/nginx/sites-available/glwarp-decoy.conf."
    fi
}

# ---------------------------------------------------------------------------
# API token, localhost management API agent & monitoring timer
# ---------------------------------------------------------------------------
ensure_api_token() {
    mkdir -p "${CONFIG_DIR}"
    chmod 700 "${CONFIG_DIR}"
    if [[ ! -s "${API_TOKEN_FILE}" ]] || (( ROTATE_API_TOKEN == 1 )); then
        local token
        token="$(python3 -c 'import secrets; print(secrets.token_hex(32))')"
        local tmp_tok
        tmp_tok="$(mktemp -p "${CONFIG_DIR}" ".tok.XXXXXX")"
        chmod 600 "${tmp_tok}"
        printf '%s\n' "${token}" > "${tmp_tok}"
        mv -f "${tmp_tok}" "${API_TOKEN_FILE}"
        chmod 600 "${API_TOKEN_FILE}"
        log_info "Создан защищённый API-токен (${API_TOKEN_FILE}, права 600)."
    else
        chmod 600 "${API_TOKEN_FILE}"
        log_info "Существующий API-токен сохранён (${API_TOKEN_FILE})."
    fi
}

install_ai_proxy_helper() {
    mkdir -p "${LIBEXEC_DIR}"
    cat > "${AI_PROXY_SCRIPT}" <<'AIEOF'
#!/usr/bin/env bash
# GLWARP AI-Proxy manager: Psiphon (psiphon-tunnel-core) + sing-box TPROXY + nftables.
set -euo pipefail

readonly CONFIG_DIR="/etc/amnezia/amneziawg"
readonly AI_STATE_FILE="${CONFIG_DIR}/ai_proxy.json"
readonly PSIPHON_BIN="/usr/local/bin/psiphon-tunnel-core"
readonly PSIPHON_DIR="/etc/psiphon"
readonly PSIPHON_CONF="${PSIPHON_DIR}/config.json"
readonly PSIPHON_DATA_DIR="/var/lib/psiphon"
readonly PSIPHON_SERVICE="/etc/systemd/system/psiphon-proxy.service"
readonly SINGBOX_BIN="/usr/local/bin/sing-box"
readonly SINGBOX_DIR="/etc/sing-box"
readonly SINGBOX_CONF="${SINGBOX_DIR}/config.json"
readonly SINGBOX_SERVICE="/etc/systemd/system/sing-box.service"
readonly TPROXY_NFT="${SINGBOX_DIR}/tproxy.nft"
readonly TPROXY_SERVICE="/etc/systemd/system/warp-tproxy.service"
readonly IFACE="awg0"
readonly SINGBOX_FALLBACK_TAG="v1.14.10"

die() {
    printf '[ERROR] %s\n' "$*" >&2
    exit 1
}

log_info() {
    printf '[INFO] %s\n' "$*" >&2
}

has_systemd() {
    command -v systemctl >/dev/null 2>&1 && [[ -d /run/systemd/system ]]
}

detect_arch() {
    local arch
    arch="$(uname -m)"
    case "${arch}" in
        x86_64|amd64)
            PSIPHON_ARCH="x86_64"
            SB_ARCH="amd64"
            ;;
        aarch64|arm64)
            PSIPHON_ARCH="arm64"
            SB_ARCH="arm64"
            ;;
        *)
            die "Неподдерживаемая архитектура для AI-прокси: ${arch}."
            ;;
    esac
}

install_psiphon_binary() {
    if [[ -x "${PSIPHON_BIN}" ]]; then
        return 0
    fi
    detect_arch
    local url="https://raw.githubusercontent.com/Psiphon-Labs/psiphon-tunnel-core-binaries/master/linux/psiphon-tunnel-core-${PSIPHON_ARCH}"
    local tmp="${PSIPHON_BIN}.tmp.$$"
    log_info "Загрузка psiphon-tunnel-core (${PSIPHON_ARCH})..."
    if ! curl -fsSL --retry 2 --connect-timeout 15 --max-time 90 "${url}" -o "${tmp}"; then
        rm -f "${tmp}"
        die "Не удалось загрузить psiphon-tunnel-core для архитектуры ${PSIPHON_ARCH} (${url})."
    fi
    if [[ ! -s "${tmp}" ]]; then
        rm -f "${tmp}"
        die "Загруженный бинарник psiphon-tunnel-core пуст."
    fi
    chmod 755 "${tmp}"
    mv -f "${tmp}" "${PSIPHON_BIN}"
    log_info "Установлен ${PSIPHON_BIN}."
}

install_singbox_binary() {
    if [[ -x "${SINGBOX_BIN}" ]]; then
        local cur_ver
        cur_ver="$("${SINGBOX_BIN}" version 2>/dev/null | head -n 1 || true)"
        if [[ "${cur_ver}" =~ 1\.(1[3-9]|[2-9][0-9]) ]]; then
            return 0
        fi
    fi
    detect_arch
    local tag=""
    tag="$(curl -fsSL --connect-timeout 10 --max-time 20 "https://api.github.com/repos/SagerNet/sing-box/releases/latest" 2>/dev/null \
        | python3 -c 'import json,sys; d=json.load(sys.stdin); print(d.get("tag_name",""))' 2>/dev/null || true)"
    if [[ -z "${tag}" || ! "${tag}" =~ ^v[0-9]+\.[0-9]+ ]]; then
        tag="${SINGBOX_FALLBACK_TAG}"
    fi
    local ver="${tag#v}"
    local tarball="sing-box-${ver}-linux-${SB_ARCH}.tar.gz"
    local url="https://github.com/SagerNet/sing-box/releases/download/${tag}/${tarball}"
    local tmp_dir
    tmp_dir="$(mktemp -d -t glwarp-sb.XXXXXX)"
    log_info "Загрузка sing-box ${tag} (${SB_ARCH})..."
    if ! curl -fsSL --retry 2 --connect-timeout 15 --max-time 90 "${url}" -o "${tmp_dir}/${tarball}"; then
        rm -rf "${tmp_dir}"
        die "Не удалось загрузить sing-box ${tag} (${url})."
    fi
    tar -xzf "${tmp_dir}/${tarball}" -C "${tmp_dir}"
    local extracted="${tmp_dir}/sing-box-${ver}-linux-${SB_ARCH}/sing-box"
    if [[ ! -f "${extracted}" ]]; then
        extracted="$(find "${tmp_dir}" -type f -name sing-box | head -n 1 || true)"
    fi
    if [[ -z "${extracted}" || ! -f "${extracted}" ]]; then
        rm -rf "${tmp_dir}"
        die "Бинарник sing-box не найден в архиве ${tarball}."
    fi
    chmod 755 "${extracted}"
    mv -f "${extracted}" "${SINGBOX_BIN}"
    rm -rf "${tmp_dir}"
    log_info "Установлен ${SINGBOX_BIN} (${tag})."
}

write_configs_and_state() {
    local country="$1"
    local presets_csv="$2"
    local custom_csv="$3"
    local enabled_flag="$4"

    mkdir -p "${CONFIG_DIR}" "${PSIPHON_DIR}" "${PSIPHON_DATA_DIR}" "${SINGBOX_DIR}"
    chmod 755 "${PSIPHON_DIR}" "${PSIPHON_DATA_DIR}" "${SINGBOX_DIR}"

    python3 - "${country}" "${presets_csv}" "${custom_csv}" "${enabled_flag}" "${PSIPHON_CONF}" "${SINGBOX_CONF}" "${AI_STATE_FILE}" <<'PYEOF'
import json, os, re, sys, tempfile

country = (sys.argv[1] or "NL").strip().upper()
presets_raw = sys.argv[2] or ""
custom_raw = sys.argv[3] or ""
enabled_flag = sys.argv[4] == "1"
psiphon_conf = sys.argv[5]
singbox_conf = sys.argv[6]
state_file = sys.argv[7]

ALLOWED_COUNTRIES = {"NL", "DE", "GB", "FR", "CH", "SE", "FI", "AT", "US", "CA", "JP", "SG"}
if country not in ALLOWED_COUNTRIES:
    raise SystemExit(f"Некорректная страна: {country}")

DOMAIN_RE = re.compile(r"^[a-z0-9]([a-z0-9.-]{0,251}[a-z0-9])?$")

presets = []
for p in presets_raw.split(","):
    p = p.strip().lower()
    if p in ("google_ai", "openai", "claude") and p not in presets:
        presets.append(p)

custom_domains = []
for d in custom_raw.split(","):
    d = d.strip().lower().lstrip(".")
    if d and ".." not in d and DOMAIN_RE.match(d) and d not in custom_domains:
        custom_domains.append(d)

GOOGLE_AI_EXACT = [
    "google.com",
    "www.google.com",
]

GOOGLE_AI_SUFFIXES = [
    "robinfrontend-pa.googleapis.com",
    "robin-pa.googleapis.com",
    "assistant-s3-pa.googleapis.com",
    "scone-pa.clients6.google.com",
    "geller-pa.googleapis.com",
    "proactivebackend-pa.googleapis.com",
    "waa-pa.clients6.google.com",
    "gemini.google.com",
    "gemini.google",
    "gemini.googleapis.com",
    "bard.google.com",
    "aistudio.google.com",
    "makersuite.google.com",
    "generativelanguage.googleapis.com",
    "generativelanguage.google.com",
    "alkalimakersuite-pa.clients6.google.com",
    "webchannel-alkalimakersuite-pa.clients6.google.com",
    "alkalicore-pa.clients6.google.com",
    "notebooklm.google.com",
    "notebooklm.google",
    "notebooklm-pa.googleapis.com",
    "labs.google",
    "labs.google.com",
    "deepmind.google",
    "deepmind.com",
    "aisandbox-pa.googleapis.com",
    "aisandbox-pa.clients6.google.com",
    "aiplatform.googleapis.com",
    "vertexai.google.com",
    "ai.google.dev",
    "ai.google",
    "antigravity.google",
    "cloudcode-pa.googleapis.com",
    "daily-cloudcode-pa.sandbox.googleapis.com",
    "autopush-cloudcode-pa.sandbox.googleapis.com",
    "cloudaicompanion.googleapis.com",
    "aida.googleapis.com",
    "jules.google.com",
    "stitch.withgoogle.com",
    "opal.withgoogle.com",
    "opal.google",
    "aitestkitchen.withgoogle.com",
    "idx.google.com",
    "studio.firebase.google.com",
    "flow.google",
    "whisk.google",
    "mariner.google",
]

OPENAI_SUFFIXES = [
    "chatgpt.com",
    "openai.com",
    "oaistatic.com",
    "oaiusercontent.com",
    "auth0.openai.com",
    "sora.com",
]

CLAUDE_SUFFIXES = [
    "claude.ai",
    "anthropic.com",
    "claude.com",
]

exact_domains = []
suffix_domains = []
if "google_ai" in presets:
    exact_domains.extend(GOOGLE_AI_EXACT)
    suffix_domains.extend(GOOGLE_AI_SUFFIXES)
if "openai" in presets:
    suffix_domains.extend(OPENAI_SUFFIXES)
if "claude" in presets:
    suffix_domains.extend(CLAUDE_SUFFIXES)
for d in custom_domains:
    if d not in suffix_domains and d not in exact_domains:
        suffix_domains.append(d)

def write_atomic(path, obj, mode=0o644):
    parent = os.path.dirname(path)
    os.makedirs(parent, exist_ok=True)
    fd, tmp = tempfile.mkstemp(dir=parent, prefix=".tmp.")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump(obj, fh, indent=2, ensure_ascii=False)
            fh.write("\n")
        os.chmod(tmp, mode)
        os.replace(tmp, path)
    except Exception:
        try:
            os.unlink(tmp)
        except OSError:
            pass
        raise

psiphon_cfg = {
    "PropagationChannelId": "FFFFFFFFFFFFFFFF",
    "SponsorId": "FFFFFFFFFFFFFFFF",
    "RemoteServerListUrl": "https://s3.amazonaws.com//psiphon/web/mjr4-p23r-puwl/server_list_compressed",
    "RemoteServerListSignaturePublicKey": (
        "MIICIDANBgkqhkiG9w0BAQEFAAOCAg0AMIICCAKCAgEAt7Ls+/39r+T6zNW7GiVpJfzq/x"
        "vL9SBH5rIFnk0RXYEYavax3WS6HOD35eTAqn8AniOwiH+DOkvgSKF2caqk/y1dfq47Pdym"
        "twzp9ikpB1C5OfAysXzBiwVJlCdajBKvBZDerV1cMvRzCKvKwRmvDmHgphQQ7WfXIGbRbm"
        "mk6opMBh3roE42KcotLFtqp0RRwLtcBRNtCdsrVsjiI1Lqz/lH+T61sGjSjQ3CHMuZYSQJ"
        "Zo/KrvzgQXpkaCTdbObxHqb6/+i1qaVOfEsvjoiyzTxJADvSytVtcTjijhPEV6XskJVHE1"
        "Zgl+7rATr/pDQkw6DPCNBS1+Y6fy7GstZALQXwEDN/qhQI9kWkHijT8ns+i1vGg00Mk/6J"
        "75arLhqcodWsdeG/M/moWgqQAnlZAGVtJI1OgeF5fsPpXu4kctOfuZlGjVZXQNW34aOzm8"
        "r8S0eVZitPlbhcPiR4gT/aSMz/wd8lZlzZYsje/Jr8u/YtlwjjreZrGRmG8KMOzukV3lLm"
        "MppXFMvl4bxv6YFEmIuTsOhbLTwFgh7KYNjodLj/LsqRVfwz31PgWQFTEPICV7GCvgVlPR"
        "xnofqKSjgTWI4mxDhBpVcATvaoBl1L/6WLbFvBsoAUBItWwctO2xalKxF5szhGm8lccoc5"
        "MZr8kfE0uxMgsxz4er68iCID+rsCAQM="
    ),
    "EgressRegion": country,
    "ListenInterface": "",
    "LocalSocksProxyPort": 8086,
    "DisableLocalHTTPProxy": True,
    "EmitDiagnosticNotices": False,
    "DataRootDirectory": "/var/lib/psiphon",
}
write_atomic(psiphon_conf, psiphon_cfg, 0o600)

rules = [{"action": "sniff"}]
if exact_domains or suffix_domains:
    quic_reject = {"network": "udp", "port": 443, "action": "reject"}
    proxy_rule = {"outbound": "psiphon-out"}
    if exact_domains:
        quic_reject["domain"] = exact_domains
        proxy_rule["domain"] = exact_domains
    if suffix_domains:
        quic_reject["domain_suffix"] = suffix_domains
        proxy_rule["domain_suffix"] = suffix_domains
    rules.append(quic_reject)
    rules.append(proxy_rule)

singbox_cfg = {
    "log": {"level": "warn", "timestamp": True},
    "inbounds": [
        {
            "type": "tproxy",
            "tag": "tproxy-in",
            "listen": "127.0.0.1",
            "listen_port": 12345,
        },
        {
            "type": "socks",
            "tag": "socks-in",
            "listen": "127.0.0.1",
            "listen_port": 10808,
        },
    ],
    "outbounds": [
        {
            "type": "socks",
            "tag": "psiphon-out",
            "server": "127.0.0.1",
            "server_port": 8086,
            "version": "5",
        },
        {
            "type": "direct",
            "tag": "direct",
        },
    ],
    "route": {
        "rules": rules,
        "final": "direct",
    },
}
write_atomic(singbox_conf, singbox_cfg, 0o644)

prev = {}
try:
    with open(state_file, "r", encoding="utf-8") as fh:
        prev = json.load(fh)
except Exception:
    prev = {}

prev.update({
    "installed": True,
    "enabled": enabled_flag,
    "country": country,
    "presets": presets,
    "custom_domains": custom_domains,
})
write_atomic(state_file, prev, 0o600)
PYEOF

    "${SINGBOX_BIN}" check -c "${SINGBOX_CONF}" || die "Ошибка валидации конфига sing-box (${SINGBOX_CONF})."
}

write_tproxy_and_units() {
    mkdir -p "${SINGBOX_DIR}"
    cat > "${TPROXY_NFT}" <<EOF
table inet warp_tproxy {}
delete table inet warp_tproxy

table inet warp_tproxy {
    chain prerouting {
        type filter hook prerouting priority mangle; policy accept;
        iifname != "${IFACE}" return
        ip daddr { 10.0.0.0/8, 100.64.0.0/10, 127.0.0.0/8, 169.254.0.0/16, 172.16.0.0/12, 192.168.0.0/16, 224.0.0.0/4, 240.0.0.0/4 } return
        ip6 daddr { ::1/128, fc00::/7, fe80::/10, ff00::/8 } return
        meta nfproto ipv4 meta l4proto tcp tcp dport { 80, 443 } meta mark set 1 tproxy ip to 127.0.0.1:12345 accept
        meta nfproto ipv4 meta l4proto udp udp dport 443 meta mark set 1 tproxy ip to 127.0.0.1:12345 accept
    }
}
EOF
    chmod 644 "${TPROXY_NFT}"

    if has_systemd; then
        cat > "${PSIPHON_SERVICE}" <<EOF
[Unit]
Description=GLWARP Psiphon SOCKS5 Proxy for AI Services
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
ExecStart=${PSIPHON_BIN} -config ${PSIPHON_CONF}
WorkingDirectory=${PSIPHON_DATA_DIR}
Restart=always
RestartSec=3

[Install]
WantedBy=multi-user.target
EOF

        cat > "${SINGBOX_SERVICE}" <<EOF
[Unit]
Description=GLWARP sing-box TPROXY for AI Services
After=network-online.target psiphon-proxy.service
Wants=psiphon-proxy.service

[Service]
Type=simple
ExecStartPre=${SINGBOX_BIN} check -c ${SINGBOX_CONF}
ExecStart=${SINGBOX_BIN} run -c ${SINGBOX_CONF}
Restart=on-failure
RestartSec=3
AmbientCapabilities=CAP_NET_ADMIN CAP_NET_BIND_SERVICE CAP_NET_RAW
CapabilityBoundingSet=CAP_NET_ADMIN CAP_NET_BIND_SERVICE CAP_NET_RAW

[Install]
WantedBy=multi-user.target
EOF

        cat > "${TPROXY_SERVICE}" <<EOF
[Unit]
Description=GLWARP nftables TPROXY rules for sing-box AI proxy
After=sing-box.service
BindsTo=sing-box.service

[Service]
Type=oneshot
RemainAfterExit=yes
ExecStart=/bin/sh -c 'sysctl -w net.ipv4.conf.all.rp_filter=2 net.ipv4.conf.${IFACE}.rp_filter=2 >/dev/null 2>&1 || true; ip rule del fwmark 1 table 100 2>/dev/null || true; ip rule add fwmark 1 table 100; ip route replace local 0.0.0.0/0 dev lo table 100; nft -f ${TPROXY_NFT}'
ExecStop=/bin/sh -c 'nft delete table inet warp_tproxy 2>/dev/null || true; ip rule del fwmark 1 table 100 2>/dev/null || true; ip route flush table 100 2>/dev/null || true'

[Install]
WantedBy=multi-user.target
EOF
        chmod 644 "${PSIPHON_SERVICE}" "${SINGBOX_SERVICE}" "${TPROXY_SERVICE}"
        systemctl daemon-reload
    fi
}

wait_psiphon_exit() {
    local max_wait="${1:-25}"
    local elapsed=0
    local trace=""
    while (( elapsed < max_wait )); do
        trace="$(curl -fsS --socks5-hostname 127.0.0.1:8086 --connect-timeout 4 --max-time 6 https://www.cloudflare.com/cdn-cgi/trace 2>/dev/null || true)"
        if [[ -n "${trace}" && "${trace}" == *"ip="* ]]; then
            local ip loc
            ip="$(printf '%s\n' "${trace}" | awk -F= '$1=="ip"{print $2; exit}')"
            loc="$(printf '%s\n' "${trace}" | awk -F= '$1=="loc"{print $2; exit}')"
            python3 - "${AI_STATE_FILE}" "${ip}" "${loc}" <<'PYEOF'
import json, os, sys, tempfile
path, ip, loc = sys.argv[1], sys.argv[2], sys.argv[3]
data = {}
try:
    with open(path, "r", encoding="utf-8") as fh:
        data = json.load(fh)
except Exception:
    data = {}
data["exit_ip"] = ip
data["exit_country"] = loc
parent = os.path.dirname(path)
os.makedirs(parent, exist_ok=True)
fd, tmp = tempfile.mkstemp(dir=parent, prefix=".state.")
with os.fdopen(fd, "w", encoding="utf-8") as fh:
    json.dump(data, fh, indent=2, ensure_ascii=False)
os.chmod(tmp, 0o600)
os.replace(tmp, path)
PYEOF
            log_info "Psiphon подключён: выходной IP=${ip}, страна=${loc}."
            return 0
        fi
        sleep 2
        elapsed=$((elapsed + 2))
    done
    log_info "Psiphon запускается (туннель ещё устанавливается)."
    return 0
}

clear_ai_proxy_exit_state() {
    python3 - "${AI_STATE_FILE}" <<'PYEOF'
import json, os, sys, tempfile
path = sys.argv[1]
data = {}
try:
    with open(path, "r", encoding="utf-8") as fh:
        data = json.load(fh)
except Exception:
    data = {}
data["exit_ip"] = ""
data["exit_country"] = ""
parent = os.path.dirname(path)
os.makedirs(parent, exist_ok=True)
fd, tmp = tempfile.mkstemp(dir=parent, prefix=".state.")
try:
    with os.fdopen(fd, "w", encoding="utf-8") as fh:
        json.dump(data, fh, indent=2, ensure_ascii=False)
    os.chmod(tmp, 0o600)
    os.replace(tmp, path)
except Exception:
    try:
        os.unlink(tmp)
    except OSError:
        pass
    raise
PYEOF
}

update_state_enabled() {
    local flag="$1"
    python3 - "${AI_STATE_FILE}" "${flag}" <<'PYEOF'
import json, os, sys, tempfile
path, flag = sys.argv[1], sys.argv[2] == "1"
data = {}
try:
    with open(path, "r", encoding="utf-8") as fh:
        data = json.load(fh)
except Exception:
    data = {}
data["enabled"] = flag
parent = os.path.dirname(path)
os.makedirs(parent, exist_ok=True)
fd, tmp = tempfile.mkstemp(dir=parent, prefix=".state.")
with os.fdopen(fd, "w", encoding="utf-8") as fh:
    json.dump(data, fh, indent=2, ensure_ascii=False)
os.chmod(tmp, 0o600)
os.replace(tmp, path)
PYEOF
}

CMD="${1:-}"
shift || true

COUNTRY="NL"
PRESETS="google_ai"
CUSTOM_DOMAINS=""
while (( $# > 0 )); do
    case "$1" in
        --country) COUNTRY="${2:-NL}"; shift 2 ;;
        --presets) PRESETS="${2:-}"; shift 2 ;;
        --custom-domains) CUSTOM_DOMAINS="${2:-}"; shift 2 ;;
        *) shift ;;
    esac
done

case "${CMD}" in
    install)
        install_psiphon_binary
        install_singbox_binary
        write_configs_and_state "${COUNTRY}" "${PRESETS}" "${CUSTOM_DOMAINS}" "1"
        write_tproxy_and_units
        if has_systemd; then
            systemctl enable psiphon-proxy.service sing-box.service warp-tproxy.service >/dev/null 2>&1 || true
            systemctl restart psiphon-proxy.service
            systemctl restart sing-box.service
            systemctl restart warp-tproxy.service
        fi
        wait_psiphon_exit 24
        ;;
    configure)
        [[ -x "${SINGBOX_BIN}" ]] || die "sing-box не установлен. Сначала выполните установку AI-прокси."
        local_enabled="0"
        if has_systemd && systemctl is-active --quiet sing-box.service; then
            local_enabled="1"
        fi
        prev_country="$(python3 - "${AI_STATE_FILE}" "${PSIPHON_CONF}" <<'PYEOF'
import json, sys
for path, key in ((sys.argv[1], "country"), (sys.argv[2], "EgressRegion")):
    try:
        with open(path, "r", encoding="utf-8") as fh:
            val = str(json.load(fh).get(key) or "").strip().upper()
            if val:
                print(val)
                raise SystemExit(0)
    except SystemExit:
        raise
    except Exception:
        pass
PYEOF
)"
        new_country_upper="${COUNTRY^^}"
        if [[ -n "${prev_country}" && "${prev_country}" != "${new_country_upper}" ]]; then
            clear_ai_proxy_exit_state
        fi
        write_configs_and_state "${COUNTRY}" "${PRESETS}" "${CUSTOM_DOMAINS}" "${local_enabled}"
        if has_systemd && [[ "${local_enabled}" == "1" ]]; then
            systemctl restart psiphon-proxy.service
            systemctl restart sing-box.service
            systemctl restart warp-tproxy.service
            wait_psiphon_exit 20
        fi
        ;;
    enable)
        [[ -x "${PSIPHON_BIN}" && -x "${SINGBOX_BIN}" ]] || die "AI-прокси не установлен."
        "${SINGBOX_BIN}" check -c "${SINGBOX_CONF}" || die "Ошибка валидации конфига sing-box."
        update_state_enabled "1"
        if has_systemd; then
            systemctl enable psiphon-proxy.service sing-box.service warp-tproxy.service >/dev/null 2>&1 || true
            systemctl restart psiphon-proxy.service
            systemctl restart sing-box.service
            systemctl restart warp-tproxy.service
        fi
        wait_psiphon_exit 20
        ;;
    disable)
        update_state_enabled "0"
        clear_ai_proxy_exit_state
        if has_systemd; then
            systemctl stop warp-tproxy.service >/dev/null 2>&1 || true
            systemctl stop sing-box.service >/dev/null 2>&1 || true
            systemctl stop psiphon-proxy.service >/dev/null 2>&1 || true
            systemctl disable warp-tproxy.service sing-box.service psiphon-proxy.service >/dev/null 2>&1 || true
        fi
        nft delete table inet warp_tproxy 2>/dev/null || true
        ip rule del fwmark 1 table 100 2>/dev/null || true
        ip route flush table 100 2>/dev/null || true
        ;;
    rotate)
        [[ -x "${PSIPHON_BIN}" ]] || die "Psiphon не установлен."
        clear_ai_proxy_exit_state
        if has_systemd; then
            systemctl restart psiphon-proxy.service
        fi
        wait_psiphon_exit 24
        ;;
    update-units)
        write_tproxy_and_units
        if has_systemd && systemctl is-active --quiet warp-tproxy.service; then
            systemctl restart warp-tproxy.service >/dev/null 2>&1 || true
        fi
        ;;
    *)
        die "Использование: $0 {install|configure|enable|disable|rotate|update-units} [--country CC] [--presets ...] [--custom-domains ...]"
        ;;
esac
AIEOF
    chmod 755 "${AI_PROXY_SCRIPT}"
}

install_api_agent() {
    if (( SKIP_API == 1 )); then
        log_info "Установка API-агента пропущена (--skip-api)."
        return 0
    fi

    ensure_api_token
    install_ai_proxy_helper
    mkdir -p "${LIBEXEC_DIR}"

    cat > "${API_SCRIPT}" <<'APIEOF'
#!/usr/bin/env python3
"""GLWARP lightweight localhost stats & management API (stdlib only).
Listens strictly on 127.0.0.1:18443 behind nginx HTTPS /api/glwarp/.
Never logs Authorization headers, API tokens, or private keys.
"""
import base64
import concurrent.futures
import datetime
import hmac
import json
import os
import re
import subprocess
import sys
import tempfile
import threading
import time
import urllib.parse
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse

try:
    import fcntl
except ImportError:
    fcntl = None

API_VERSION = 3
CONFIG_DIR = "/etc/amnezia/amneziawg"
CONF_FILE = os.path.join(CONFIG_DIR, "awg0.conf")
CLIENTS_DIR = os.path.join(CONFIG_DIR, "clients")
TOKEN_FILE = os.path.join(CONFIG_DIR, "api.token")
META_FILE = os.path.join(CONFIG_DIR, "server.meta.json")
TRAFFIC_FILE = os.path.join(CONFIG_DIR, "traffic_state.json")
TRAFFIC_LOCK_FILE = "/var/lib/glwarp/traffic_state.lock"
MONITOR_FILE = os.path.join(CONFIG_DIR, "monitor_state.json")
AI_PROXY_FILE = os.path.join(CONFIG_DIR, "ai_proxy.json")
INSTALL_SCRIPT = "/usr/local/sbin/glwarp-awg31"
AI_PROXY_SCRIPT = "/usr/local/libexec/glwarp-ai-proxy.sh"
PSIPHON_BIN = "/usr/local/bin/psiphon-tunnel-core"
PSIPHON_CONF = "/etc/psiphon/config.json"
SINGBOX_BIN = "/usr/local/bin/sing-box"
SINGBOX_CONF = "/etc/sing-box/config.json"
AWG_BIN = "/usr/bin/awg"
AWG_QUICK_BIN = "/usr/bin/awg-quick"
GO_MARKER = os.path.join(CONFIG_DIR, ".glwarp-go-version")
IFACE = "awg0"

NAME_RE = re.compile(r"^[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}$")
PEER_ID_RE = re.compile(r"^[a-zA-Z0-9._/+=-]{1,64}$")
DOMAIN_RE = re.compile(r"^[a-zA-Z0-9]([a-zA-Z0-9.-]{0,251}[a-zA-Z0-9])?$")
HOP_RE = re.compile(r"^([0-9]{4,5})-([0-9]{4,5})$")
ALLOWED_AWG_MODES = {"standard", "enhanced", "custom", "awg2", "off"}
ALLOWED_JUNK_PRESETS = {"standard", "std", "balanced", "bal", "light", "minimal", "min", "none"}
ALLOWED_AI_COUNTRIES = {"NL", "DE", "GB", "FR", "CH", "SE", "FI", "AT", "US", "CA", "JP", "SG"}
ALLOWED_AI_PRESETS = {"google_ai", "openai", "claude"}
RESTRICTED_COUNTRIES = {"RU", "BY", "IR", "KP", "SY", "CU"}

STATE_LOCK = threading.Lock()


def read_text_safe(path):
    try:
        with open(path, "r", encoding="utf-8") as fh:
            return fh.read()
    except OSError:
        return ""


def read_json_safe(path, default=None):
    try:
        with open(path, "r", encoding="utf-8") as fh:
            return json.load(fh)
    except Exception:
        return {} if default is None else default


def write_json_atomic(path, data, mode=0o600):
    parent = os.path.dirname(path)
    os.makedirs(parent, exist_ok=True)
    fd, tmp = tempfile.mkstemp(dir=parent, prefix=".state.")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump(data, fh, ensure_ascii=False, indent=2)
        os.chmod(tmp, mode)
        os.replace(tmp, path)
    except Exception:
        try:
            os.unlink(tmp)
        except OSError:
            pass


def load_token():
    return read_text_safe(TOKEN_FILE).strip()


def parse_conf_file(path):
    iface = {}
    peers = []
    section = ""
    pending_comment = ""
    cur_peer = None
    try:
        with open(path, "r", encoding="utf-8") as fh:
            for raw in fh:
                line = raw.strip()
                if not line:
                    continue
                if line.startswith("# GLWARP-CLIENT:"):
                    pending_comment = line.split(":", 1)[1].strip()
                    continue
                if line.startswith("#") or line.startswith(";"):
                    continue
                if line.startswith("[") and line.endswith("]"):
                    section = line[1:-1].strip().lower()
                    if section == "peer":
                        cur_peer = {"name": pending_comment}
                        peers.append(cur_peer)
                        pending_comment = ""
                    else:
                        cur_peer = None
                    continue
                if "=" not in line:
                    continue
                k, v = line.split("=", 1)
                k = k.strip().lower()
                v = v.strip()
                if section == "interface":
                    iface[k] = v
                elif section == "peer" and cur_peer is not None:
                    cur_peer[k] = v
    except OSError:
        pass
    return iface, peers


def get_iface_counters(iface_name=IFACE):
    base = f"/sys/class/net/{iface_name}/statistics"
    try:
        rx = int(read_text_safe(os.path.join(base, "rx_bytes")).strip() or "0")
        tx = int(read_text_safe(os.path.join(base, "tx_bytes")).strip() or "0")
        return max(0, rx), max(0, tx)
    except ValueError:
        return 0, 0


def get_awg_dump(iface_name=IFACE):
    peers = {}
    try:
        res = subprocess.run(
            [AWG_BIN, "show", iface_name, "dump"],
            capture_output=True, text=True, timeout=5, check=False
        )
        if res.returncode != 0:
            return peers
        lines = res.stdout.strip().splitlines()
        for line in lines[1:]:
            parts = line.split("\t")
            if len(parts) >= 8:
                pub = parts[0].strip()
                peers[pub] = {
                    "allowed_ips": parts[3].strip(),
                    "latest_handshake": int(parts[4]) if parts[4].isdigit() else 0,
                    "rx_bytes": int(parts[5]) if parts[5].isdigit() else 0,
                    "tx_bytes": int(parts[6]) if parts[6].isdigit() else 0,
                }
    except Exception:
        pass
    return peers


@contextmanager
def file_lock(lock_path):
    fh = None
    try:
        parent = os.path.dirname(lock_path)
        if parent:
            os.makedirs(parent, exist_ok=True)
        if fcntl is not None:
            fh = open(lock_path, "a+", encoding="utf-8")
            fcntl.flock(fh.fileno(), fcntl.LOCK_EX)
        yield
    finally:
        if fh is not None:
            try:
                if fcntl is not None:
                    fcntl.flock(fh.fileno(), fcntl.LOCK_UN)
            except OSError:
                pass
            try:
                fh.close()
            except OSError:
                pass


def update_traffic_state(raw_rx, raw_tx):
    now = datetime.datetime.now(datetime.timezone.utc)
    day_key = now.strftime("%Y-%m-%d")
    month_key = now.strftime("%Y-%m")
    with STATE_LOCK, file_lock(TRAFFIC_LOCK_FILE):
        st = read_json_safe(TRAFFIC_FILE, {})
        last_rx = int(st.get("last_rx", raw_rx))
        last_tx = int(st.get("last_tx", raw_tx))
        delta_rx = raw_rx - last_rx if raw_rx >= last_rx else raw_rx
        delta_tx = raw_tx - last_tx if raw_tx >= last_tx else raw_tx
        total_rx = int(st.get("total_rx", raw_rx)) + delta_rx
        total_tx = int(st.get("total_tx", raw_tx)) + delta_tx
        if st.get("day_key") != day_key:
            rx_today, tx_today = delta_rx, delta_tx
        else:
            rx_today = int(st.get("rx_today", 0)) + delta_rx
            tx_today = int(st.get("tx_today", 0)) + delta_tx
        if st.get("month_key") != month_key:
            rx_month, tx_month = delta_rx, delta_tx
        else:
            rx_month = int(st.get("rx_month", 0)) + delta_rx
            tx_month = int(st.get("tx_month", 0)) + delta_tx
        next_st = {
            "last_rx": raw_rx,
            "last_tx": raw_tx,
            "total_rx": max(total_rx, raw_rx),
            "total_tx": max(total_tx, raw_tx),
            "day_key": day_key,
            "rx_today": rx_today,
            "tx_today": tx_today,
            "month_key": month_key,
            "rx_month": rx_month,
            "tx_month": tx_month,
            "updated_at": int(time.time()),
        }
        write_json_atomic(TRAFFIC_FILE, next_st, 0o600)
        return {
            "rx_bytes": next_st["total_rx"],
            "tx_bytes": next_st["total_tx"],
            "rx_today": next_st["rx_today"],
            "tx_today": next_st["tx_today"],
            "rx_month": next_st["rx_month"],
            "tx_month": next_st["tx_month"],
        }


def get_uptime_seconds():
    try:
        return int(float(read_text_safe("/proc/uptime").split()[0]))
    except Exception:
        return 0


def get_load_average():
    try:
        parts = read_text_safe("/proc/loadavg").split()
        return f"{parts[0]} / {parts[1]} / {parts[2]}"
    except Exception:
        return ""


def get_service_active(unit):
    try:
        res = subprocess.run(
            ["systemctl", "is-active", unit],
            capture_output=True, text=True, timeout=3, check=False
        )
        return res.stdout.strip() == "active"
    except Exception:
        return False


def extract_between(text, begin_marker, end_marker):
    lines = text.replace("\r\n", "\n").splitlines()
    try:
        b = next(i for i, l in enumerate(lines) if l.strip() == begin_marker)
        e = next(i for i in range(b + 1, len(lines)) if lines[i].strip() == end_marker)
        return "\n".join(lines[b + 1:e]).strip()
    except StopIteration:
        return ""


def build_ai_proxy_status():
    state = read_json_safe(AI_PROXY_FILE, {})
    psiphon_cfg = read_json_safe(PSIPHON_CONF, {})
    installed = bool(
        (os.path.isfile(PSIPHON_BIN) and os.path.isfile(SINGBOX_BIN))
        or (os.path.isfile(PSIPHON_CONF) and os.path.isfile(SINGBOX_CONF))
    )
    psiphon_active = get_service_active("psiphon-proxy")
    singbox_active = get_service_active("sing-box")
    tproxy_active = get_service_active("warp-tproxy")
    enabled = bool(installed and psiphon_active and singbox_active and tproxy_active)

    country = str(state.get("country") or psiphon_cfg.get("EgressRegion") or "NL").strip().upper()
    if country not in ALLOWED_AI_COUNTRIES:
        country = "NL"

    raw_presets = state.get("presets")
    if isinstance(raw_presets, list):
        presets = [str(p).strip().lower() for p in raw_presets if str(p).strip().lower() in ALLOWED_AI_PRESETS]
    else:
        presets = ["google_ai"]

    raw_custom = state.get("custom_domains")
    if isinstance(raw_custom, list):
        custom_domains = [str(d).strip().lower() for d in raw_custom if str(d).strip()]
    else:
        custom_domains = []

    return {
        "installed": installed,
        "enabled": enabled,
        "country": country,
        "presets": presets,
        "custom_domains": custom_domains,
        "psiphon_status": "active" if psiphon_active else "inactive",
        "singbox_status": "active" if singbox_active else "inactive",
        "tproxy_status": "active" if tproxy_active else "inactive",
        "exit_ip": str(state.get("exit_ip") or ""),
        "exit_country": str(state.get("exit_country") or ""),
    }


def curl_probe(url, proxy=None, want_body=False, follow=True, timeout=7):
    cmd = [
        "curl", "-sS", "-4",
        "--connect-timeout", str(min(5, timeout)),
        "--max-time", str(timeout),
        "-A", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36",
    ]
    if proxy:
        cmd += ["--socks5-hostname", proxy]
    if follow:
        cmd += ["-L", "--max-redirs", "3"]
    if want_body:
        cmd += ["-w", "\n__GLWARP_META__%{http_code} %{url_effective}"]
    else:
        cmd += ["-o", "/dev/null", "-w", "%{http_code} %{url_effective}"]
    cmd.append(url)
    try:
        res = subprocess.run(cmd, capture_output=True, text=True, errors="replace", timeout=timeout + 2, check=False)
        out = res.stdout or ""
        if want_body:
            marker = "\n__GLWARP_META__"
            if marker in out:
                body, meta = out.rsplit(marker, 1)
            else:
                body, meta = out, ""
            parts = meta.strip().split(" ", 1)
            code = int(parts[0]) if parts and parts[0].isdigit() else 0
            eff_url = parts[1].strip() if len(parts) > 1 else url
            return code, eff_url, body
        parts = out.strip().split(" ", 1)
        code = int(parts[0]) if parts and parts[0].isdigit() else 0
        eff_url = parts[1].strip() if len(parts) > 1 else url
        return code, eff_url, ""
    except Exception:
        return 0, url, ""


def parse_cf_trace(body):
    ip, loc = "", ""
    for line in (body or "").splitlines():
        if line.startswith("ip="):
            ip = line.split("=", 1)[1].strip()
        elif line.startswith("loc="):
            loc = line.split("=", 1)[1].strip().upper()
    return ip, loc


def parse_youtube_country(body):
    if not body:
        return ""
    for pat in (r'"countryCode"\s*:\s*"([A-Z]{2})"', r'"gl"\s*:\s*"([A-Z]{2})"'):
        m = re.search(pat, body)
        if m:
            return m.group(1).upper()
    return ""


def probe_gemini_access(proxy=None, timeout=7):
    code, _, body = curl_probe(
        "https://generativelanguage.googleapis.com/v1beta/models",
        proxy=proxy, want_body=True, follow=False, timeout=timeout,
    )
    low = (body or "").lower()
    if "user location is not supported" in low or "location is not supported" in low:
        return code, False, True
    if code in (200, 401, 403):
        return code, True, False

    g_code, g_url, g_body = curl_probe(
        "https://gemini.google.com/app",
        proxy=proxy, want_body=True, follow=True, timeout=timeout,
    )
    g_low_url = (g_url or "").lower()
    g_low_body = (g_body or "").lower()
    blocked_markers = (
        "/sorry/",
        "unsupported",
        "not available in your country",
        "gemini isn't currently supported",
    )
    if any(m in g_low_url or m in g_low_body for m in blocked_markers):
        return g_code, False, True
    if g_code in (200, 301, 302, 307, 308):
        return g_code, True, False
    return code or g_code, False, False


def probe_openai_access(proxy=None, timeout=7):
    code, _, body = curl_probe(
        "https://api.openai.com/v1/models",
        proxy=proxy, want_body=True, follow=False, timeout=timeout,
    )
    low = (body or "").lower()
    if "unsupported_country_region_territory" in low or "country, region, or territory not supported" in low:
        return code, False
    if code in (200, 401):
        return code, True
    if code == 403:
        if "unsupported" in low or "country" in low or "region" in low:
            return code, False
        if any(tok in low for tok in ("authentication", "api key", "bearer", "authorization")):
            return code, True
        return code, False
    return code, False


def probe_claude_access(proxy=None, timeout=7):
    code, _, body = curl_probe(
        "https://api.anthropic.com/v1/messages",
        proxy=proxy, want_body=True, follow=False, timeout=timeout,
    )
    low = (body or "").lower()
    if code == 403 and any(tok in low for tok in ("unsupported", "not available", "country", "region")):
        return code, False
    if code in (200, 400, 401, 405):
        return code, True
    return code, False


def run_ai_proxy_check():
    psiphon_active = get_service_active("psiphon-proxy")
    proxy_addr = "127.0.0.1:8086"

    with concurrent.futures.ThreadPoolExecutor(max_workers=10) as ex:
        f_cf = ex.submit(curl_probe, "https://www.cloudflare.com/cdn-cgi/trace", None, True, False, 6)
        f_yt = ex.submit(curl_probe, "https://www.youtube.com/", None, True, True, 7)
        f_gem = ex.submit(probe_gemini_access, None, 7)
        f_gpt = ex.submit(probe_openai_access, None, 7)
        f_cld = ex.submit(probe_claude_access, None, 7)

        f_p_cf = ex.submit(curl_probe, "https://www.cloudflare.com/cdn-cgi/trace", proxy_addr, True, False, 9) if psiphon_active else None
        f_p_gem = ex.submit(probe_gemini_access, proxy_addr, 9) if psiphon_active else None
        f_p_gpt = ex.submit(probe_openai_access, proxy_addr, 9) if psiphon_active else None
        f_p_cld = ex.submit(probe_claude_access, proxy_addr, 9) if psiphon_active else None
        f_p_yt = ex.submit(curl_probe, "https://www.youtube.com/", proxy_addr, True, True, 9) if psiphon_active else None

        _, _, cf_body = f_cf.result()
        direct_ip, cf_loc = parse_cf_trace(cf_body)

        _, _, yt_body = f_yt.result()
        yt_country = parse_youtube_country(yt_body)

        direct_gem_code, direct_gem_ok, _ = f_gem.result()
        direct_gpt_code, direct_gpt_ok = f_gpt.result()
        direct_cld_code, direct_cld_ok = f_cld.result()

        google_country = yt_country or cf_loc
        needs_ai_proxy = bool(not direct_gem_ok)

        direct_out = {
            "ip": direct_ip,
            "google_country": google_country,
            "youtube_country": yt_country,
            "google_status": 200 if direct_gem_ok else direct_gem_code,
            "google_sorry": False,
            "gemini_status": direct_gem_code,
            "gemini_ok": direct_gem_ok,
            "chatgpt_status": direct_gpt_code,
            "chatgpt_ok": direct_gpt_ok,
            "claude_status": direct_cld_code,
            "claude_ok": direct_cld_ok,
        }

        psiphon_out = None
        if psiphon_active and f_p_cf and f_p_gem and f_p_gpt and f_p_cld and f_p_yt:
            _, _, p_cf_body = f_p_cf.result()
            p_ip, p_loc = parse_cf_trace(p_cf_body)
            p_gem_code, p_gem_ok, _ = f_p_gem.result()
            _, p_gpt_ok = f_p_gpt.result()
            _, p_cld_ok = f_p_cld.result()
            _, _, p_yt_body = f_p_yt.result()
            p_yt_country = parse_youtube_country(p_yt_body)

            psiphon_out = {
                "active": True,
                "exit_ip": p_ip,
                "exit_country": p_loc,
                "youtube_country": p_yt_country,
                "google_status": 200 if p_gem_ok else p_gem_code,
                "google_sorry": False,
                "gemini_status": p_gem_code,
                "gemini_ok": p_gem_ok,
                "chatgpt_ok": p_gpt_ok,
                "claude_ok": p_cld_ok,
                "ok": bool(p_ip) and p_gem_ok,
            }
            if p_ip:
                with STATE_LOCK:
                    st = read_json_safe(AI_PROXY_FILE, {})
                    st["exit_ip"] = p_ip
                    st["exit_country"] = p_loc
                    write_json_atomic(AI_PROXY_FILE, st, 0o600)

    return {
        "needs_ai_proxy": needs_ai_proxy,
        "direct": direct_out,
        "psiphon": psiphon_out,
        "ai_proxy": build_ai_proxy_status(),
    }


def build_status_payload():
    iface_conf, conf_peers = parse_conf_file(CONF_FILE)
    dump_peers = get_awg_dump()
    meta = read_json_safe(META_FILE, {})
    monitor = read_json_safe(MONITOR_FILE, {})
    raw_rx, raw_tx = get_iface_counters()
    traffic = update_traffic_state(raw_rx, raw_tx)

    now_ts = int(time.time())
    peers_out = []
    seen_pubs = set()
    for p in conf_peers:
        pub = p.get("publickey", "")
        if not pub:
            continue
        seen_pubs.add(pub)
        live = dump_peers.get(pub, {})
        hs = int(live.get("latest_handshake", 0))
        prefix = pub[:10]
        peers_out.append({
            "id": p.get("name") or prefix,
            "public_key_prefix": prefix,
            "name": p.get("name") or prefix,
            "allowed_ips": p.get("allowedips") or live.get("allowed_ips", ""),
            "latest_handshake": hs,
            "rx_bytes": int(live.get("rx_bytes", 0)),
            "tx_bytes": int(live.get("tx_bytes", 0)),
            "active": hs > 0 and (now_ts - hs) < 180,
        })

    for pub, live in dump_peers.items():
        if pub in seen_pubs:
            continue
        hs = int(live.get("latest_handshake", 0))
        prefix = pub[:10]
        peers_out.append({
            "id": prefix,
            "public_key_prefix": prefix,
            "name": prefix,
            "allowed_ips": live.get("allowed_ips", ""),
            "latest_handshake": hs,
            "rx_bytes": int(live.get("rx_bytes", 0)),
            "tx_bytes": int(live.get("tx_bytes", 0)),
            "active": hs > 0 and (now_ts - hs) < 180,
        })

    def to_int(val, default=0):
        try:
            return int(val)
        except Exception:
            return default

    listen_port = to_int(meta.get("listen_port") or iface_conf.get("listenport"), 443)
    ssh_port = to_int(meta.get("ssh_port"), 22)
    if ssh_port < 1 or ssh_port > 65535:
        ssh_port = 22
    awg_version = read_text_safe(GO_MARKER).strip() or "AWG 3.1"
    return {
        "api_version": API_VERSION,
        "server": {
            "external_ip": str(monitor.get("external_ip") or meta.get("endpoint") or ""),
            "listen_port": listen_port,
            "ssh_port": ssh_port,
            "hopping_range": str(meta.get("hopping_range") or ""),
            "awg_version": awg_version,
            "uptime_seconds": get_uptime_seconds(),
            "load_average": get_load_average(),
            "nginx_status": "active" if get_service_active("nginx") else "inactive",
            "awg_status": "active" if get_service_active("awg-quick@awg0") else "inactive",
            "blocklist_status": str(monitor.get("blocklist_status") or "unknown"),
        },
        "traffic": traffic,
        "peers": peers_out,
        "awg": {
            "jc": to_int(iface_conf.get("jc")),
            "jmin": to_int(iface_conf.get("jmin")),
            "jmax": to_int(iface_conf.get("jmax")),
            "s1": to_int(iface_conf.get("s1")),
            "s2": to_int(iface_conf.get("s2")),
            "s3": to_int(iface_conf.get("s3")),
            "s4": to_int(iface_conf.get("s4")),
            "h1": str(iface_conf.get("h1", "")),
            "h2": str(iface_conf.get("h2", "")),
            "h3": str(iface_conf.get("h3", "")),
            "h4": str(iface_conf.get("h4", "")),
            "disable_cookies": str(iface_conf.get("disablecookies", "0")) == "1",
            "content_padding_addition": str(iface_conf.get("contentpaddingaddition", "")),
            "mtu": to_int(iface_conf.get("mtu"), 1280),
            "random_trailers": str(iface_conf.get("randomtrailers", "0")) == "1",
        },
        "ai_proxy": build_ai_proxy_status(),
    }


def rename_peer_in_conf(target_id, new_name):
    if not os.path.isfile(CONF_FILE):
        return False, "Конфиг сервера не найден"
    with STATE_LOCK:
        with open(CONF_FILE, "r", encoding="utf-8") as fh:
            lines = fh.readlines()
        peers = []
        pending_comment_idx = None
        pending_comment_name = ""
        for i, raw in enumerate(lines):
            stripped = raw.strip()
            if stripped.startswith("# GLWARP-CLIENT:"):
                pending_comment_idx = i
                pending_comment_name = stripped.split(":", 1)[1].strip()
                continue
            if stripped.startswith("[") and stripped.endswith("]"):
                sec = stripped[1:-1].strip().lower()
                if sec == "peer":
                    pub_prefix = ""
                    j = i + 1
                    while j < len(lines):
                        s = lines[j].strip()
                        if s.startswith("[") and s.endswith("]"):
                            break
                        if s.lower().startswith("publickey") and "=" in s:
                            pub_prefix = s.split("=", 1)[1].strip()[:10]
                            break
                        j += 1
                    peers.append((i, pending_comment_idx, pending_comment_name, pub_prefix))
                pending_comment_idx = None
                pending_comment_name = ""

        target_idx = None
        for idx, (_, _, cname, pub_prefix) in enumerate(peers):
            if (cname and cname == target_id) or (pub_prefix and pub_prefix == target_id):
                target_idx = idx
                break
        if target_idx is None:
            return False, "Пир не найден"

        for idx, (_, _, cname, _) in enumerate(peers):
            if idx != target_idx and cname == new_name:
                return False, f"Имя клиента '{new_name}' уже существует"

        peer_line_idx, comment_idx, old_name, _ = peers[target_idx]
        if comment_idx is not None:
            lines[comment_idx] = f"# GLWARP-CLIENT: {new_name}\n"
        else:
            lines.insert(peer_line_idx, f"# GLWARP-CLIENT: {new_name}\n")

        fd, tmp = tempfile.mkstemp(dir=CONFIG_DIR, prefix=".awg.")
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as fh:
                fh.writelines(lines)
            os.chmod(tmp, 0o600)
            os.replace(tmp, CONF_FILE)
        except Exception:
            try:
                os.unlink(tmp)
            except OSError:
                pass
            return False, "Не удалось обновить awg0.conf"
        if old_name and NAME_RE.match(old_name) and old_name != new_name:
            old_path = os.path.join(CLIENTS_DIR, f"{old_name}.conf")
            new_path = os.path.join(CLIENTS_DIR, f"{new_name}.conf")
            if os.path.isfile(old_path) and not os.path.exists(new_path):
                try:
                    os.replace(old_path, new_path)
                except OSError:
                    pass
    return True, ""


class GlwarpApiHandler(BaseHTTPRequestHandler):
    def log_message(self, format, *args):
        # Suppress default access logs containing client paths or headers
        return

    def send_json(self, code, payload):
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def check_auth(self):
        expected = load_token()
        if not expected:
            self.send_json(503, {"error": "API token not initialized"})
            return False
        auth = self.headers.get("Authorization", "")
        if not auth.startswith("Bearer "):
            self.send_json(401, {"error": "Unauthorized"})
            return False
        provided = auth[7:].strip()
        if not provided or not hmac.compare_digest(provided, expected):
            self.send_json(401, {"error": "Unauthorized"})
            return False
        return True

    def read_json_body(self):
        try:
            length = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            length = 0
        if length <= 0:
            return {}
        if length > 65536:
            return None
        raw = self.rfile.read(length)
        try:
            data = json.loads(raw.decode("utf-8"))
            return data if isinstance(data, dict) else None
        except Exception:
            return None

    def do_GET(self):
        if not self.check_auth():
            return
        path = urlparse(self.path).path.rstrip("/")
        if path == "/api/glwarp/status":
            self.send_json(200, build_status_payload())
            return
        self.send_json(404, {"error": "Not found"})

    def do_POST(self):
        if not self.check_auth():
            return
        path = urlparse(self.path).path.rstrip("/")
        body = self.read_json_body()
        if body is None:
            self.send_json(400, {"error": "Invalid JSON body"})
            return

        if path == "/api/glwarp/clients":
            self.handle_create_client(body)
            return
        if path == "/api/glwarp/rotate-port":
            self.handle_rotate_port(body)
            return
        if path == "/api/glwarp/ai-proxy/check":
            self.send_json(200, run_ai_proxy_check())
            return
        if path == "/api/glwarp/ai-proxy/install":
            self.handle_ai_proxy_install(body)
            return
        if path == "/api/glwarp/ai-proxy/toggle":
            self.handle_ai_proxy_toggle(body)
            return
        if path == "/api/glwarp/ai-proxy/config":
            self.handle_ai_proxy_config(body)
            return
        if path == "/api/glwarp/ai-proxy/rotate":
            self.handle_ai_proxy_rotate()
            return
        self.send_json(404, {"error": "Not found"})

    def do_PATCH(self):
        if not self.check_auth():
            return
        path = urlparse(self.path).path.rstrip("/")
        prefix = "/api/glwarp/clients/"
        if not path.startswith(prefix):
            self.send_json(404, {"error": "Not found"})
            return
        peer_id = urllib.parse.unquote(path[len(prefix):])
        if not PEER_ID_RE.match(peer_id):
            self.send_json(400, {"error": "Invalid peer id"})
            return
        body = self.read_json_body()
        if body is None:
            self.send_json(400, {"error": "Invalid JSON body"})
            return
        new_name = str(body.get("name", "")).strip()
        if not NAME_RE.match(new_name):
            self.send_json(400, {"error": "Invalid client name"})
            return
        ok, err = rename_peer_in_conf(peer_id, new_name)
        if not ok:
            if "не найден" in err:
                status_code = 404
            elif "уже существует" in err:
                status_code = 409
            else:
                status_code = 400
            self.send_json(status_code, {"error": err})
            return
        self.send_json(200, {"id": new_name, "name": new_name})

    def do_DELETE(self):
        if not self.check_auth():
            return
        path = urlparse(self.path).path.rstrip("/")
        prefix = "/api/glwarp/clients/"
        if not path.startswith(prefix):
            self.send_json(404, {"error": "Not found"})
            return
        peer_id = urllib.parse.unquote(path[len(prefix):])
        if not PEER_ID_RE.match(peer_id):
            self.send_json(400, {"error": "Invalid peer id"})
            return
        if not os.path.isfile(INSTALL_SCRIPT):
            self.send_json(500, {"error": "Installer script unavailable"})
            return
        res = subprocess.run(
            ["bash", INSTALL_SCRIPT, "--remove-client", peer_id],
            capture_output=True, text=True, timeout=30, check=False
        )
        if res.returncode != 0:
            err = (res.stderr or "").strip().splitlines()
            msg = err[-1] if err else "Failed to remove peer"
            code = 404 if "не найден" in msg.lower() else 400
            self.send_json(code, {"error": msg})
            return
        self.send_json(200, {"deleted": peer_id})

    def handle_create_client(self, body):
        name = str(body.get("name", "")).strip()
        if not NAME_RE.match(name) or ".." in name:
            self.send_json(400, {"error": "Invalid client name"})
            return
        cmd = ["bash", INSTALL_SCRIPT, "--add-client", "--name", name]

        sni = str(body.get("sni", "") or "").strip()
        if sni:
            if not DOMAIN_RE.match(sni) or ".." in sni:
                self.send_json(400, {"error": "Invalid SNI domain"})
                return
            cmd += ["--sni", sni]

        awg_mode = str(body.get("awg_mode", "") or "").strip().lower()
        if awg_mode:
            if awg_mode not in ALLOWED_AWG_MODES:
                self.send_json(400, {"error": "Invalid awg_mode"})
                return
            cmd += ["--awg-mode", awg_mode]

        junk_preset = str(body.get("junk_preset", "") or "").strip().lower()
        if junk_preset:
            if junk_preset not in ALLOWED_JUNK_PRESETS:
                self.send_json(400, {"error": "Invalid junk_preset"})
                return
            cmd += ["--junk-preset", junk_preset]

        port = body.get("port")
        if port is not None and str(port).strip() != "":
            try:
                p_int = int(port)
                if p_int < 1 or p_int > 65535:
                    raise ValueError()
                cmd += ["--client-port", str(p_int)]
            except ValueError:
                self.send_json(400, {"error": "Invalid client port"})
                return

        if not os.path.isfile(INSTALL_SCRIPT):
            self.send_json(500, {"error": "Installer script unavailable"})
            return

        res = subprocess.run(cmd, capture_output=True, text=True, timeout=45, check=False)
        if res.returncode != 0:
            err_lines = (res.stderr or "").strip().splitlines()
            msg = err_lines[-1] if err_lines else "Client creation failed"
            code = 409 if "уже существует" in msg.lower() else 400
            self.send_json(code, {"error": msg})
            return

        conf_text = extract_between(res.stdout, "---GLWARP-CONFIG-BEGIN---", "---GLWARP-CONFIG-END---")
        wg_uri = extract_between(res.stdout, "---GLWARP-URI-BEGIN---", "---GLWARP-URI-END---")
        qr_b64 = extract_between(res.stdout, "---GLWARP-QR-BEGIN---", "---GLWARP-QR-END---")
        allowed_ips = ""
        for line in conf_text.splitlines():
            if line.strip().lower().startswith("address") and "=" in line:
                allowed_ips = line.split("=", 1)[1].strip()
                break

        self.send_json(201, {
            "id": name,
            "name": name,
            "allowed_ips": allowed_ips,
            "conf": conf_text,
            "wg_uri": wg_uri,
            "qr_png_base64": qr_b64,
        })

    def handle_rotate_port(self, body):
        arg = ""
        if body.get("random") is True:
            arg = "random"
        elif body.get("hopping_range"):
            hr = str(body.get("hopping_range")).strip()
            m = HOP_RE.match(hr)
            if not m or int(m.group(1)) < 1024 or int(m.group(2)) > 65535 or int(m.group(1)) >= int(m.group(2)):
                self.send_json(400, {"error": "Invalid hopping_range"})
                return
            arg = hr
        elif body.get("port") is not None:
            try:
                p_int = int(body.get("port"))
                if p_int < 1 or p_int > 65535:
                    raise ValueError()
                arg = str(p_int)
            except ValueError:
                self.send_json(400, {"error": "Invalid port"})
                return
        else:
            arg = "random"

        if not os.path.isfile(INSTALL_SCRIPT):
            self.send_json(500, {"error": "Installer script unavailable"})
            return

        res = subprocess.run(
            ["bash", INSTALL_SCRIPT, "--rotate-port", arg],
            capture_output=True, text=True, timeout=30, check=False
        )
        if res.returncode != 0:
            err_lines = (res.stderr or "").strip().splitlines()
            msg = err_lines[-1] if err_lines else "Port rotation failed"
            self.send_json(400, {"error": msg})
            return

        meta = read_json_safe(META_FILE, {})
        self.send_json(200, {
            "listen_port": int(meta.get("listen_port", 443)),
            "hopping_range": str(meta.get("hopping_range", "") or ""),
            "message": "Порт/диапазон обновлён без разрыва активных сессий",
        })

    def _parse_ai_proxy_params(self, body):
        cur = build_ai_proxy_status()
        country = str(body.get("country") or cur["country"] or "NL").strip().upper()
        if country not in ALLOWED_AI_COUNTRIES:
            return None, None, None, f"Некорректная страна: {country}"

        raw_presets = body.get("presets")
        if raw_presets is None:
            presets = cur["presets"]
        elif isinstance(raw_presets, list):
            presets = []
            for p in raw_presets:
                sp = str(p).strip().lower()
                if sp not in ALLOWED_AI_PRESETS:
                    return None, None, None, f"Неизвестный пресет: {sp}"
                if sp not in presets:
                    presets.append(sp)
        else:
            return None, None, None, "Некорректный формат presets"

        raw_custom = body.get("custom_domains")
        if raw_custom is None:
            custom_domains = cur["custom_domains"]
        elif isinstance(raw_custom, list):
            custom_domains = []
            for d in raw_custom:
                sd = str(d).strip().lower().lstrip(".")
                if not sd:
                    continue
                if ".." in sd or not DOMAIN_RE.match(sd):
                    return None, None, None, f"Некорректный домен: {sd}"
                if sd not in custom_domains:
                    custom_domains.append(sd)
        else:
            return None, None, None, "Некорректный формат custom_domains"

        return country, presets, custom_domains, None

    def handle_ai_proxy_install(self, body):
        if not os.path.isfile(AI_PROXY_SCRIPT):
            self.send_json(500, {"error": "AI-proxy helper script unavailable"})
            return
        country, presets, custom_domains, err = self._parse_ai_proxy_params(body)
        if err:
            self.send_json(400, {"error": err})
            return
        cmd = [
            "bash", AI_PROXY_SCRIPT, "install",
            "--country", country,
            "--presets", ",".join(presets),
            "--custom-domains", ",".join(custom_domains),
        ]
        res = subprocess.run(cmd, capture_output=True, text=True, timeout=170, check=False)
        if res.returncode != 0:
            err_lines = (res.stderr or "").strip().splitlines()
            msg = err_lines[-1] if err_lines else "Не удалось установить AI-прокси"
            self.send_json(500, {"error": msg})
            return
        self.send_json(200, {
            "ai_proxy": build_ai_proxy_status(),
            "message": "AI-прокси установлен и запущен",
        })

    def handle_ai_proxy_toggle(self, body):
        if not os.path.isfile(AI_PROXY_SCRIPT):
            self.send_json(500, {"error": "AI-proxy helper script unavailable"})
            return
        enabled = bool(body.get("enabled"))
        subcmd = "enable" if enabled else "disable"
        res = subprocess.run(
            ["bash", AI_PROXY_SCRIPT, subcmd],
            capture_output=True, text=True, timeout=45, check=False
        )
        if res.returncode != 0:
            err_lines = (res.stderr or "").strip().splitlines()
            msg = err_lines[-1] if err_lines else "Не удалось переключить AI-прокси"
            self.send_json(400, {"error": msg})
            return
        self.send_json(200, {
            "ai_proxy": build_ai_proxy_status(),
            "message": "AI-прокси включён" if enabled else "AI-прокси выключен",
        })

    def handle_ai_proxy_config(self, body):
        if not os.path.isfile(AI_PROXY_SCRIPT):
            self.send_json(500, {"error": "AI-proxy helper script unavailable"})
            return
        country, presets, custom_domains, err = self._parse_ai_proxy_params(body)
        if err:
            self.send_json(400, {"error": err})
            return
        cmd = [
            "bash", AI_PROXY_SCRIPT, "configure",
            "--country", country,
            "--presets", ",".join(presets),
            "--custom-domains", ",".join(custom_domains),
        ]
        res = subprocess.run(cmd, capture_output=True, text=True, timeout=60, check=False)
        if res.returncode != 0:
            err_lines = (res.stderr or "").strip().splitlines()
            msg = err_lines[-1] if err_lines else "Не удалось обновить настройки AI-прокси"
            self.send_json(400, {"error": msg})
            return
        self.send_json(200, {
            "ai_proxy": build_ai_proxy_status(),
            "message": "Настройки AI-прокси обновлены",
        })

    def handle_ai_proxy_rotate(self):
        if not os.path.isfile(AI_PROXY_SCRIPT):
            self.send_json(500, {"error": "AI-proxy helper script unavailable"})
            return
        res = subprocess.run(
            ["bash", AI_PROXY_SCRIPT, "rotate"],
            capture_output=True, text=True, timeout=45, check=False
        )
        if res.returncode != 0:
            err_lines = (res.stderr or "").strip().splitlines()
            msg = err_lines[-1] if err_lines else "Не удалось сменить выходной IP Psiphon"
            self.send_json(400, {"error": msg})
            return
        status = build_ai_proxy_status()
        self.send_json(200, {
            "exit_ip": status["exit_ip"],
            "exit_country": status["exit_country"],
            "ai_proxy": status,
            "message": "Выходной IP Psiphon обновлён",
        })


def main():
    host = os.environ.get("GLWARP_API_HOST", "127.0.0.1")
    port = int(os.environ.get("GLWARP_API_PORT", "18443"))
    server = ThreadingHTTPServer((host, port), GlwarpApiHandler)
    server.serve_forever()


if __name__ == "__main__":
    main()
APIEOF
    chmod 755 "${API_SCRIPT}"

    if has_systemd; then
        cat > "${API_SERVICE}" <<EOF
[Unit]
Description=GLWARP Localhost Stats & Management API
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
ExecStart=/usr/bin/python3 ${API_SCRIPT}
Environment=GLWARP_API_HOST=${API_LISTEN_HOST}
Environment=GLWARP_API_PORT=${API_LISTEN_PORT}
Restart=on-failure
RestartSec=3
NoNewPrivileges=true
PrivateTmp=true

[Install]
WantedBy=multi-user.target
EOF
        chmod 644 "${API_SERVICE}"
        systemctl daemon-reload
        systemctl enable glwarp-api.service >/dev/null 2>&1 || true
        systemctl restart glwarp-api.service >/dev/null 2>&1 || true
        log_info "Запущен сервис glwarp-api.service на ${API_LISTEN_HOST}:${API_LISTEN_PORT}."
    fi
}

install_monitor_timer() {
    if (( SKIP_API == 1 )); then
        return 0
    fi

    if [[ -n "${TELEGRAM_BOT_TOKEN}" || -n "${TELEGRAM_CHAT_ID}" || -n "${WEBHOOK_URL}" ]]; then
        local tmp_env
        tmp_env="$(mktemp -p "${CONFIG_DIR}" ".monenv.XXXXXX")"
        chmod 600 "${tmp_env}"
        {
            printf 'TELEGRAM_BOT_TOKEN=%s\n' "${TELEGRAM_BOT_TOKEN}"
            printf 'TELEGRAM_CHAT_ID=%s\n' "${TELEGRAM_CHAT_ID}"
            printf 'WEBHOOK_URL=%s\n' "${WEBHOOK_URL}"
        } > "${tmp_env}"
        mv -f "${tmp_env}" "${MONITOR_ENV_FILE}"
        chmod 600 "${MONITOR_ENV_FILE}"
    fi

    mkdir -p "${LIBEXEC_DIR}"
    cat > "${MONITOR_SCRIPT}" <<'MONEOF'
#!/usr/bin/env python3
"""GLWARP periodic monitor: traffic accumulator update, external IP check,
soft blocklist/Cheburcheck check, optional Telegram/webhook alert.
Never logs tokens or private keys; never exits non-zero on transient probe errors.
"""
import datetime
import json
import os
import tempfile
import time
import urllib.parse
import urllib.request
from contextlib import contextmanager

try:
    import fcntl
except ImportError:
    fcntl = None

CONFIG_DIR = "/etc/amnezia/amneziawg"
TRAFFIC_FILE = os.path.join(CONFIG_DIR, "traffic_state.json")
TRAFFIC_LOCK_FILE = "/var/lib/glwarp/traffic_state.lock"
MONITOR_FILE = os.path.join(CONFIG_DIR, "monitor_state.json")
MONITOR_ENV = os.path.join(CONFIG_DIR, "monitor.env")
LOG_FILE = "/var/log/glwarp-monitor.log"
IFACE = "awg0"


def read_json(path):
    try:
        with open(path, "r", encoding="utf-8") as fh:
            return json.load(fh)
    except Exception:
        return {}


def write_json(path, data):
    fd, tmp = tempfile.mkstemp(dir=os.path.dirname(path), prefix=".mon.")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump(data, fh, ensure_ascii=False, indent=2)
        os.chmod(tmp, 0o600)
        os.replace(tmp, path)
    except Exception:
        try:
            os.unlink(tmp)
        except OSError:
            pass


def read_env():
    env = {}
    try:
        with open(MONITOR_ENV, "r", encoding="utf-8") as fh:
            for line in fh:
                line = line.strip()
                if not line or line.startswith("#") or "=" not in line:
                    continue
                k, v = line.split("=", 1)
                env[k.strip()] = v.strip()
    except OSError:
        pass
    return env


def fetch_text(url, timeout=6):
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "curl/8.0"})
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.read(65536).decode("utf-8", errors="replace").strip()
    except Exception:
        return ""


def get_external_ip():
    for url in ("https://api.ipify.org", "https://ifconfig.me", "https://icanhazip.com"):
        val = fetch_text(url, timeout=5)
        if val and len(val) <= 45 and " " not in val:
            return val
    return ""


def soft_blocklist_check(ip):
    if not ip:
        return "unknown"
    # Soft probe: returns 'unknown' if service unreachable or format changes.
    body = fetch_text(f"https://reestr.rublacklist.net/api/v3/ips/?ip={urllib.parse.quote(ip)}", timeout=6)
    if not body:
        return "unknown"
    if ip in body and ("true" in body.lower() or "blocked" in body.lower()):
        return "blocked"
    return "clean"


@contextmanager
def file_lock(lock_path):
    fh = None
    try:
        parent = os.path.dirname(lock_path)
        if parent:
            os.makedirs(parent, exist_ok=True)
        if fcntl is not None:
            fh = open(lock_path, "a+", encoding="utf-8")
            fcntl.flock(fh.fileno(), fcntl.LOCK_EX)
        yield
    finally:
        if fh is not None:
            try:
                if fcntl is not None:
                    fcntl.flock(fh.fileno(), fcntl.LOCK_UN)
            except OSError:
                pass
            try:
                fh.close()
            except OSError:
                pass


def update_traffic():
    base = f"/sys/class/net/{IFACE}/statistics"
    try:
        with open(os.path.join(base, "rx_bytes"), "r", encoding="utf-8") as fh:
            raw_rx = int(fh.read().strip() or "0")
        with open(os.path.join(base, "tx_bytes"), "r", encoding="utf-8") as fh:
            raw_tx = int(fh.read().strip() or "0")
    except Exception:
        return
    now = datetime.datetime.now(datetime.timezone.utc)
    day_key = now.strftime("%Y-%m-%d")
    month_key = now.strftime("%Y-%m")
    with file_lock(TRAFFIC_LOCK_FILE):
        st = read_json(TRAFFIC_FILE)
        last_rx = int(st.get("last_rx", raw_rx))
        last_tx = int(st.get("last_tx", raw_tx))
        delta_rx = raw_rx - last_rx if raw_rx >= last_rx else raw_rx
        delta_tx = raw_tx - last_tx if raw_tx >= last_tx else raw_tx
        st.update({
            "last_rx": raw_rx,
            "last_tx": raw_tx,
            "total_rx": max(int(st.get("total_rx", raw_rx)) + delta_rx, raw_rx),
            "total_tx": max(int(st.get("total_tx", raw_tx)) + delta_tx, raw_tx),
            "day_key": day_key,
            "rx_today": (int(st.get("rx_today", 0)) + delta_rx) if st.get("day_key") == day_key else delta_rx,
            "tx_today": (int(st.get("tx_today", 0)) + delta_tx) if st.get("day_key") == day_key else delta_tx,
            "month_key": month_key,
            "rx_month": (int(st.get("rx_month", 0)) + delta_rx) if st.get("month_key") == month_key else delta_rx,
            "tx_month": (int(st.get("tx_month", 0)) + delta_tx) if st.get("month_key") == month_key else delta_tx,
            "updated_at": int(time.time()),
        })
        write_json(TRAFFIC_FILE, st)


def send_alert(env, text):
    tg_token = env.get("TELEGRAM_BOT_TOKEN", "")
    tg_chat = env.get("TELEGRAM_CHAT_ID", "")
    if tg_token and tg_chat:
        try:
            url = f"https://api.telegram.org/bot{tg_token}/sendMessage"
            data = urllib.parse.urlencode({"chat_id": tg_chat, "text": text}).encode("utf-8")
            urllib.request.urlopen(urllib.request.Request(url, data=data), timeout=6)
        except Exception:
            pass
    webhook = env.get("WEBHOOK_URL", "")
    if webhook and webhook.startswith("https://"):
        try:
            data = json.dumps({"text": text}).encode("utf-8")
            req = urllib.request.Request(webhook, data=data, headers={"Content-Type": "application/json"})
            urllib.request.urlopen(req, timeout=6)
        except Exception:
            pass


def append_log(line):
    try:
        lines = []
        if os.path.isfile(LOG_FILE):
            with open(LOG_FILE, "r", encoding="utf-8") as fh:
                lines = fh.read().splitlines()[-499:]
        lines.append(line)
        with open(LOG_FILE, "w", encoding="utf-8") as fh:
            fh.write("\n".join(lines) + "\n")
        os.chmod(LOG_FILE, 0o600)
    except OSError:
        pass


def main():
    update_traffic()
    prev = read_json(MONITOR_FILE)
    ip = get_external_ip() or str(prev.get("external_ip", ""))
    bl_status = soft_blocklist_check(ip)
    ts = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    cur = {
        "checked_at": int(time.time()),
        "external_ip": ip,
        "blocklist_status": bl_status,
    }
    write_json(MONITOR_FILE, cur)
    append_log(f"[{ts}] ip={ip or 'unknown'} blocklist={bl_status}")

    if prev.get("blocklist_status") != bl_status and bl_status == "blocked":
        send_alert(read_env(), f"GLWARP monitor: IP {ip} detected in blocklist!")
    if prev.get("external_ip") and ip and prev.get("external_ip") != ip:
        send_alert(read_env(), f"GLWARP monitor: external IP changed {prev.get('external_ip')} -> {ip}")


if __name__ == "__main__":
    main()
MONEOF
    chmod 755 "${MONITOR_SCRIPT}"

    if has_systemd; then
        cat > "${MONITOR_SERVICE}" <<EOF
[Unit]
Description=GLWARP Health & Blocklist Monitor
After=network-online.target

[Service]
Type=oneshot
ExecStart=/usr/bin/python3 ${MONITOR_SCRIPT}
EOF
        cat > "${MONITOR_TIMER}" <<EOF
[Unit]
Description=Run GLWARP Health Monitor every 15 minutes

[Timer]
OnBootSec=2min
OnUnitActiveSec=15min
Persistent=true

[Install]
WantedBy=timers.target
EOF
        chmod 644 "${MONITOR_SERVICE}" "${MONITOR_TIMER}"
        systemctl daemon-reload
        systemctl enable --now glwarp-monitor.timer >/dev/null 2>&1 || true
        log_info "Включён таймер мониторинга glwarp-monitor.timer (каждые 15 мин)."
    fi
}

# ---------------------------------------------------------------------------
# Config parsing, AWG 3.1 validation, parameter generation & wg:// URI output
# ---------------------------------------------------------------------------
read_ini_value() {
    local file_path="$1"
    local section_name="$2"
    local key_name="$3"
    python3 -c '
import sys
path, want_sec, want_key = sys.argv[1], sys.argv[2].lower(), sys.argv[3].lower()
cur_sec = ""
try:
    with open(path, "r", encoding="utf-8") as fh:
        for raw in fh:
            line = raw.strip()
            if not line or line.startswith("#") or line.startswith(";"):
                continue
            if line.startswith("[") and line.endswith("]"):
                cur_sec = line[1:-1].strip().lower()
                continue
            if cur_sec != want_sec or "=" not in line:
                continue
            k, v = line.split("=", 1)
            if k.strip().lower() == want_key:
                print(v.strip())
                sys.exit(0)
except FileNotFoundError:
    pass
' "${file_path}" "${section_name}" "${key_name}"
}

validate_awg_config_file() {
    local conf_path="$1"
    local overhead="${2:-28}"
    python3 -c '
import re, sys

path, overhead = sys.argv[1], int(sys.argv[2])
iface = {}
peer = {}
sec = ""
with open(path, "r", encoding="utf-8") as fh:
    for raw in fh:
        line = raw.strip()
        if not line or line.startswith("#") or line.startswith(";"):
            continue
        if line.startswith("[") and line.endswith("]"):
            sec = line[1:-1].strip().lower()
            continue
        if "=" not in line:
            continue
        k, v = line.split("=", 1)
        k, v = k.strip().lower(), v.strip()
        if sec == "interface":
            iface[k] = v
        elif sec == "peer":
            peer[k] = v

def parse_int(val, default=None):
    try:
        return int(val)
    except Exception:
        return default

def parse_range(val):
    if not val:
        return None
    if "-" not in val:
        x = parse_int(val)
        return (x, x) if x is not None else None
    parts = val.split("-", 1)
    a, b = parse_int(parts[0].strip()), parse_int(parts[1].strip())
    return (a, b) if a is not None and b is not None else None

errors = []
mtu = parse_int(iface.get("mtu"), 1280) or 1280
jc = parse_int(iface.get("jc"), 0) or 0
jmin = parse_int(iface.get("jmin"), 0) or 0
jmax = parse_int(iface.get("jmax"), 0) or 0
s1 = parse_int(iface.get("s1"))
s2 = parse_int(iface.get("s2"))
s4 = parse_int(iface.get("s4"))

active_i = sum(1 for k in ("i1", "i2", "i3", "i4", "i5") if iface.get(k, "").strip())
if jc + active_i + 1 > 128:
    errors.append(f"Jc({jc}) + I({active_i}) + 1 > 128")
if jc > 0 and (jmin < 8 or jmin > jmax):
    errors.append(f"Invalid Jmin({jmin})/Jmax({jmax}) for Jc={jc}")
if jmax + overhead >= mtu:
    errors.append(f"Jmax({jmax}) + overhead({overhead}) >= MTU({mtu})")
if s1 is not None and s1 > 1132:
    errors.append(f"S1({s1}) > 1132")
if s2 is not None and s2 > 1188:
    errors.append(f"S2({s2}) > 1188")
if s1 is not None and s2 is not None and s1 + 56 == s2:
    errors.append(f"S1({s1}) + 56 == S2({s2})")
if s2 is not None and s4 is not None and s2 == s4 + 4:
    errors.append(f"S2({s2}) == S4({s4}) + 4")
rekey_r = parse_range(iface.get("rekeyaftertime", ""))
reject_r = parse_range(iface.get("rejectaftertime", ""))
if rekey_r and reject_r and reject_r[0] < rekey_r[1]:
    errors.append(f"RejectAfterTime({reject_r}) < RekeyAfterTime({rekey_r})")

if errors:
    print("; ".join(errors), file=sys.stderr)
    sys.exit(1)
' "${conf_path}" "${overhead}" || die "Валидация AWG-конфига ${conf_path} не пройдена."
}

generate_awg31_params() {
    local mtu="$1"
    python3 -c '
import secrets, sys

mtu = int(sys.argv[1])
rng = secrets.SystemRandom()

def rand_range(lo, hi):
    return rng.randint(lo, hi)

# S1..S4 >= 12 (HeaderCipherNonceSize = 12), no packet size collisions.
s1 = rand_range(15, 120)

while True:
    s2 = rand_range(15, 120)
    if s2 != s1 and (s1 + 56) != s2:
        break

while True:
    s3 = rand_range(15, 64)
    if (s1 + 84) != s3 and (s2 + 28) != s3:
        break

while True:
    s4 = rand_range(12, 32)
    if s2 != (s4 + 4) and (s1 + 116) != s4 and (s3 + 32) != s4:
        break

# H1..H4: 4 non-overlapping 32-bit ranges, shuffled randomly.
h_vals = [
    rand_range(100000000, 499999999),
    rand_range(500000000, 899999999),
    rand_range(900000000, 1299999999),
    rand_range(1300000000, 1699999999),
]
rng.shuffle(h_vals)

max_jmax = min(120, mtu - 49)
if max_jmax < 16:
    raise SystemExit(f"MTU {mtu} is too small for AWG 3.1 junk packets")
min_jmax = min(60, max_jmax)
jc = rand_range(4, 8)
jmax = rand_range(min_jmax, max_jmax)
min_jmin = min(16, max(8, jmax))
max_jmin = min(40, jmax)
jmin = rand_range(min_jmin, max_jmin)

assert jc + 5 + 1 <= 128
assert 8 <= jmin <= jmax
assert jmax + 48 < mtu
assert 12 <= s1 <= 1132
assert 12 <= s2 <= 1188
assert s1 + 56 != s2 and s2 != s4 + 4

print(f"AWG_JC={jc}")
print(f"AWG_JMIN={jmin}")
print(f"AWG_JMAX={jmax}")
print(f"AWG_S1={s1}")
print(f"AWG_S2={s2}")
print(f"AWG_S3={s3}")
print(f"AWG_S4={s4}")
print(f"AWG_H1={h_vals[0]}")
print(f"AWG_H2={h_vals[1]}")
print(f"AWG_H3={h_vals[2]}")
print(f"AWG_H4={h_vals[3]}")
' "${mtu}"
}

generate_quic_sni_i1() {
    local domain="$1"
    python3 -c '
import secrets, sys
domain = sys.argv[1].strip().encode("ascii")
sni_hex = domain.hex()
# Compact QUIC-like Initial framing embedding the SNI ASCII bytes
print(f"<b 0xc00000000108><r 8><b 0x00000000{len(domain):04x}{sni_hex}><r 24><t><r 16>")
' "${domain}"
}

build_wg_uri() {
    local conf_path="$1"
    local fragment_name="$2"
    python3 -c '
import re, sys
from urllib.parse import quote

conf_path, fragment_name = sys.argv[1], sys.argv[2]
iface = {}
peer = {}
section = ""
with open(conf_path, "r", encoding="utf-8") as fh:
    for raw in fh:
        line = raw.strip()
        if not line or line.startswith("#") or line.startswith(";"):
            continue
        if line.startswith("[") and line.endswith("]"):
            section = line[1:-1].strip().lower()
            continue
        if "=" not in line:
            continue
        k, v = line.split("=", 1)
        k = k.strip().lower()
        v = v.strip()
        if section == "interface":
            iface[k] = v
        elif section == "peer":
            peer[k] = v

endpoint = peer.get("endpoint", "")
if not endpoint:
    raise SystemExit("Endpoint отсутствует в клиентском конфиге")

m_v6 = re.match(r"^(\[[^\]]+\]):(\d+)$", endpoint)
if m_v6:
    host_port = f"{m_v6.group(1)}:{m_v6.group(2)}"
elif ":" in endpoint:
    host, port = endpoint.rsplit(":", 1)
    if ":" in host and not host.startswith("["):
        host = f"[{host}]"
    host_port = f"{host}:{port}"
else:
    raise SystemExit(f"Некорректный Endpoint: {endpoint}")

params = []
def add(qkey, val):
    if val is not None and val != "":
        params.append((qkey, val))

add("private_key", iface.get("privatekey"))
add("public_key", peer.get("publickey"))
add("preshared_key", peer.get("presharedkey"))
add("local_address", iface.get("address"))
add("dns", iface.get("dns"))
add("mtu", iface.get("mtu"))
add("allowed_ips", peer.get("allowedips"))
add("persistent_keepalive_interval", peer.get("persistentkeepalive"))

for key in (
    "jc", "jmin", "jmax",
    "s1", "s2", "s3", "s4",
    "h1", "h2", "h3", "h4",
    "i1", "i2", "i3", "i4", "i5",
):
    add(key, iface.get(key))

awg3_map = (
    ("headerprotectionkey", "header_protection_key"),
    ("contentpaddingaddition", "content_padding_addition"),
    ("rekeyaftertime", "rekey_after_time"),
    ("rekeytimeout", "rekey_timeout"),
    ("rejectaftertime", "reject_after_time"),
    ("keepalivetimeout", "keepalive_timeout"),
    ("maxhandshakeattempts", "max_handshake_attempts"),
    ("randomtrailers", "random_trailers"),
    ("disablecookies", "disable_cookies"),
)
for conf_key, uri_key in awg3_map:
    add(uri_key, iface.get(conf_key))

def q(val):
    return quote(val, safe="")

query = "&".join(f"{q(k)}={q(v)}" for k, v in params)
frag = f"#{q(fragment_name)}" if fragment_name else ""
print(f"wg://{host_port}?{query}{frag}")
' "${conf_path}" "${fragment_name}"
}

emit_client_output() {
    local conf_path="$1"
    local client_label="$2"
    [[ -f "${conf_path}" ]] || die "Клиентский конфиг не найден: ${conf_path}"
    local wg_uri
    wg_uri="$(build_wg_uri "${conf_path}" "${client_label}")"

    printf '%s\n' '---GLWARP-CONFIG-BEGIN---'
    cat "${conf_path}"
    printf '%s\n' '---GLWARP-CONFIG-END---'
    printf '%s\n' '---GLWARP-URI-BEGIN---'
    printf '%s\n' "${wg_uri}"
    printf '%s\n' '---GLWARP-URI-END---'

    if command -v qrencode >/dev/null 2>&1; then
        local qr_b64
        qr_b64="$(qrencode -t PNG -s 6 -o - < "${conf_path}" 2>/dev/null | base64 -w 0 || true)"
        if [[ -n "${qr_b64}" ]]; then
            printf '%s\n' '---GLWARP-QR-BEGIN---'
            printf '%s\n' "${qr_b64}"
            printf '%s\n' '---GLWARP-QR-END---'
        fi
    fi
}

emit_api_credentials_output() {
    if (( SKIP_API == 1 )) || [[ ! -s "${API_TOKEN_FILE}" ]]; then
        return 0
    fi
    local endpoint_host="$1"
    local listen_port="$2"
    local hopping_range="$3"
    local api_token
    api_token="$(tr -d '[:space:]' < "${API_TOKEN_FILE}")"
    local url_host="${endpoint_host}"
    if [[ "${url_host}" == *:* && "${url_host}" != \[* ]]; then
        url_host="[${url_host}]"
    fi
    local cert_pin="${ACTIVE_CERT_SHA256}"
    if [[ -z "${cert_pin}" && -f "${SERVER_META_FILE}" ]]; then
        cert_pin="$(read_meta_value cert_sha256 || true)"
    fi
    printf '%s\n' '---GLWARP-API-BEGIN---'
    python3 -c '
import json, sys
print(json.dumps({
    "api_base_url": f"https://{sys.argv[1]}/api/glwarp",
    "api_token": sys.argv[2],
    "cert_sha256": sys.argv[3],
    "listen_port": int(sys.argv[4]),
    "hopping_range": sys.argv[5],
}))
' "${url_host}" "${api_token}" "${cert_pin}" "${listen_port}" "${hopping_range}"
    printf '%s\n' '---GLWARP-API-END---'
}

write_client_conf() {
    local dest="$1"
    local client_priv="$2"
    local client_ip="$3"
    local dns="$4"
    local mtu="$5"
    local jc="$6"
    local jmin="$7"
    local jmax="$8"
    local s1="$9"
    local s2="${10}"
    local s3="${11}"
    local s4="${12}"
    local h1="${13}"
    local h2="${14}"
    local h3="${15}"
    local h4="${16}"
    local i1="${17}"
    local i2="${18}"
    local i3="${19}"
    local i4="${20}"
    local i5="${21}"
    local hpk="${22}"
    local cpa="${23}"
    local rekey_after="${24}"
    local rekey_timeout="${25}"
    local reject_after="${26}"
    local keepalive_timeout="${27}"
    local max_attempts="${28}"
    local random_trailers="${29}"
    local server_pub="${30}"
    local psk="${31}"
    local endpoint="${32}"
    local port="${33}"

    local ep_host="${endpoint}"
    if [[ "${ep_host}" == *:* && "${ep_host}" != \[* ]]; then
        ep_host="[${ep_host}]"
    fi

    mkdir -p "${CLIENTS_DIR}"
    chmod 700 "${CLIENTS_DIR}"

    local tmp_conf
    tmp_conf="$(mktemp -p "${CLIENTS_DIR}" ".tmp.XXXXXX")"
    chmod 600 "${tmp_conf}"

    {
        printf '[Interface]\n'
        printf 'PrivateKey = %s\n' "${client_priv}"
        printf 'Address = %s/32\n' "${client_ip}"
        printf 'DNS = %s\n' "${dns}"
        printf 'MTU = %s\n' "${mtu}"
        printf 'Jc = %s\n' "${jc}"
        printf 'Jmin = %s\n' "${jmin}"
        printf 'Jmax = %s\n' "${jmax}"
        printf 'S1 = %s\n' "${s1}"
        printf 'S2 = %s\n' "${s2}"
        printf 'S3 = %s\n' "${s3}"
        printf 'S4 = %s\n' "${s4}"
        printf 'H1 = %s\n' "${h1}"
        printf 'H2 = %s\n' "${h2}"
        printf 'H3 = %s\n' "${h3}"
        printf 'H4 = %s\n' "${h4}"
        [[ -n "${i1}" ]] && printf 'I1 = %s\n' "${i1}"
        [[ -n "${i2}" ]] && printf 'I2 = %s\n' "${i2}"
        [[ -n "${i3}" ]] && printf 'I3 = %s\n' "${i3}"
        [[ -n "${i4}" ]] && printf 'I4 = %s\n' "${i4}"
        [[ -n "${i5}" ]] && printf 'I5 = %s\n' "${i5}"
        [[ -n "${hpk}" ]] && printf 'HeaderProtectionKey = %s\n' "${hpk}"
        [[ -n "${cpa}" ]] && printf 'ContentPaddingAddition = %s\n' "${cpa}"
        [[ -n "${rekey_after}" ]] && printf 'RekeyAfterTime = %s\n' "${rekey_after}"
        [[ -n "${rekey_timeout}" ]] && printf 'RekeyTimeout = %s\n' "${rekey_timeout}"
        [[ -n "${reject_after}" ]] && printf 'RejectAfterTime = %s\n' "${reject_after}"
        [[ -n "${keepalive_timeout}" ]] && printf 'KeepaliveTimeout = %s\n' "${keepalive_timeout}"
        [[ -n "${max_attempts}" ]] && printf 'MaxHandshakeAttempts = %s\n' "${max_attempts}"
        [[ -n "${random_trailers}" ]] && printf 'RandomTrailers = %s\n' "${random_trailers}"
        printf '\n'
        printf '[Peer]\n'
        printf 'PublicKey = %s\n' "${server_pub}"
        [[ -n "${psk}" ]] && printf 'PresharedKey = %s\n' "${psk}"
        printf 'AllowedIPs = 0.0.0.0/0, ::/0\n'
        printf 'Endpoint = %s:%s\n' "${ep_host}" "${port}"
        printf 'PersistentKeepalive = %s\n' "${DEFAULT_KEEPALIVE}"
    } > "${tmp_conf}"

    validate_awg_config_file "${tmp_conf}" 28
    chmod 600 "${tmp_conf}"
    mv -f "${tmp_conf}" "${dest}"
}

allocate_next_client_ip() {
    python3 -c '
import glob, os, re, sys
conf_file, clients_dir, prefix = sys.argv[1], sys.argv[2], sys.argv[3]
used = {1}
pat = re.compile(rf"\b{re.escape(prefix)}\.(\d+)\b")

def scan_file(path):
    try:
        with open(path, "r", encoding="utf-8") as fh:
            for line in fh:
                s = line.strip()
                if s.startswith("#") or s.startswith(";") or "=" not in s:
                    continue
                k, v = s.split("=", 1)
                if k.strip().lower() in ("allowedips", "address"):
                    for m in pat.finditer(v):
                        used.add(int(m.group(1)))
    except FileNotFoundError:
        pass

scan_file(conf_file)
if os.path.isdir(clients_dir):
    for p in glob.glob(os.path.join(clients_dir, "*.conf")):
        scan_file(p)

for octet in range(2, 255):
    if octet not in used:
        print(f"{prefix}.{octet}")
        sys.exit(0)
raise SystemExit("Нет свободных IP-адресов в подсети 10.66.66.2..254")
' "${CONF_FILE}" "${CLIENTS_DIR}" "${SERVER_SUBNET_PREFIX}"
}

extract_endpoint_host_from_existing_client() {
    local first_conf=""
    if [[ -d "${CLIENTS_DIR}" ]]; then
        first_conf="$(find "${CLIENTS_DIR}" -maxdepth 1 -type f -name '*.conf' | sort | head -n 1 || true)"
    fi
    if [[ -z "${first_conf}" ]]; then
        return 0
    fi
    local ep
    ep="$(read_ini_value "${first_conf}" "Peer" "Endpoint")"
    if [[ -z "${ep}" ]]; then
        return 0
    fi
    python3 -c '
import re, sys
ep = sys.argv[1].strip()
m = re.match(r"^\[([^\]]+)\]:\d+$", ep)
if m:
    print(m.group(1))
elif ":" in ep:
    print(ep.rsplit(":", 1)[0])
' "${ep}"
}

apply_live_syncconf() {
    local backup_conf="$1"
    if ip link show "${INTERFACE_NAME}" >/dev/null 2>&1; then
        local stripped_file="${TMP_DIR}/awg0.stripped"
        if ! "${AWG_QUICK_BIN}" strip "${INTERFACE_NAME}" > "${stripped_file}" \
            || ! grep -q '^\[Interface\]' "${stripped_file}"; then
            cp -p "${backup_conf}" "${CONF_FILE}"
            chmod 600 "${CONF_FILE}"
            die "Не удалось выполнить awg-quick strip ${INTERFACE_NAME}; изменения отменены."
        fi
        chmod 600 "${stripped_file}"
        if ! "${AWG_BIN}" syncconf "${INTERFACE_NAME}" "${stripped_file}"; then
            cp -p "${backup_conf}" "${CONF_FILE}"
            chmod 600 "${CONF_FILE}"
            die "Не удалось применить конфигурацию через awg syncconf ${INTERFACE_NAME}; изменения отменены."
        fi
        log_info "Конфигурация применена без разрыва существующих сессий (awg syncconf)."
    else
        log_warn "Интерфейс ${INTERFACE_NAME} сейчас не активен; изменения сохранены в ${CONF_FILE}."
    fi
}

# ---------------------------------------------------------------------------
# Client add / remove & live port rotation (no server restart)
# ---------------------------------------------------------------------------
add_client_to_existing_server() {
    local new_name="$1"
    validate_client_name "${new_name}"

    [[ -f "${CONF_FILE}" ]] || die "Конфиг сервера ${CONF_FILE} не найден. Сначала выполните установку сервера."
    [[ -x "${AWG_BIN}" ]] || die "Бинарник ${AWG_BIN} не найден. Сначала выполните установку сервера."
    [[ -x "${AWG_QUICK_BIN}" ]] || die "Бинарник ${AWG_QUICK_BIN} не найден. Сначала выполните установку сервера."

    export WG_QUICK_USERSPACE_IMPLEMENTATION="${AWG_GO_BIN}"
    mkdir -p "${CLIENTS_DIR}"
    chmod 700 "${CLIENTS_DIR}"

    if command -v flock >/dev/null 2>&1; then
        exec 9>"${LOCK_FILE}"
        flock -x 9
    fi

    local client_conf="${CLIENTS_DIR}/${new_name}.conf"
    if [[ -e "${client_conf}" ]]; then
        die "Клиент '${new_name}' уже существует (${client_conf})."
    fi
    if grep -Fqx "# GLWARP-CLIENT: ${new_name}" "${CONF_FILE}"; then
        die "Клиент '${new_name}' уже присутствует в ${CONF_FILE}."
    fi

    backup_awg_config

    local server_priv listen_port server_pub
    server_priv="$(read_ini_value "${CONF_FILE}" "Interface" "PrivateKey")"
    [[ -n "${server_priv}" ]] || die "Не удалось прочитать PrivateKey из ${CONF_FILE}."
    server_pub="$(printf '%s\n' "${server_priv}" | "${AWG_BIN}" pubkey)"

    listen_port="$(read_ini_value "${CONF_FILE}" "Interface" "ListenPort")"
    [[ -n "${listen_port}" ]] || die "Не удалось прочитать ListenPort из ${CONF_FILE}."

    local client_port="${listen_port}"
    if [[ -n "${CLIENT_PORT_OVERRIDE}" ]]; then
        client_port="${CLIENT_PORT_OVERRIDE}"
    fi

    local client_ip
    client_ip="$(allocate_next_client_ip)"

    local jc jmin jmax s1 s2 s3 s4 h1 h2 h3 h4 hpk cpa
    local rekey_after rekey_timeout reject_after keepalive_timeout max_attempts random_trailers
    jc="$(read_ini_value "${CONF_FILE}" "Interface" "Jc")"
    jmin="$(read_ini_value "${CONF_FILE}" "Interface" "Jmin")"
    jmax="$(read_ini_value "${CONF_FILE}" "Interface" "Jmax")"
    s1="$(read_ini_value "${CONF_FILE}" "Interface" "S1")"
    s2="$(read_ini_value "${CONF_FILE}" "Interface" "S2")"
    s3="$(read_ini_value "${CONF_FILE}" "Interface" "S3")"
    s4="$(read_ini_value "${CONF_FILE}" "Interface" "S4")"
    h1="$(read_ini_value "${CONF_FILE}" "Interface" "H1")"
    h2="$(read_ini_value "${CONF_FILE}" "Interface" "H2")"
    h3="$(read_ini_value "${CONF_FILE}" "Interface" "H3")"
    h4="$(read_ini_value "${CONF_FILE}" "Interface" "H4")"
    hpk="$(read_ini_value "${CONF_FILE}" "Interface" "HeaderProtectionKey")"
    cpa="$(read_ini_value "${CONF_FILE}" "Interface" "ContentPaddingAddition")"
    rekey_after="$(read_ini_value "${CONF_FILE}" "Interface" "RekeyAfterTime")"
    rekey_timeout="$(read_ini_value "${CONF_FILE}" "Interface" "RekeyTimeout")"
    reject_after="$(read_ini_value "${CONF_FILE}" "Interface" "RejectAfterTime")"
    keepalive_timeout="$(read_ini_value "${CONF_FILE}" "Interface" "KeepaliveTimeout")"
    max_attempts="$(read_ini_value "${CONF_FILE}" "Interface" "MaxHandshakeAttempts")"
    random_trailers="$(read_ini_value "${CONF_FILE}" "Interface" "RandomTrailers")"

    # Client-side junk preset override (does not affect server framing S1..S4/H1..H4)
    case "${CLIENT_JUNK_PRESET}" in
        balanced|bal) jc=16; jmin=40; jmax=70 ;;
        light) jc=5; jmin=40; jmax=70 ;;
        minimal|min) jc=3; jmin=8; jmax=30 ;;
        none) jc=0; jmin=0; jmax=0 ;;
        standard|std|*) ;;
    esac

    # Client-side AWG mode override (always preserves server HeaderProtectionKey/S1..S4/H1..H4)
    case "${CLIENT_AWG_MODE}" in
        enhanced)
            cpa="27-97"
            rekey_after="95-130"
            rekey_timeout="4-7"
            reject_after="165-195"
            keepalive_timeout="8-15"
            max_attempts="18-24"
            ;;
        awg2|off)
            cpa=""
            rekey_after=""
            rekey_timeout=""
            reject_after=""
            keepalive_timeout=""
            max_attempts=""
            ;;
        standard|custom|*) ;;
    esac

    local ref_client=""
    ref_client="$(find "${CLIENTS_DIR}" -maxdepth 1 -type f -name '*.conf' | sort | head -n 1 || true)"

    local dns="${DNS_SERVERS}"
    if (( DNS_EXPLICIT == 0 )) && [[ -n "${ref_client}" ]]; then
        local ref_dns
        ref_dns="$(read_ini_value "${ref_client}" "Interface" "DNS")"
        [[ -n "${ref_dns}" ]] && dns="${ref_dns}"
    fi

    local mtu="${MTU_VALUE}"
    if (( MTU_EXPLICIT == 0 )); then
        local srv_mtu
        srv_mtu="$(read_ini_value "${CONF_FILE}" "Interface" "MTU")"
        if [[ -n "${srv_mtu}" ]]; then
            mtu="${srv_mtu}"
        elif [[ -n "${ref_client}" ]]; then
            local ref_mtu
            ref_mtu="$(read_ini_value "${ref_client}" "Interface" "MTU")"
            [[ -n "${ref_mtu}" ]] && mtu="${ref_mtu}"
        fi
    fi

    local i1="${DEFAULT_I1}" i2="${DEFAULT_I2}" i3="${DEFAULT_I3}" i4="${DEFAULT_I4}" i5="${DEFAULT_I5}"
    if [[ -n "${ref_client}" ]]; then
        local ref_i1 ref_i2 ref_i3 ref_i4 ref_i5
        ref_i1="$(read_ini_value "${ref_client}" "Interface" "I1")"
        ref_i2="$(read_ini_value "${ref_client}" "Interface" "I2")"
        ref_i3="$(read_ini_value "${ref_client}" "Interface" "I3")"
        ref_i4="$(read_ini_value "${ref_client}" "Interface" "I4")"
        ref_i5="$(read_ini_value "${ref_client}" "Interface" "I5")"
        if [[ -n "${ref_i1}" ]]; then i1="${ref_i1}"; fi
        if [[ -n "${ref_i2}" ]]; then i2="${ref_i2}"; fi
        if [[ -n "${ref_i3}" ]]; then i3="${ref_i3}"; fi
        if [[ -n "${ref_i4}" ]]; then i4="${ref_i4}"; fi
        if [[ -n "${ref_i5}" ]]; then i5="${ref_i5}"; fi
    fi

    if [[ -n "${CLIENT_SNI}" ]]; then
        i1="$(generate_quic_sni_i1 "${CLIENT_SNI}")"
    fi

    local endpoint=""
    if [[ -n "${ENDPOINT_ARG}" ]]; then
        endpoint="${ENDPOINT_ARG}"
    else
        endpoint="$(extract_endpoint_host_from_existing_client || true)"
        if [[ -z "${endpoint}" && -f "${SERVER_META_FILE}" ]]; then
            endpoint="$(read_meta_value endpoint || true)"
        fi
        if [[ -z "${endpoint}" ]]; then
            endpoint="$(resolve_endpoint)"
        fi
    fi

    local client_priv client_pub psk attempt
    for attempt in 1 2 3; do
        client_priv="$("${AWG_BIN}" genkey)"
        client_pub="$(printf '%s\n' "${client_priv}" | "${AWG_BIN}" pubkey)"
        if ! grep -Fq "${client_pub}" "${CONF_FILE}"; then
            break
        fi
        client_pub=""
    done
    [[ -n "${client_pub}" ]] || die "Не удалось сгенерировать уникальный ключ клиента."
    psk="$("${AWG_BIN}" genpsk)"

    ensure_tmp_dir
    local backup_conf="${TMP_DIR}/awg0.conf.bak"
    cp -p "${CONF_FILE}" "${backup_conf}"
    chmod 600 "${backup_conf}"

    {
        printf '\n# GLWARP-CLIENT: %s\n' "${new_name}"
        printf '[Peer]\n'
        printf 'PublicKey = %s\n' "${client_pub}"
        printf 'PresharedKey = %s\n' "${psk}"
        printf 'AllowedIPs = %s/32\n' "${client_ip}"
    } >> "${CONF_FILE}"
    chmod 600 "${CONF_FILE}"

    apply_live_syncconf "${backup_conf}"

    write_client_conf \
        "${client_conf}" \
        "${client_priv}" "${client_ip}" "${dns}" "${mtu}" \
        "${jc}" "${jmin}" "${jmax}" \
        "${s1}" "${s2}" "${s3}" "${s4}" \
        "${h1}" "${h2}" "${h3}" "${h4}" \
        "${i1}" "${i2}" "${i3}" "${i4}" "${i5}" \
        "${hpk}" "${cpa}" \
        "${rekey_after}" "${rekey_timeout}" "${reject_after}" \
        "${keepalive_timeout}" "${max_attempts}" "${random_trailers}" \
        "${server_pub}" "${psk}" "${endpoint}" "${client_port}"

    backup_awg_config
    log_info "Создан новый клиент '${new_name}' (${client_ip}/32): ${client_conf}"
    emit_client_output "${client_conf}" "${new_name}"
}

remove_client_from_server() {
    local target="$1"
    [[ -f "${CONF_FILE}" ]] || die "Конфиг сервера ${CONF_FILE} не найден."
    [[ -x "${AWG_BIN}" ]] || die "Бинарник ${AWG_BIN} не найден."
    [[ -x "${AWG_QUICK_BIN}" ]] || die "Бинарник ${AWG_QUICK_BIN} не найден."

    export WG_QUICK_USERSPACE_IMPLEMENTATION="${AWG_GO_BIN}"
    if command -v flock >/dev/null 2>&1; then
        exec 9>"${LOCK_FILE}"
        flock -x 9
    fi

    backup_awg_config
    ensure_tmp_dir
    local backup_conf="${TMP_DIR}/awg0.conf.bak"
    cp -p "${CONF_FILE}" "${backup_conf}"
    chmod 600 "${backup_conf}"

    local removed_name
    removed_name="$(python3 -c '
import os, sys, tempfile
conf_path, target = sys.argv[1], sys.argv[2]
with open(conf_path, "r", encoding="utf-8") as fh:
    raw = fh.read()
lines = raw.splitlines(keepends=True)
blocks = []
cur_lines = []
cur_is_peer = False
cur_name = ""
cur_pub = ""
pending_comment = None

for line in lines:
    stripped = line.strip()
    if stripped.startswith("# GLWARP-CLIENT:"):
        if cur_is_peer:
            blocks.append((True, cur_name, cur_pub, cur_lines))
            cur_lines = []
            cur_is_peer = False
            cur_name = ""
            cur_pub = ""
        pending_comment = (stripped.split(":", 1)[1].strip(), line)
        continue
    if stripped.startswith("[") and stripped.endswith("]"):
        if cur_lines:
            blocks.append((cur_is_peer, cur_name, cur_pub, cur_lines))
        sec = stripped[1:-1].strip().lower()
        cur_is_peer = (sec == "peer")
        cur_lines = []
        cur_name = ""
        cur_pub = ""
        if pending_comment is not None:
            if cur_is_peer:
                cur_name = pending_comment[0]
            cur_lines.append(pending_comment[1])
            pending_comment = None
        cur_lines.append(line)
        continue
    if pending_comment is not None:
        cur_lines.append(pending_comment[1])
        pending_comment = None
    if cur_is_peer and stripped.lower().startswith("publickey") and "=" in stripped:
        cur_pub = stripped.split("=", 1)[1].strip()
    cur_lines.append(line)

if pending_comment is not None:
    cur_lines.append(pending_comment[1])
if cur_lines:
    blocks.append((cur_is_peer, cur_name, cur_pub, cur_lines))

kept = []
removed = None
for is_peer, name, pub, blines in blocks:
    if is_peer and removed is None and (name == target or (pub and pub.startswith(target))):
        removed = name or pub[:10]
        continue
    kept.extend(blines)

if removed is None:
    sys.exit(2)

parent = os.path.dirname(conf_path)
fd, tmp = tempfile.mkstemp(dir=parent, prefix=".rmpeer.")
with os.fdopen(fd, "w", encoding="utf-8") as fh:
    fh.writelines(kept)
os.chmod(tmp, 0o600)
os.replace(tmp, conf_path)
print(removed)
' "${CONF_FILE}" "${target}" 2>/dev/null)" || {
        local rc=$?
        if (( rc == 2 )); then
            die "Клиент/пир '${target}' не найден в ${CONF_FILE}."
        fi
        die "Ошибка удаления клиента '${target}'."
    }

    apply_live_syncconf "${backup_conf}"
    if [[ -n "${removed_name}" && -f "${CLIENTS_DIR}/${removed_name}.conf" ]]; then
        rm -f "${CLIENTS_DIR}/${removed_name}.conf"
    fi
    backup_awg_config
    log_info "Клиент '${removed_name}' удалён без рестарта ${INTERFACE_NAME}."
}

rotate_port_live() {
    local arg="$1"
    [[ -f "${SERVER_META_FILE}" ]] || die "Файл метаданных ${SERVER_META_FILE} не найден. Сначала выполните установку."
    local cur_endpoint cur_listen cur_hop cur_ssh cur_egress cur_domain cur_dis_v6 cur_pin
    cur_endpoint="$(read_meta_value endpoint)"
    cur_listen="$(read_meta_value listen_port)"
    cur_hop="$(read_meta_value hopping_range)"
    cur_ssh="$(read_meta_value ssh_port)"
    cur_egress="$(read_meta_value egress_if)"
    cur_domain="$(read_meta_value domain)"
    cur_dis_v6="$(read_meta_value disable_ipv6)"
    cur_pin="$(read_meta_value cert_sha256)"

    local new_hop="${cur_hop}"
    if [[ "${arg}" == "random" ]]; then
        local start
        start="$(python3 -c 'import secrets; print(secrets.randbelow(30001) + 20000)')"
        new_hop="${start}-$((start + 2000))"
    elif [[ "${arg}" =~ ^[0-9]+-[0-9]+$ ]]; then
        validate_hopping_range "${arg}"
        new_hop="${arg}"
    else
        validate_port_number "${arg}" "порт"
        # Single-port rotation redirects that UDP port to the active awg0 ListenPort without touching conntrack.
        local target_p="$((10#${arg}))"
        if (( target_p == 10#${cur_listen} )); then
            new_hop=""
        else
            new_hop="${target_p}-${target_p}"
        fi
    fi

    local dis_v6_flag="1"
    [[ "${cur_dis_v6,,}" == "false" ]] && dis_v6_flag="0"

    write_meta_json "${cur_endpoint}" "${cur_listen}" "${new_hop}" "${cur_ssh}" "${cur_egress}" "${cur_domain}" "${dis_v6_flag}" "${cur_pin}"
    # Reapply firewall rules cleanly without flushing conntrack (existing sessions remain intact!)
    if [[ -x "${FIREWALL_SCRIPT}" ]]; then
        "${FIREWALL_SCRIPT}"
    fi
    log_info "Активный порт/диапазон обновлён без сброса сессий: hopping_range='${new_hop:-none}', backend_port=${cur_listen}."
}

# ---------------------------------------------------------------------------
# Initial server config creation & service startup
# ---------------------------------------------------------------------------
create_initial_server_config() {
    mkdir -p "${CONFIG_DIR}" "${CLIENTS_DIR}"
    chmod 700 "${CONFIG_DIR}" "${CLIENTS_DIR}"

    local port="${AWG_PORT}"
    if [[ "${port}" == "random" ]]; then
        port="$(choose_random_udp_port)"
        log_info "Выбран случайный свободный UDP-порт: ${port}"
    fi
    AWG_PORT="${port}"

    local endpoint egress_if
    endpoint="$(resolve_endpoint)"
    egress_if="$(detect_egress_iface)"

    local POST_UP_RULE="" POST_DOWN_RULE=""
    build_firewall_hooks "${egress_if}"

    local server_priv server_pub client_priv client_pub psk hpk
    server_priv="$("${AWG_BIN}" genkey)"
    server_pub="$(printf '%s\n' "${server_priv}" | "${AWG_BIN}" pubkey)"
    client_priv="$("${AWG_BIN}" genkey)"
    client_pub="$(printf '%s\n' "${client_priv}" | "${AWG_BIN}" pubkey)"
    psk="$("${AWG_BIN}" genpsk)"
    hpk="$("${AWG_BIN}" genkey)"

    local AWG_JC AWG_JMIN AWG_JMAX AWG_S1 AWG_S2 AWG_S3 AWG_S4 AWG_H1 AWG_H2 AWG_H3 AWG_H4
    eval "$(generate_awg31_params "${MTU_VALUE}")"

    local cpa="16-64"
    local rekey_after="110-140"
    local rekey_timeout="4-7"
    local reject_after="165-195"
    local keepalive_timeout="8-14"
    local max_attempts="18-24"
    local random_trailers=""
    if (( ENABLE_RANDOM_TRAILERS == 1 )); then
        random_trailers="1"
    fi
    local client_ip="${SERVER_SUBNET_PREFIX}.2"

    ensure_tmp_dir
    local tmp_srv="${TMP_DIR}/awg0.conf"
    install -m 600 /dev/null "${tmp_srv}"

    {
        printf '[Interface]\n'
        printf 'Address = %s/24\n' "${SERVER_IP}"
        printf 'ListenPort = %s\n' "${AWG_PORT}"
        printf 'MTU = %s\n' "${MTU_VALUE}"
        printf 'PrivateKey = %s\n' "${server_priv}"
        printf 'DisableCookies = 1\n'
        printf 'Jc = %s\n' "${AWG_JC}"
        printf 'Jmin = %s\n' "${AWG_JMIN}"
        printf 'Jmax = %s\n' "${AWG_JMAX}"
        printf 'S1 = %s\n' "${AWG_S1}"
        printf 'S2 = %s\n' "${AWG_S2}"
        printf 'S3 = %s\n' "${AWG_S3}"
        printf 'S4 = %s\n' "${AWG_S4}"
        printf 'H1 = %s\n' "${AWG_H1}"
        printf 'H2 = %s\n' "${AWG_H2}"
        printf 'H3 = %s\n' "${AWG_H3}"
        printf 'H4 = %s\n' "${AWG_H4}"
        printf 'HeaderProtectionKey = %s\n' "${hpk}"
        printf 'ContentPaddingAddition = %s\n' "${cpa}"
        printf 'RekeyAfterTime = %s\n' "${rekey_after}"
        printf 'RekeyTimeout = %s\n' "${rekey_timeout}"
        printf 'RejectAfterTime = %s\n' "${reject_after}"
        printf 'KeepaliveTimeout = %s\n' "${keepalive_timeout}"
        printf 'MaxHandshakeAttempts = %s\n' "${max_attempts}"
        [[ -n "${random_trailers}" ]] && printf 'RandomTrailers = %s\n' "${random_trailers}"
        printf 'PostUp = %s\n' "${POST_UP_RULE}"
        printf 'PostDown = %s\n' "${POST_DOWN_RULE}"
        printf '\n# GLWARP-CLIENT: %s\n' "${CLIENT_NAME}"
        printf '[Peer]\n'
        printf 'PublicKey = %s\n' "${client_pub}"
        printf 'PresharedKey = %s\n' "${psk}"
        printf 'AllowedIPs = %s/32\n' "${client_ip}"
    } > "${tmp_srv}"

    local overhead=28
    (( DISABLE_IPV6 == 0 )) && overhead=48
    validate_awg_config_file "${tmp_srv}" "${overhead}"

    chmod 600 "${tmp_srv}"
    mv -f "${tmp_srv}" "${CONF_FILE}"
    chmod 600 "${CONF_FILE}"

    local i1="${DEFAULT_I1}"
    if [[ -n "${CLIENT_SNI}" ]]; then
        i1="$(generate_quic_sni_i1 "${CLIENT_SNI}")"
    fi
    local client_port="${CLIENT_PORT_OVERRIDE:-${AWG_PORT}}"
    local client_conf="${CLIENTS_DIR}/${CLIENT_NAME}.conf"
    write_client_conf \
        "${client_conf}" \
        "${client_priv}" "${client_ip}" "${DNS_SERVERS}" "${MTU_VALUE}" \
        "${AWG_JC}" "${AWG_JMIN}" "${AWG_JMAX}" \
        "${AWG_S1}" "${AWG_S2}" "${AWG_S3}" "${AWG_S4}" \
        "${AWG_H1}" "${AWG_H2}" "${AWG_H3}" "${AWG_H4}" \
        "${i1}" "${DEFAULT_I2}" "${DEFAULT_I3}" "${DEFAULT_I4}" "${DEFAULT_I5}" \
        "${hpk}" "${cpa}" \
        "${rekey_after}" "${rekey_timeout}" "${reject_after}" \
        "${keepalive_timeout}" "${max_attempts}" "${random_trailers}" \
        "${server_pub}" "${psk}" "${endpoint}" "${client_port}"

    log_info "Создана конфигурация сервера ${CONF_FILE} и клиента ${client_conf}."
}

start_awg_service() {
    export WG_QUICK_USERSPACE_IMPLEMENTATION="${AWG_GO_BIN}"

    if has_systemd; then
        systemctl daemon-reload
        systemctl enable "awg-quick@${INTERFACE_NAME}" >/dev/null 2>&1 || true

        if systemctl is-active --quiet "awg-quick@${INTERFACE_NAME}" && "${AWG_BIN}" show "${INTERFACE_NAME}" >/dev/null 2>&1; then
            log_info "Сервис awg-quick@${INTERFACE_NAME} уже запущен и активен."
        else
            if ! systemctl restart "awg-quick@${INTERFACE_NAME}"; then
                log_warn "Ошибка запуска awg-quick@${INTERFACE_NAME}. Последние логи:"
                journalctl -u "awg-quick@${INTERFACE_NAME}" -n 30 --no-pager >&2 || true
                die "Не удалось запустить сервис awg-quick@${INTERFACE_NAME}."
            fi
        fi

        if ! "${AWG_BIN}" show "${INTERFACE_NAME}" >/dev/null 2>&1; then
            journalctl -u "awg-quick@${INTERFACE_NAME}" -n 30 --no-pager >&2 || true
            die "Сервис запущен, но интерфейс ${INTERFACE_NAME} не отвечает на 'awg show ${INTERFACE_NAME}'."
        fi
        "${AWG_BIN}" show "${INTERFACE_NAME}" >&2
    else
        log_warn "systemd недоступен; запуск интерфейса напрямую через awg-quick up ${INTERFACE_NAME}."
        if ! ip link show "${INTERFACE_NAME}" >/dev/null 2>&1; then
            "${AWG_QUICK_BIN}" up "${INTERFACE_NAME}"
        fi
        "${AWG_BIN}" show "${INTERFACE_NAME}" >&2
    fi
}

update_api_only_mode() {
    step "[GLWARP-STEP 1/3] Проверка системы и сохранение скрипта управления..."
    check_os_and_arch
    [[ -f "${CONF_FILE}" ]] || die "Конфиг сервера ${CONF_FILE} не найден. Сначала выполните полную установку сервера."
    command -v python3 >/dev/null 2>&1 || install_dependencies
    install_self_copy

    step "[GLWARP-STEP 2/3] Обновление glwarp-api, монитора и модуля AI-прокси..."
    install_api_agent
    install_monitor_timer
    if [[ -f "/etc/psiphon/config.json" || -f "/etc/sing-box/config.json" ]]; then
        if [[ -x "${AI_PROXY_SCRIPT}" ]]; then
            "${AI_PROXY_SCRIPT}" update-units
            log_info "Обновлены tproxy.nft и systemd-юниты AI-прокси (BindsTo, rp_filter=2, meta nfproto ipv4)."
        fi
    fi

    step "[GLWARP-STEP 3/3] Проверка таймаута nginx и перезапуск API..."
    if [[ -f "${NGINX_SITE_AVAIL}" ]] && grep -q 'proxy_read_timeout 20s;' "${NGINX_SITE_AVAIL}"; then
        sed -i 's/proxy_read_timeout 20s;/proxy_read_timeout 180s;/g' "${NGINX_SITE_AVAIL}"
        if command -v nginx >/dev/null 2>&1 && nginx -t >/dev/null 2>&1; then
            if has_systemd; then
                systemctl reload nginx >/dev/null 2>&1 || true
            else
                nginx -s reload >/dev/null 2>&1 || true
            fi
            log_info "Таймаут nginx proxy_read_timeout обновлён до 180s (TLS-сертификат не изменён)."
        fi
    fi
    log_info "Обновление glwarp-api завершено без изменения awg0, пиров, токена и TLS-сертификата."
}

# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------
main() {
    parse_args "$@"
    check_root

    # Fast path: idempotent API-only update without touching awg0/peers/TLS/token
    if (( UPDATE_API_ONLY == 1 )); then
        update_api_only_mode
        exit 0
    fi

    # Fast path: live client removal
    if [[ -n "${REMOVE_CLIENT_TARGET}" ]]; then
        check_os_and_arch
        remove_client_from_server "${REMOVE_CLIENT_TARGET}"
        exit 0
    fi

    # Fast path: live port / hopping range rotation
    if [[ -n "${ROTATE_PORT_ARG}" ]]; then
        check_os_and_arch
        rotate_port_live "${ROTATE_PORT_ARG}"
        exit 0
    fi

    # Fast path: adding a new client without reinstalling
    if (( ADD_CLIENT_MODE == 1 )); then
        check_os_and_arch
        command -v python3 >/dev/null 2>&1 || install_dependencies
        add_client_to_existing_server "${ADD_CLIENT_NAME}"
        exit 0
    fi

    # Fast path: re-applying firewall only
    if (( APPLY_FIREWALL_ONLY == 1 )); then
        check_os_and_arch
        install_firewall_script
        apply_firewall_now
        exit 0
    fi

    step "[GLWARP-STEP 1/7] Проверка системы и установка зависимостей..."
    check_os_and_arch
    resolve_ssh_port
    install_dependencies
    install_self_copy

    step "[GLWARP-STEP 2/7] Установка Go 1.25 и сборка amneziawg-go (AWG 3.1)..."
    install_amneziawg_go

    step "[GLWARP-STEP 3/7] Установка amneziawg-tools (awg / awg-quick)..."
    install_amneziawg_tools
    install_systemd_dropin

    step "[GLWARP-STEP 4/7] Генерация ключей и параметров AWG 3.1..."
    local reused_existing=0
    local resolved_endpoint=""
    local egress_if=""
    egress_if="$(detect_egress_iface)"

    if [[ -f "${CONF_FILE}" ]]; then
        reused_existing=1
        chmod 700 "${CONFIG_DIR}"
        chmod 600 "${CONF_FILE}"
        mkdir -p "${CLIENTS_DIR}"
        chmod 700 "${CLIENTS_DIR}"
        find "${CLIENTS_DIR}" -maxdepth 1 -type f -name '*.conf' -exec chmod 600 {} +
        local existing_port
        existing_port="$(read_ini_value "${CONF_FILE}" "Interface" "ListenPort")"
        if [[ -n "${existing_port}" ]]; then
            AWG_PORT="${existing_port}"
        fi
        resolved_endpoint="$(read_meta_value endpoint 2>/dev/null || true)"
        if [[ -z "${resolved_endpoint}" ]]; then
            resolved_endpoint="$(extract_endpoint_host_from_existing_client || true)"
        fi
        if [[ -z "${resolved_endpoint}" ]]; then
            resolved_endpoint="$(resolve_endpoint)"
        fi
        if [[ -z "${HOPPING_RANGE}" ]]; then
            HOPPING_RANGE="$(read_meta_value hopping_range 2>/dev/null || true)"
        fi
        log_info "Обнаружен существующий конфиг ${CONF_FILE} (порт ${AWG_PORT}) — ключи и клиенты сохранены."
    else
        create_initial_server_config
        resolved_endpoint="$(extract_endpoint_host_from_existing_client || resolve_endpoint)"
    fi

    step "[GLWARP-STEP 5/7] Настройка сети, nginx-заглушки, API и файрвола..."
    configure_sysctl
    install_decoy_and_nginx "${resolved_endpoint}"
    write_meta_json "${resolved_endpoint}" "${AWG_PORT}" "${HOPPING_RANGE}" \
        "${SSH_PORT_RESOLVED}" "${egress_if}" "${DOMAIN_ARG}" "${DISABLE_IPV6}" "${ACTIVE_CERT_SHA256}"
    install_firewall_script
    apply_firewall_now
    install_api_agent
    install_monitor_timer

    step "[GLWARP-STEP 6/7] Запуск сервиса awg-quick@awg0..."
    start_awg_service
    if (( ENABLE_AI_PROXY == 1 )) && [[ -x "${AI_PROXY_SCRIPT}" ]]; then
        log_info "Установка и запуск AI-прокси (Psiphon ${AI_PROXY_COUNTRY} + sing-box TPROXY)..."
        if ! bash "${AI_PROXY_SCRIPT}" install --country "${AI_PROXY_COUNTRY}" --presets "google_ai"; then
            log_warn "Не удалось автоматически установить AI-прокси; его можно включить позже из приложения."
        fi
    fi
    backup_awg_config

    step "[GLWARP-STEP 7/7] Формирование клиентского конфига и данных API..."
    local out_conf="${CLIENTS_DIR}/${CLIENT_NAME}.conf"
    local out_name="${CLIENT_NAME}"
    if (( reused_existing == 1 )) && [[ ! -f "${out_conf}" ]]; then
        local first_existing
        first_existing="$(find "${CLIENTS_DIR}" -maxdepth 1 -type f -name '*.conf' | sort | head -n 1 || true)"
        if [[ -n "${first_existing}" ]]; then
            out_conf="${first_existing}"
            out_name="$(basename "${first_existing}" .conf)"
            log_info "Выводится существующий клиентский конфиг: ${out_conf}"
        else
            log_info "Клиентские конфиги не найдены; создаётся новый клиент '${CLIENT_NAME}'."
            add_client_to_existing_server "${CLIENT_NAME}"
            emit_api_credentials_output "${resolved_endpoint}" "${AWG_PORT}" "${HOPPING_RANGE}"
            exit 0
        fi
    fi

    emit_client_output "${out_conf}" "${out_name}"
    emit_api_credentials_output "${resolved_endpoint}" "${AWG_PORT}" "${HOPPING_RANGE}"
}

main "$@"
