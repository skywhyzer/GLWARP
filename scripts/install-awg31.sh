#!/usr/bin/env bash
# GLWARP: Idempotent installer for userspace AmneziaWG 3.1 server on Ubuntu/Debian (amd64/arm64).
# Requires root privileges. Supports --add-client for adding peers without downtime.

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
readonly GO_VERSION_MARKER="${CONFIG_DIR}/.glwarp-go-version"
readonly TOOLS_VERSION_MARKER="${CONFIG_DIR}/.glwarp-tools-version"
readonly SYSCTL_FILE="/etc/sysctl.d/99-glwarp-awg.conf"
readonly SYSTEMD_DROPIN_DIR="/etc/systemd/system/awg-quick@awg0.service.d"
readonly SYSTEMD_DROPIN_FILE="${SYSTEMD_DROPIN_DIR}/userspace.conf"
readonly INSTALL_SELF_PATH="/usr/local/sbin/glwarp-awg31"
readonly LOCK_FILE="/run/glwarp-awg31.lock"

readonly SERVER_SUBNET_PREFIX="10.66.66"
readonly SERVER_IP="${SERVER_SUBNET_PREFIX}.1"
readonly SERVER_CIDR="${SERVER_SUBNET_PREFIX}.0/24"
readonly INTERFACE_NAME="awg0"
readonly NFT_TABLE="glwarp_awg"

readonly DEFAULT_CLIENT_NAME="glwarp-1"
readonly DEFAULT_DNS="1.1.1.1, 1.0.0.1"
readonly DEFAULT_MTU="1280"
readonly DEFAULT_KEEPALIVE="25"

readonly DEFAULT_I1="<b 0xc00000000108><r 32><t><r 24>"
readonly DEFAULT_I2="<b 0xc00000000108><r 24>"
readonly DEFAULT_I3="<r 48>"
readonly DEFAULT_I4="<r 32>"
readonly DEFAULT_I5="<r 16>"

# Mutable CLI options
AWG_PORT="${AWG_PORT:-443}"
CLIENT_NAME="${DEFAULT_CLIENT_NAME}"
ADD_CLIENT_NAME=""
ENDPOINT_ARG=""
DNS_SERVERS="${DEFAULT_DNS}"
DNS_EXPLICIT=0
MTU_VALUE="${DEFAULT_MTU}"
MTU_EXPLICIT=0
NON_INTERACTIVE=0

GO_ARCH=""
TMP_DIR=""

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

Устанавливает userspace-сервер AmneziaWG 3.1 на Ubuntu/Debian (amd64/arm64).
Скрипт идемпотентен: повторный запуск без --add-client не перезаписывает ключи
и существующих клиентов.

Опции:
  --port <1..65535|random>   UDP-порт сервера (по умолчанию: AWG_PORT или 443).
                             Если указан random — выбирается свободный порт 20000..60000.
  --client <name>            Имя первого клиента при первичной установке (по умолчанию: glwarp-1).
  --add-client <name>        Добавить нового клиента без переустановки и разрыва сессий.
  --endpoint <ip-or-host>    Внешний IP или домен сервера для клиентского конфига.
  --dns <servers>            DNS-серверы клиента (по умолчанию: "1.1.1.1, 1.0.0.1").
  --mtu <mtu>                MTU интерфейса (по умолчанию: 1280).
  --non-interactive          Неинтерактивный режим (DEBIAN_FRONTEND=noninteractive).
  -h, --help                 Показать эту справку и выйти.

Переменные окружения:
  AWG_PORT                   Порт по умолчанию, если не передан --port (по умолчанию: 443).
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

validate_port_arg() {
    local port="$1"
    if [[ "${port}" == "random" ]]; then
        return 0
    fi
    if [[ ! "${port}" =~ ^[0-9]+$ ]] || (( port < 1 || port > 65535 )); then
        die "Некорректный порт '${port}'. Укажите число от 1 до 65535 или 'random'."
    fi
}

validate_mtu() {
    local mtu="$1"
    if [[ ! "${mtu}" =~ ^[0-9]+$ ]] || (( mtu < 576 || mtu > 9000 )); then
        die "Некорректный MTU '${mtu}'. Укажите число от 576 до 9000."
    fi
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
    if [[ "${ep}" =~ [[:space:]] ]]; then
        die "Некорректный --endpoint '${ep}': пробелы недопустимы."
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
                (( $# >= 2 )) || die "Для --add-client требуется имя клиента."
                ADD_CLIENT_NAME="$2"
                shift 2
                ;;
            --add-client=*)
                ADD_CLIENT_NAME="${1#*=}"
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
    if [[ -n "${ADD_CLIENT_NAME}" ]]; then
        validate_client_name "${ADD_CLIENT_NAME}"
    fi
    if [[ -n "${ENDPOINT_ARG}" ]]; then
        validate_endpoint_value "${ENDPOINT_ARG}"
    fi
    validate_mtu "${MTU_VALUE}"
    if [[ -z "${DNS_SERVERS// /}" ]]; then
        die "Параметр --dns не может быть пустым."
    fi
}

# ---------------------------------------------------------------------------
# System checks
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
        die "Устройство /dev/net/tun недоступно. Похоже, интерфейс TUN отключён у VPS-провайдера (включите TUN/TAP в панели управления VPS и повторите попытку)."
    fi

    log_info "Система: ${PRETTY_NAME:-${os_id}} (${arch} -> Go ${GO_ARCH}), TUN доступен."
}

has_systemd() {
    command -v systemctl >/dev/null 2>&1 && [[ -d /run/systemd/system ]]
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
    )

    if ! command -v nft >/dev/null 2>&1 && ! command -v iptables >/dev/null 2>&1; then
        required_pkgs+=(iptables)
    fi

    local -a missing_pkgs=()
    local pkg
    for pkg in "${required_pkgs[@]}"; do
        if ! dpkg-query -W -f='${Status}' "${pkg}" 2>/dev/null | grep -q "install ok installed"; then
            missing_pkgs+=("${pkg}")
        fi
    done

    if (( ${#missing_pkgs[@]} == 0 )); then
        log_info "Все системные зависимости уже установлены."
        return 0
    fi

    log_info "Установка пакетов: ${missing_pkgs[*]}"
    export DEBIAN_FRONTEND=noninteractive
    apt-get update -qq
    apt-get install -y --no-install-recommends \
        -o Dpkg::Options::=--force-confdef \
        -o Dpkg::Options::=--force-confold \
        "${missing_pkgs[@]}"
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
        log_warn "Скрипт запущен не из обычного файла (например, через pipe/stdin); копирование в ${INSTALL_SELF_PATH} пропущено."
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
# Networking, port, endpoint & firewall helpers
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

build_firewall_hooks() {
    local egress_if="$1"
    if nft_works; then
        POST_UP_RULE="nft add table inet ${NFT_TABLE} && nft flush table inet ${NFT_TABLE} && nft 'add chain inet ${NFT_TABLE} forward { type filter hook forward priority filter; policy accept; }' && nft 'add rule inet ${NFT_TABLE} forward iifname \"%i\" tcp flags syn / syn,rst tcp option maxseg size set rt mtu' && nft 'add rule inet ${NFT_TABLE} forward oifname \"%i\" tcp flags syn / syn,rst tcp option maxseg size set rt mtu' && nft 'add rule inet ${NFT_TABLE} forward iifname \"%i\" accept' && nft 'add rule inet ${NFT_TABLE} forward oifname \"%i\" ct state related,established accept' && nft 'add rule inet ${NFT_TABLE} forward oifname \"%i\" accept' && nft 'add chain inet ${NFT_TABLE} postrouting { type nat hook postrouting priority srcnat; policy accept; }' && nft 'add rule inet ${NFT_TABLE} postrouting oifname \"${egress_if}\" ip saddr ${SERVER_CIDR} masquerade'"
        POST_DOWN_RULE="nft delete table inet ${NFT_TABLE} 2>/dev/null || true"
        log_info "Выбран бэкенд NAT/firewall: nftables (таблица inet ${NFT_TABLE}, egress=${egress_if})."
    elif command -v iptables >/dev/null 2>&1; then
        POST_UP_RULE="iptables -C FORWARD -i %i -j ACCEPT 2>/dev/null || iptables -I FORWARD 1 -i %i -j ACCEPT; iptables -C FORWARD -o %i -m conntrack --ctstate RELATED,ESTABLISHED -j ACCEPT 2>/dev/null || iptables -I FORWARD 1 -o %i -m conntrack --ctstate RELATED,ESTABLISHED -j ACCEPT; iptables -C FORWARD -o %i -j ACCEPT 2>/dev/null || iptables -I FORWARD 1 -o %i -j ACCEPT; iptables -t nat -C POSTROUTING -s ${SERVER_CIDR} -o ${egress_if} -j MASQUERADE 2>/dev/null || iptables -t nat -A POSTROUTING -s ${SERVER_CIDR} -o ${egress_if} -j MASQUERADE; iptables -t mangle -C FORWARD -p tcp --tcp-flags SYN,RST SYN -i %i -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || iptables -t mangle -A FORWARD -p tcp --tcp-flags SYN,RST SYN -i %i -j TCPMSS --clamp-mss-to-pmtu; iptables -t mangle -C FORWARD -p tcp --tcp-flags SYN,RST SYN -o %i -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || iptables -t mangle -A FORWARD -p tcp --tcp-flags SYN,RST SYN -o %i -j TCPMSS --clamp-mss-to-pmtu"
        POST_DOWN_RULE="iptables -D FORWARD -i %i -j ACCEPT 2>/dev/null || true; iptables -D FORWARD -o %i -m conntrack --ctstate RELATED,ESTABLISHED -j ACCEPT 2>/dev/null || true; iptables -D FORWARD -o %i -j ACCEPT 2>/dev/null || true; iptables -t nat -D POSTROUTING -s ${SERVER_CIDR} -o ${egress_if} -j MASQUERADE 2>/dev/null || true; iptables -t mangle -D FORWARD -p tcp --tcp-flags SYN,RST SYN -i %i -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true; iptables -t mangle -D FORWARD -p tcp --tcp-flags SYN,RST SYN -o %i -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true"
        log_info "Выбран бэкенд NAT/firewall: iptables (egress=${egress_if})."
    else
        die "Не найден ни nft, ни iptables для настройки NAT."
    fi
}

configure_sysctl() {
    printf 'net.ipv4.ip_forward = 1\n' > "${SYSCTL_FILE}"
    chmod 644 "${SYSCTL_FILE}"
    sysctl -p "${SYSCTL_FILE}" >/dev/null
    log_info "Включён IPv4 forwarding (${SYSCTL_FILE})."
}

configure_ufw_if_active() {
    local port="$1"
    if command -v ufw >/dev/null 2>&1 && ufw status 2>/dev/null | grep -q "Status: active"; then
        ufw allow "${port}/udp" >/dev/null 2>&1 || true
        log_info "Открыт порт ${port}/udp в ufw."
    fi
}

# ---------------------------------------------------------------------------
# Config parsing, AWG 3.1 parameter generation & wg:// URI output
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

generate_awg31_params() {
    local mtu="$1"
    python3 -c '
import secrets, sys

mtu = int(sys.argv[1])
rng = secrets.SystemRandom()

def rand_range(lo, hi):
    return rng.randint(lo, hi)

# S1..S4 >= 12 (amneziawg-go HeaderCipherNonceSize = 12), no packet size collisions.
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

# H1..H4: 4 non-overlapping 32-bit ranges, shuffled randomly (never 1..4).
h_vals = [
    rand_range(100000000, 499999999),
    rand_range(500000000, 899999999),
    rand_range(900000000, 1299999999),
    rand_range(1300000000, 1699999999),
]
rng.shuffle(h_vals)

# Jc + active I packets (5) + 1 <= 128; Jmin >= 8; Jmin <= Jmax; Jmax + 48 < MTU.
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
assert s3 >= 12 and s4 >= 12
assert s1 != s2 and s1 + 56 != s2
assert s1 + 84 != s3 and s2 + 28 != s3
assert s2 != s4 + 4 and s1 + 116 != s4 and s3 + 32 != s4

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
                if s.startswith("#") or s.startswith(";"):
                    continue
                if "=" not in s:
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

# ---------------------------------------------------------------------------
# Client addition (no server reinstall, no downtime)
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

    # Serialize concurrent --add-client calls using flock when available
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

    local server_priv listen_port server_pub
    server_priv="$(read_ini_value "${CONF_FILE}" "Interface" "PrivateKey")"
    [[ -n "${server_priv}" ]] || die "Не удалось прочитать PrivateKey из ${CONF_FILE}."
    server_pub="$(printf '%s\n' "${server_priv}" | "${AWG_BIN}" pubkey)"

    listen_port="$(read_ini_value "${CONF_FILE}" "Interface" "ListenPort")"
    [[ -n "${listen_port}" ]] || die "Не удалось прочитать ListenPort из ${CONF_FILE}."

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

    # Reuse DNS/MTU/I1..I5 from an existing client config if present, respecting explicit CLI flags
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

    local endpoint=""
    if [[ -n "${ENDPOINT_ARG}" ]]; then
        endpoint="${ENDPOINT_ARG}"
    else
        endpoint="$(extract_endpoint_host_from_existing_client || true)"
        if [[ -z "${endpoint}" ]]; then
            endpoint="$(resolve_endpoint)"
        fi
    fi

    # Generate unique keypair and preshared key (guard against collisions)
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

    # Append peer atomically to awg0.conf preserving mode 600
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

    # Apply live via syncconf without dropping existing sessions
    if ip link show "${INTERFACE_NAME}" >/dev/null 2>&1; then
        local stripped_file="${TMP_DIR}/awg0.stripped"
        if ! "${AWG_QUICK_BIN}" strip "${INTERFACE_NAME}" > "${stripped_file}" \
            || ! grep -q '^\[Interface\]' "${stripped_file}" \
            || ! grep -q '^\[Peer\]' "${stripped_file}"; then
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
        log_warn "Интерфейс ${INTERFACE_NAME} сейчас не активен; peer добавлен в ${CONF_FILE}."
    fi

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
        "${server_pub}" "${psk}" "${endpoint}" "${listen_port}"

    log_info "Создан новый клиент '${new_name}' (${client_ip}/32): ${client_conf}"
    emit_client_output "${client_conf}" "${new_name}"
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
    local random_trailers="1"
    local client_ip="${SERVER_SUBNET_PREFIX}.2"

    ensure_tmp_dir
    local tmp_srv="${TMP_DIR}/awg0.conf"
    install -m 600 /dev/null "${tmp_srv}"

    cat > "${tmp_srv}" <<EOF
[Interface]
Address = ${SERVER_IP}/24
ListenPort = ${AWG_PORT}
MTU = ${MTU_VALUE}
PrivateKey = ${server_priv}
Jc = ${AWG_JC}
Jmin = ${AWG_JMIN}
Jmax = ${AWG_JMAX}
S1 = ${AWG_S1}
S2 = ${AWG_S2}
S3 = ${AWG_S3}
S4 = ${AWG_S4}
H1 = ${AWG_H1}
H2 = ${AWG_H2}
H3 = ${AWG_H3}
H4 = ${AWG_H4}
HeaderProtectionKey = ${hpk}
ContentPaddingAddition = ${cpa}
RekeyAfterTime = ${rekey_after}
RekeyTimeout = ${rekey_timeout}
RejectAfterTime = ${reject_after}
KeepaliveTimeout = ${keepalive_timeout}
MaxHandshakeAttempts = ${max_attempts}
RandomTrailers = ${random_trailers}
PostUp = ${POST_UP_RULE}
PostDown = ${POST_DOWN_RULE}

# GLWARP-CLIENT: ${CLIENT_NAME}
[Peer]
PublicKey = ${client_pub}
PresharedKey = ${psk}
AllowedIPs = ${client_ip}/32
EOF
    chmod 600 "${tmp_srv}"
    mv -f "${tmp_srv}" "${CONF_FILE}"
    chmod 600 "${CONF_FILE}"

    local client_conf="${CLIENTS_DIR}/${CLIENT_NAME}.conf"
    write_client_conf \
        "${client_conf}" \
        "${client_priv}" "${client_ip}" "${DNS_SERVERS}" "${MTU_VALUE}" \
        "${AWG_JC}" "${AWG_JMIN}" "${AWG_JMAX}" \
        "${AWG_S1}" "${AWG_S2}" "${AWG_S3}" "${AWG_S4}" \
        "${AWG_H1}" "${AWG_H2}" "${AWG_H3}" "${AWG_H4}" \
        "${DEFAULT_I1}" "${DEFAULT_I2}" "${DEFAULT_I3}" "${DEFAULT_I4}" "${DEFAULT_I5}" \
        "${hpk}" "${cpa}" \
        "${rekey_after}" "${rekey_timeout}" "${reject_after}" \
        "${keepalive_timeout}" "${max_attempts}" "${random_trailers}" \
        "${server_pub}" "${psk}" "${endpoint}" "${AWG_PORT}"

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

# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------
main() {
    parse_args "$@"
    check_root

    # Fast path: adding a new client without reinstalling
    if [[ -n "${ADD_CLIENT_NAME}" ]]; then
        check_os_and_arch
        command -v python3 >/dev/null 2>&1 || install_dependencies
        add_client_to_existing_server "${ADD_CLIENT_NAME}"
        exit 0
    fi

    step "[GLWARP-STEP 1/7] Проверка системы и установка зависимостей..."
    check_os_and_arch
    install_dependencies
    install_self_copy

    step "[GLWARP-STEP 2/7] Установка Go 1.25 и сборка amneziawg-go (AWG 3.1)..."
    install_amneziawg_go

    step "[GLWARP-STEP 3/7] Установка amneziawg-tools (awg / awg-quick)..."
    install_amneziawg_tools
    install_systemd_dropin

    step "[GLWARP-STEP 4/7] Генерация ключей и параметров AWG 3.1..."
    local reused_existing=0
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
        log_info "Обнаружен существующий конфиг ${CONF_FILE} (порт ${AWG_PORT}) — ключи и клиенты сохранены."
    else
        create_initial_server_config
    fi

    step "[GLWARP-STEP 5/7] Настройка сети, IP forwarding и NAT..."
    configure_sysctl
    configure_ufw_if_active "${AWG_PORT}"

    step "[GLWARP-STEP 6/7] Запуск сервиса awg-quick@awg0..."
    start_awg_service

    step "[GLWARP-STEP 7/7] Формирование клиентского конфига..."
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
            exit 0
        fi
    fi

    emit_client_output "${out_conf}" "${out_name}"
}

main "$@"
