package com.glwarp.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.glwarp.app.ui.theme.GlwarpTokens

data class HelpItem(
    val title: String,
    val description: String
)

data class HelpTopic(
    val title: String,
    val subtitle: String? = null,
    val items: List<HelpItem>
)

@Composable
fun HelpIconButton(
    onClick: () -> Unit,
    contentDescription: String = "Справка",
    modifier: Modifier = Modifier
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpBottomSheet(
    topic: HelpTopic,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = topic.title,
                        style = MaterialTheme.typography.titleLarge
                    )
                    if (!topic.subtitle.isNullOrBlank()) {
                        Text(
                            text = topic.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть"
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                topic.items.forEach { item ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = item.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius)
            ) {
                Text("Понятно")
            }
        }
    }
}

@Composable
fun HelpDialog(
    topic: HelpTopic,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = topic.title,
                    style = MaterialTheme.typography.titleLarge
                )
                if (!topic.subtitle.isNullOrBlank()) {
                    Text(
                        text = topic.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                topic.items.forEach { item ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = item.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Понятно")
            }
        }
    )
}

object GlwarpHelpTopics {

    val connectOverview = HelpTopic(
        title = "Главный экран",
        subtitle = "Быстрое подключение и управление туннелем",
        items = listOf(
            HelpItem(
                title = "Кнопка подключения",
                description = "Включает или отключает встроенный VPN. Если профиля ещё нет, он создастся автоматически."
            ),
            HelpItem(
                title = "Карточка профиля",
                description = "Показывает выбранный профиль, сервер, SNI, мусор и DNS. Нажмите, чтобы сменить профиль."
            ),
            HelpItem(
                title = "Handshake и статус связи",
                description = "Время, трафик и последний Handshake — подтверждение живой связи с сервером."
            ),
            HelpItem(
                title = "Кнопки восстановления",
                description = "При сбое Proton приложение само пробует рабочий SNI и локальный порт. «Сменить SNI» и «Сменить порт» помогают вручную, «Сменить мусор» перебирает обфускацию."
            )
        )
    )

    val connectHandshake = HelpTopic(
        title = "Что означает Handshake",
        subtitle = "Индикатор реальной связи с сервером",
        items = listOf(
            HelpItem(
                title = "Есть время (например, «5с назад»)",
                description = "Связь с сервером живая — пакеты проходят через туннель."
            ),
            HelpItem(
                title = "«Ожидание…»",
                description = "Провайдер или ТСПУ режет текущий SNI, локальный порт или мусор. При необходимости приложение само меняет SNI; вручную доступны «Сменить SNI» и «Сменить порт»."
            )
        )
    )

    val connectRecovery = HelpTopic(
        title = "Быстрое восстановление",
        subtitle = "Что нажимать, если сайты или Telegram не открываются",
        items = listOf(
            HelpItem(
                title = "Автоподбор порта и SNI",
                description = "Перебирает порты и SNI до рабочего доступа в интернет. Удачные связки запоминаются для Wi-Fi и LTE."
            ),
            HelpItem(
                title = "Сменить порт",
                description = "Для WARP меняет порт и адрес сервера, для Proton — только локальный порт без смены сервера."
            ),
            HelpItem(
                title = "Сменить SNI",
                description = "Меняет домен в I1 (приоритет .ru для LTE), сохраняя ключи и настройки."
            ),
            HelpItem(
                title = "Сменить мусор",
                description = "Переключает профиль Jc/Jmin/Jmax на следующий."
            )
        )
    )

    val configsOverview = HelpTopic(
        title = "Раздел «Конфиги»",
        subtitle = "Управление сохранёнными профилями",
        items = listOf(
            HelpItem(
                title = "Статусы «Активен» и «Выбран»",
                description = "«Активен» — туннель сейчас работает по этому профилю. «Выбран» — этот конфиг запустится при нажатии главной кнопки подключения."
            ),
            HelpItem(
                title = "Кнопка «+ Создать конфиг»",
                description = "Открывает генератор новых профилей AmneziaWG с вашими текущими настройками DNS, мусора и маршрутизации."
            ),
            HelpItem(
                title = "Обновить ключи WARP",
                description = "Сбрасывает кэшированную регистрацию Cloudflare, чтобы следующий конфиг получил полностью новую пару ключей."
            ),
            HelpItem(
                title = "Экспорт .conf и wg://",
                description = "Нажмите на любую карточку, чтобы просмотреть текст конфигурации, сохранить файл .conf или скопировать ссылку wg:// для сторонних клиентов."
            )
        )
    )

    val generatorOverview = HelpTopic(
        title = "Варианты маскировки",
        subtitle = "Какой вариант AmneziaWG выбрать",
        items = listOf(
            HelpItem(
                title = "2 вариант · QUIC (рекомендуется)",
                description = "Маскируется под обычный HTTPS/QUIC-трафик (как браузер). Лучше всего проходит современные блокировки провайдеров."
            ),
            HelpItem(
                title = "1 вариант · Статическая маска",
                description = "Классический стабильный пресет. Выбирайте его, если QUIC-вариант на вашем операторе работает нестабильно."
            ),
            HelpItem(
                title = "3 вариант · SIP маска",
                description = "Динамическая маскировка под VoIP/SIP OPTIONS (интернет-телефония). Хороший запасной вариант для провайдеров с жёстким DPI."
            ),
            HelpItem(
                title = "4 вариант · Комби (I1–I3)",
                description = "Комбинированная обфускация в три шага: короткий QUIC-пакет (I1), фрагмент заголовка (I2) и случайная энтропия <r 53> (I3) для обхода самых жёстких DPI-фильтров."
            ),
            HelpItem(
                title = "5 вариант · STUN маска",
                description = "Динамический STUN Binding Request (WebRTC, RFC 5389/8445) с валидным HMAC-SHA1 и CRC-32 FINGERPRINT. Помогает там, где режут QUIC."
            ),
            HelpItem(
                title = "6 вариант · DNS маска",
                description = "Динамический DNS-запрос с EDNS0 (RFC 1035/6891) для чистого RU-домена. Альтернатива при фильтрации QUIC и STUN."
            ),
            HelpItem(
                title = "Обновить ключи WARP",
                description = "Сбрасывает кэшированную регистрацию Cloudflare, чтобы следующий конфиг получил полностью новую пару ключей."
            )
        )
    )

    val warpKeys = HelpTopic(
        title = "Ключи WARP",
        subtitle = "Локальная генерация и кэш Cloudflare",
        items = listOf(
            HelpItem(
                title = "Локальная генерация на устройстве",
                description = "При прямом доступе к Cloudflare пара ключей X25519 создаётся на телефоне и регистрируется только публичный ключ — приватный ключ не покидает устройство. Если прямой API недоступен, срабатывает резерв через 5 зеркал (ключ формируется на сервере зеркала, что отмечается статусом «через зеркало»)."
            ),
            HelpItem(
                title = "Зачем кэшируются ключи",
                description = "Чтобы не создавать новое устройство в Cloudflare при каждой генерации — новые конфиги создаются почти мгновенно."
            ),
            HelpItem(
                title = "Кнопка «Обновить ключи WARP»",
                description = "Сбрасывает кэшированную регистрацию Cloudflare, чтобы следующий конфиг получил полностью новую пару ключей и новый внутренний адрес."
            )
        )
    )

    val settingsOverview = HelpTopic(
        title = "Настройки GLWARP",
        subtitle = "Параметры VPN-туннеля и интерфейса",
        items = listOf(
            HelpItem(
                title = "Вкладка «VPN»",
                description = "Настройки применяются ко всем новым конфигам: защита трафика AWG 3.1, профиль мусора, DNS, раздельное туннелирование, MTU, IPv6, Keepalive, собственный I1 и сервер."
            ),
            HelpItem(
                title = "Вкладка «Приложение»",
                description = "Проверка обновлений с GitHub, выбор темы оформления (системная, светлая, тёмная), динамические цвета Material You и сброс настроек конфига по умолчанию."
            )
        )
    )

    val settingsUpdates = HelpTopic(
        title = "Обновления GLWARP",
        subtitle = "Проверка новых версий в GitHub Releases",
        items = listOf(
            HelpItem(
                title = "Кнопка «Проверить обновления»",
                description = "Приложение обращается к публичному GitHub-репозиторию skywhyzer/GLWARP и сравнивает установленную версию с последним опубликованным релизом."
            ),
            HelpItem(
                title = "Если доступна новая версия",
                description = "Появится номер версии и список изменений. Кнопка «Скачать и установить» скачает APK с GitHub, проверит контрольную сумму, версию и подпись, затем откроет системный установщик. Понадобится разрешить установку неизвестных приложений для GLWARP. Кнопка «Открыть на GitHub» ведёт на страницу релиза."
            ),
            HelpItem(
                title = "Если релизов ещё нет",
                description = "Проверка использует теги репозитория как запасной вариант и сообщает, что опубликованных релизов пока нет."
            ),
            HelpItem(
                title = "Предупреждение Google Play Защиты",
                description = "При установке APK не из Google Play система может показать стандартное предупреждение о неизвестном источнике. Убедитесь, что скачиваете релиз из официального репозитория skywhyzer/GLWARP, и нажмите «Всё равно установить». Полностью отключить проверку Play Защиты со стороны приложения нельзя."
            )
        )
    )

    val settingsAwg3 = HelpTopic(
        title = "Защита трафика (AWG 3.1)",
        subtitle = "Обфускация транспортного потока и таймингов",
        items = listOf(
            HelpItem(
                title = "ContentPaddingAddition",
                description = "Добавляет случайный padding к каждому транспортному пакету до шифрования — размывает распределение размеров пакетов даже при подключении к стандартному Cloudflare WARP."
            ),
            HelpItem(
                title = "Плавающие тайминги и DisableCookies",
                description = "RekeyAfterTime, RekeyTimeout, RejectAfterTime, KeepaliveTimeout и MaxHandshakeAttempts задают случайные диапазоны вместо фиксированных интервалов WireGuard, а DisableCookies отключает cookie-ответы на активное зондирование."
            ),
            HelpItem(
                title = "Импорт полных профилей AWG 3.1",
                description = "Встроенное ядро поддерживает все параметры AWG 3.1, включая HeaderProtectionKey и RandomTrailers для ваших собственных серверов (для WARP они не включаются, чтобы не нарушать совместимость с Cloudflare)."
            )
        )
    )

    val settingsJunk = HelpTopic(
        title = "Профиль мусора (Jc / Jmin / Jmax)",
        subtitle = "Настройка обфускации первых пакетов",
        items = listOf(
            HelpItem(
                title = "Что делают эти числа",
                description = "Jc — сколько «мусорных» пакетов отправляется перед началом соединения; Jmin и Jmax — минимальный и максимальный размер каждого пакета. Это сбивает с толку DPI-фильтры."
            ),
            HelpItem(
                title = "Стандарт (6 / 10 / 50)",
                description = "Сбалансированный пресет по умолчанию — подходит большинству домашних и мобильных сетей."
            ),
            HelpItem(
                title = "Декабрь (16 / 40 / 70)",
                description = "Усиленный пресет с большим числом пакетов для провайдеров, которые режут базовые параметры."
            ),
            HelpItem(
                title = "Большой (120 / 25 / 1000)",
                description = "Максимальная плотность мусора. Пробуйте его, если стандартные пресеты не пробивают жёсткую блокировку."
            ),
            HelpItem(
                title = "МГТС/МТС (5 / 40 / 70)",
                description = "Специальный пресет, подобранный для стабильной работы на сетях МГТС и МТС."
            ),
            HelpItem(
                title = "Мин (3 / 1 / 3) и Свой",
                description = "«Мин» даёт минимальную задержку при старте, а «Свой» позволяет вручную задать Jc, Jmin и Jmax."
            )
        )
    )

    val settingsDns = HelpTopic(
        title = "Выбор DNS",
        subtitle = "Как разрешаются адреса сайтов",
        items = listOf(
            HelpItem(
                title = "Обычный DNS (1.1.1.1, 8.8.8.8)",
                description = "Быстрые публичные DNS от Cloudflare и Google. Работают стабильно в большинстве случаев."
            ),
            HelpItem(
                title = "Транзитный DNS (4.2.2.1)",
                description = "Полезен, если ваш провайдер блокирует или замедляет запросы к DNS Cloudflare (1.1.1.1)."
            ),
            HelpItem(
                title = "DNS с разблокировкой (malw.link, geohide.ru, bezmezhau, geodema)",
                description = "Пропускают отдельные сервисы через специальные прокси-DNS. Варианты с блокирующим режимом (malw.link, geohide.ru) автоматически отключают выбор отдельного сервера и сайтов."
            )
        )
    )

    val settingsSplitTunnel = HelpTopic(
        title = "Раздельное туннелирование",
        subtitle = "Какие приложения и адреса идут через VPN",
        items = listOf(
            HelpItem(
                title = "По приложениям (для любого конфига)",
                description = "Можно исключить выбранные приложения (например, банки, Госуслуги, маркетплейсы), чтобы они работали напрямую, или пустить через VPN только выбранные программы. Работает и для своих импортированных .conf."
            ),
            HelpItem(
                title = "Кнопка «Исключить РФ-приложения»",
                description = "Автоматически находит установленные российские сервисы (Сбер, Т-Банк, Альфа, ВТБ, Госуслуги, Ozon, Wildberries, Яндекс, VK и др.) и добавляет их в исключения. Telegram, WhatsApp, Discord и YouTube не исключаются."
            ),
            HelpItem(
                title = "Исключить LAN",
                description = "Пропускает домашнюю и офисную локальную сеть (роутер, принтеры, NAS, локальные серверы) и операторский CGNAT напрямую, в обход VPN. На Android 13+ сохраняется полноценный основной маршрут."
            ),
            HelpItem(
                title = "Выбор конкретных сервисов (по IP)",
                description = "Если отметить нужные сервисы (например, YouTube или Discord), в новых создаваемых конфигах через VPN пойдёт только их трафик."
            )
        )
    )

    val settingsAdvanced = HelpTopic(
        title = "Дополнительные настройки",
        subtitle = "Тонкая настройка соединения",
        items = listOf(
            HelpItem(
                title = "Свой Endpoint",
                description = "Адрес и порт сервера в формате IP:port (например, 162.159.192.1:2408). Оставьте пустым, чтобы приложение само выбирало из 54 портов WARP."
            ),
            HelpItem(
                title = "MTU",
                description = "Максимальный размер пакета: 1280 — самый стабильный для мобильных сетей, 1360 — баланс скорости и стабильности, 1420 — для чистых проводных сетей."
            ),
            HelpItem(
                title = "IPv6",
                description = "Включает маршрутизацию IPv6 внутри туннеля. По умолчанию выключен для стабильности в мобильных сетях РФ и снижения оверхеда на 20 байт; включайте только если нужен доступ к IPv6-ресурсам."
            ),
            HelpItem(
                title = "PersistentKeepalive",
                description = "Регулярно отправляет короткий сигнал, чтобы удерживать туннель живым через NAT и мобильную сеть (обычно 25 секунд)."
            ),
            HelpItem(
                title = "Собственный I1 (SNI)",
                description = "Маскирует стартовый пакет под обращение к выбранному домену. Для мобильной сети (LTE) обычно лучше подходят российские домены (dnevnik.ru, ozon.ru, yandex.ru), а также доступны Cloudflare-домены."
            ),
            HelpItem(
                title = "Подключение к WARP",
                description = "Приложение напрямую подключается к узлам Cloudflare WARP. При необходимости можно задать собственный адрес и порт в поле «Свой Endpoint»."
            )
        )
    )

    val configExport = HelpTopic(
        title = "Действия с конфигом",
        subtitle = "Подключение и экспорт в другие клиенты",
        items = listOf(
            HelpItem(
                title = "Подключить",
                description = "Запускает встроенный AmneziaWG VPN прямо в GLWARP с этим профилем."
            ),
            HelpItem(
                title = "Поделиться (.conf)",
                description = "Отправляет файл конфигурации в мессенджер, облако или другое VPN-приложение."
            ),
            HelpItem(
                title = "Сохранить в Загрузки",
                description = "Сохраняет файл .conf в папку Загрузки на телефоне для резервной копии или ручного импорта."
            ),
            HelpItem(
                title = "Копировать текст",
                description = "Копирует содержимое конфига в буфер обмена."
            ),
            HelpItem(
                title = "Скопировать wg://",
                description = "Копирует специальную ссылку wg:// — она нужна для быстрого импорта профиля в сторонние клиенты (например, WgTunnel)."
            )
        )
    )

    val diagnosticsOverview = HelpTopic(
        title = "Диагностика соединения",
        subtitle = "Как читать результаты проверки",
        items = listOf(
            HelpItem(
                title = "Сеть, DNS и зеркала WARP",
                description = "Показывает, есть ли интернет на телефоне, резолвятся ли домены и доступны ли серверы для выдачи новых ключей Cloudflare WARP."
            ),
            HelpItem(
                title = "Туннель, Handshake, Telegram и UDP-эндпоинт",
                description = "Нет Handshake — режется порт или мусор. Handshake есть, а Telegram недоступен — смените SNI."
            ),
            HelpItem(
                title = "Выходной IP и страна",
                description = "Запрашивает cloudflare.com/cdn-cgi/trace и показывает ваш реальный внешний IP, страну выхода, узел Cloudflare (colo) и статус WARP."
            ),
            HelpItem(
                title = "Режим белых списков (БС)",
                description = "Если сеть активна, но 1.1.1.1:443 и 8.8.8.8:443 недоступны, оператор, вероятно, включил режим белых списков (БС). В таком режиме обычный WARP/AWG не работает, пока оператор не снимет ограничения."
            )
        )
    )

    val importConfigHelp = HelpTopic(
        title = "Загрузка своего конфига",
        subtitle = "Импорт .conf или ссылки wg://",
        items = listOf(
            HelpItem(
                title = "Файл .conf (AmneziaWG 2.0 / 3.1 / WireGuard)",
                description = "Можно выбрать готовый файл .conf из памяти телефона или вставить его текст вручную. Поддерживаются как обычные WireGuard-конфиги, так и AmneziaWG 2.0 и 3.1 (включая ContentPaddingAddition, HeaderProtectionKey, RandomTrailers и тайминги)."
            ),
            HelpItem(
                title = "Ссылка wg://",
                description = "Поддерживается вставка ссылок формата wg://... из генераторов или других клиентов — приложение само преобразует её в .conf."
            ),
            HelpItem(
                title = "Раздельное туннелирование",
                description = "Исключения приложений из раздела «Настройки → Приложения для VPN» автоматически применяются даже к загруженным вручную конфигам."
            )
        )
    )

    val appSplitTunnelHelp = HelpTopic(
        title = "Приложения для VPN",
        subtitle = "Полноценное раздельное туннелирование",
        items = listOf(
            HelpItem(
                title = "Режим «Исключить выбранные»",
                description = "Весь телефон работает через VPN, а отмеченные приложения (например, российские банки, Госуслуги, такси и маркетплейсы) выходят напрямую без VPN."
            ),
            HelpItem(
                title = "Режим «Только выбранные»",
                description = "Через VPN работают только отмеченные приложения, а всё остальное идёт напрямую через сеть провайдера."
            ),
            HelpItem(
                title = "Кнопка «Исключить РФ-приложения»",
                description = "Автоматически отмечает найденные на телефоне российские приложения (ru.*, Сбер, Т-Банк, Альфа, ВТБ, Госуслуги, Ozon, WB, Яндекс, VK и др.), не трогая Telegram, WhatsApp, Discord и YouTube."
            )
        )
    )

    val settingsTunerOverview = HelpTopic(
        title = "Мастер подбора настроек",
        subtitle = "Умный поиск рабочей связки под вашу сеть",
        items = listOf(
            HelpItem(
                title = "Шаг 0 — проверка текущего профиля",
                description = "Мастер сначала проверяет уже выбранный профиль. Если он полностью работает, в быстром режиме замена не делается — при желании можно запустить глубокое сравнение, чтобы найти вариант быстрее."
            ),
            HelpItem(
                title = "Приоритет качества и прямого WARP",
                description = "Все основные стратегии стартуют с полным MTU 1280 и прямым Cloudflare WARP (включая подсети 8.x.x.x и режим без мусора Jc=0). LTE-релеи можно отключить переключателем, чтобы искать только прямой WARP."
            ),
            HelpItem(
                title = "Ветвление по симптомам и проверка Telegram",
                description = "Если нет Handshake — пробует живучий UDP-порт или другую маску. Если застревает поток 128 КБ — применяет микрофикс MTU 1160 + AWG 2.0. Для Telegram проверяются DC2, DC4, DC5 и HTTPS API."
            ),
            HelpItem(
                title = "Сравнение и память рецептов",
                description = "В глубоком режиме собирается до 4 рабочих вариантов с задержкой и скоростью, отсортированных по качеству. Найденный рецепт запоминается отдельно для Wi-Fi и каждого мобильного оператора."
            )
        )
    )

    val warpScannerOverview = HelpTopic(
        title = "Сканер WARP",
        subtitle = "Быстрый поиск живых IP:Port Cloudflare WARP",
        items = listOf(
            HelpItem(
                title = "Как работает сканирование",
                description = "Сканер параллельно отправляет реальные WireGuard Handshake-пакеты на десятки адресов и портов Cloudflare WARP через обычные UDP-сокеты без переподключения VPN и замеряет точный пинг (RTT) и потери пакетов."
            ),
            HelpItem(
                title = "AWG-маска для обхода DPI",
                description = "При включённом тумблере перед рукопожатием отправляются QUIC-пакет I1 и мусорные пакеты Jc из ваших настроек. Это позволяет находить эндпоинты, которые реально пробивают ТСПУ/DPI."
            ),
            HelpItem(
                title = "Применение к профилю и база сети",
                description = "Нажмите «Применить» на любом найденном адресе, чтобы подставить его в текущий WARP-профиль без перегенерации ключей. Кнопка «Сохранить топ в базу» добавит лучшие адреса в память текущей сети (Wi-Fi / мобильная)."
            ),
            HelpItem(
                title = "Важное ограничение",
                description = "Ответ на Handshake подтверждает доступность и низкую задержку сервера, но не проверяет ограничения трафика внутри туннеля (например, MTU или лимит 16 КБ). Если после смены адреса сайты всё равно не грузятся, запустите «Мастер подбора настроек»."
            )
        )
    )

    val allTopics: List<HelpTopic> = listOf(
        connectOverview,
        connectHandshake,
        settingsAwg3,
        settingsJunk,
        settingsSplitTunnel,
        appSplitTunnelHelp,
        importConfigHelp,
        diagnosticsOverview,
        warpScannerOverview
    )
}
