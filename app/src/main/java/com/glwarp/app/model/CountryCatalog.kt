package com.glwarp.app.model

import java.util.Locale

/**
 * Single source of truth for human-readable country/city names and flag emoji.
 */
object CountryCatalog {

    private val COUNTRY_NAMES_RU = mapOf(
        "FI" to "Финляндия",
        "DE" to "Германия",
        "NL" to "Нидерланды",
        "PL" to "Польша",
        "SE" to "Швеция",
        "GB" to "Великобритания",
        "US" to "США",
        "FR" to "Франция",
        "EE" to "Эстония",
        "LV" to "Латвия",
        "LT" to "Литва",
        "NO" to "Норвегия",
        "CH" to "Швейцария",
        "AT" to "Австрия",
        "RO" to "Румыния",
        "CZ" to "Чехия",
        "DK" to "Дания",
        "BE" to "Бельгия",
        "HU" to "Венгрия",
        "BG" to "Болгария",
        "SK" to "Словакия",
        "IT" to "Италия",
        "ES" to "Испания",
        "CA" to "Канада",
        "MX" to "Мексика",
        "JP" to "Япония",
        "SG" to "Сингапур",
        "IN" to "Индия",
        "HK" to "Гонконг",
        "KR" to "Южная Корея",
        "AU" to "Австралия",
        "BR" to "Бразилия",
        "PT" to "Португалия",
        "TR" to "Турция",
        "KZ" to "Казахстан",
        "RU" to "Россия",
        "UA" to "Украина",
        "BY" to "Беларусь",
        "MD" to "Молдова",
        "GE" to "Грузия",
        "AM" to "Армения",
        "AZ" to "Азербайджан",
        "UZ" to "Узбекистан",
        "KG" to "Кыргызстан",
        "IL" to "Израиль",
        "AE" to "ОАЭ",
        "ZA" to "ЮАР",
        "EG" to "Египет",
        "AR" to "Аргентина",
        "CL" to "Чили",
        "CO" to "Колумбия",
        "PE" to "Перу",
        "VN" to "Вьетнам",
        "TH" to "Таиланд",
        "MY" to "Малайзия",
        "ID" to "Индонезия",
        "PH" to "Филиппины",
        "TW" to "Тайвань",
        "NZ" to "Новая Зеландия",
        "IE" to "Ирландия",
        "IS" to "Исландия",
        "LU" to "Люксембург",
        "MT" to "Мальта",
        "CY" to "Кипр",
        "GR" to "Греция",
        "RS" to "Сербия",
        "HR" to "Хорватия",
        "SI" to "Словения"
    )

    private val CITY_NAMES_RU = mapOf(
        "amsterdam" to "Амстердам",
        "frankfurt" to "Франкфурт",
        "berlin" to "Берлин",
        "london" to "Лондон",
        "manchester" to "Манчестер",
        "paris" to "Париж",
        "marseille" to "Марсель",
        "zurich" to "Цюрих",
        "vienna" to "Вена",
        "praha" to "Прага",
        "prague" to "Прага",
        "warsaw" to "Варшава",
        "stockholm" to "Стокгольм",
        "oslo" to "Осло",
        "copenhagen" to "Копенгаген",
        "helsinki" to "Хельсинки",
        "tallinn" to "Таллин",
        "riga" to "Рига",
        "vilnius" to "Вильнюс",
        "bucharest" to "Бухарест",
        "sofia" to "София",
        "budapest" to "Будапешт",
        "milan" to "Милан",
        "madrid" to "Мадрид",
        "barcelona" to "Барселона",
        "brussels" to "Брюссель",
        "dublin" to "Дублин",
        "lisbon" to "Лиссабон",
        "athens" to "Афины",
        "istanbul" to "Стамбул",
        "kyiv" to "Киев",
        "new york" to "Нью-Йорк",
        "ny" to "Нью-Йорк",
        "secaucus" to "Секокус",
        "miami" to "Майами",
        "los angeles" to "Лос-Анджелес",
        "seattle" to "Сиэтл",
        "chicago" to "Чикаго",
        "dallas" to "Даллас",
        "atlanta" to "Атланта",
        "denver" to "Денвер",
        "phoenix" to "Финикс",
        "boston" to "Бостон",
        "detroit" to "Детройт",
        "houston" to "Хьюстон",
        "washington" to "Вашингтон",
        "toronto" to "Торонто",
        "montreal" to "Монреаль",
        "vancouver" to "Ванкувер",
        "mexico city" to "Мехико",
        "sao paulo" to "Сан-Паулу",
        "são paulo" to "Сан-Паулу",
        "buenos aires" to "Буэнос-Айрес",
        "santiago" to "Сантьяго",
        "bogota" to "Богота",
        "lima" to "Лима",
        "tokyo" to "Токио",
        "osaka" to "Осака",
        "singapore" to "Сингапур",
        "mumbai" to "Мумбаи",
        "delhi" to "Дели",
        "hong kong" to "Гонконг",
        "seoul" to "Сеул",
        "sydney" to "Сидней",
        "melbourne" to "Мельбурн",
        "auckland" to "Окленд",
        "johannesburg" to "Йоханнесбург",
        "cairo" to "Каир",
        "tel aviv" to "Тель-Авив",
        "dubai" to "Дубай",
        "almaty" to "Алматы",
        "astana" to "Астана"
    )

    fun normalizeCode(code: String?): String? {
        val upper = code?.trim()?.uppercase(Locale.US).orEmpty()
        if (upper.length != 2 || upper.any { it !in 'A'..'Z' }) return null
        if (upper == "XX" || upper == "T1") return null
        return upper
    }

    fun flagEmoji(code: String?): String {
        val upper = normalizeCode(code) ?: return ""
        val firstCp = 0x1F1E6 + (upper[0] - 'A')
        val secondCp = 0x1F1E6 + (upper[1] - 'A')
        return String(Character.toChars(firstCp)) + String(Character.toChars(secondCp))
    }

    fun countryNameRu(code: String?): String? {
        val upper = normalizeCode(code) ?: return null
        return COUNTRY_NAMES_RU[upper]
    }

    fun cityNameRu(city: String?): String? {
        val clean = city?.trim()?.replace('_', ' ')?.takeIf { it.isNotBlank() } ?: return null
        return CITY_NAMES_RU[clean.lowercase(Locale.getDefault())] ?: clean
    }

    /**
     * Returns e.g. `🇳🇱 Нидерланды · Амстердам`, `🇳🇱 Нидерланды`, or an empty string
     * when no meaningful country/city is known.
     */
    fun locationTitle(countryCode: String?, city: String? = null): String {
        val upper = normalizeCode(countryCode)
        val name = upper?.let { COUNTRY_NAMES_RU[it] }
        val flag = flagEmoji(upper)
        val countryPart = when {
            name != null && flag.isNotEmpty() -> "$flag $name"
            name != null -> name
            upper != null -> if (flag.isNotEmpty()) "$flag $upper" else upper
            else -> ""
        }
        val cityRu = cityNameRu(city)
        return listOf(countryPart, cityRu.orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" · ")
    }

    internal fun findCountryCodeInText(text: String): String? {
        if (text.isBlank()) return null
        val lower = text.lowercase(Locale.getDefault())
        return COUNTRY_NAMES_RU.entries
            .sortedByDescending { it.value.length }
            .firstOrNull { (_, name) -> lower.contains(name.lowercase(Locale.getDefault())) }
            ?.key
    }
}
