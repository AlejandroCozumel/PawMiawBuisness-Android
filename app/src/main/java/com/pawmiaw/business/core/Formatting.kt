package com.pawmiaw.business

import android.text.format.DateFormat
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

//
//  Money, dates and names, formatted the way the web's business side shows them (iOS
//  Formatting.swift). Amounts travel in cents; dates as ISO-8601 strings; a business's day
//  is read on its own clock (`Workspace.shared.timeZone`). Swift `Date` is `Instant` here,
//  `TimeZone` is `ZoneId`.
//

object PetWeight {
    /**
     * A weight typed by a person ("12.5", "12,5") to grams; null when it can't be read or isn't a real
     * weight. Read as a decimal: `toDoubleOrNull` takes "NaN" (rounding it crashes) and "12f".
     */
    fun grams(text: String, unitInGrams: Double = 1_000.0, maximumGrams: Int = Int.MAX_VALUE): Int? {
        val value = text.trim().replace(",", ".").toBigDecimalOrNull()?.toDouble() ?: return null
        val unrounded = value * unitInGrams
        if (!unrounded.isFinite() || unrounded > maximumGrams) return null
        return Math.round(unrounded).toInt().takeIf { it > 0 }
    }
}

object Money {
    fun symbol(currency: String? = null): String = when ((currency ?: Workspace.shared.currency).uppercase()) {
        "EUR" -> "€"
        "PEN" -> "S/"
        "GTQ" -> "Q"
        "CRC" -> "₡"
        else -> "$"
    }
    /** "$1,234.50 MXN" — the web's `formatMoney`. */
    fun format(cents: Int?, currency: String? = null): String {
        val value = (cents ?: 0) / 100.0
        val locale = if (LocalizationManager.currentLanguage == AppLanguage.spanish) Locale("es", "MX") else Locale.US
        val formatter = NumberFormat.getNumberInstance(locale).apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }
        val code = (currency ?: Workspace.shared.currency).uppercase()
        return symbol(code) + formatter.format(value) + " " + code
    }

    /** "$1,234.50" without the currency, for tight rows. */
    fun short(cents: Int?, currency: String? = null): String {
        val value = (cents ?: 0) / 100.0
        val formatter = NumberFormat.getNumberInstance(appLocale).apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }
        return symbol(currency) + formatter.format(value)
    }

    /** An amount typed by a person to cents; null when there is none or it can't be read. */
    fun parse(text: String): Int? = (read(text) as? Reading.Amount)?.cents

    sealed interface Reading {
        data object Empty : Reading
        data object Unreadable : Reading
        data class Amount(val cents: Int) : Reading
    }

    private const val currencyCode = "(?:MXN|USD|COP|EUR|ARS|CLP|PEN|GTQ|CRC)"
    private val currencyBefore = Regex("^(?:$currencyCode\\s*[$€£]?|(?:MX|US)?[$€£])\\s*", RegexOption.IGNORE_CASE)
    private val currencyAfter = Regex("\\s*(?:$currencyCode|[$€£])$", RegexOption.IGNORE_CASE)
    private val groupingSpace = Regex("(?<=[0-9])[ \u00a0\u202f'’](?=[0-9]{3}(?![0-9]))")

    /**
     * The web's one reader of typed amounts (`src/lib/money-input.ts`), same rules: a point is the
     * decimal mark, a comma before exactly three digits groups thousands ("1,500"), a lone comma
     * before one or two is the decimal mark, with both the last one is ("1.500,00"), and spaces,
     * apostrophes or several points group ("1.500.000"). What can't be read safely is refused,
     * never guessed: "45.000" is forty-five, or forty-five thousand. So is more than an `Int` holds.
     */
    fun read(text: String): Reading {
        var body = text.trim()
        if (body.isEmpty()) return Reading.Empty
        if (body.none { it in '0'..'9' } || Regex("^[^0-9.,]*[-−–]").containsMatchIn(body)) return Reading.Unreadable
        body = body.replaceFirst(currencyBefore, "").replaceFirst(currencyAfter, "").replace(groupingSpace, "")
        if (body.isEmpty() || !body.all { it in '0'..'9' || it == '.' || it == ',' }) return Reading.Unreadable

        fun grouped(value: String, mark: Char) = Regex("^[0-9]{1,3}(${Regex.escape(mark.toString())}[0-9]{3})+$").matches(value)
        val points = body.count { it == '.' }
        val commas = body.count { it == ',' }
        var whole = body
        var decimals = ""
        if (points > 0 && commas > 0) {
            val decimalMark = if (body.lastIndexOf('.') > body.lastIndexOf(',')) '.' else ','
            val groupMark = if (decimalMark == '.') ',' else '.'
            val parts = body.split(decimalMark)
            if (parts.size != 2 || !grouped(parts[0], groupMark)) return Reading.Unreadable
            whole = parts[0].filter { it != groupMark }
            decimals = parts[1]
        } else if (points + commas > 1) {
            val mark = if (commas > 0) ',' else '.'
            if (!grouped(body, mark)) return Reading.Unreadable
            whole = body.filter { it != mark }
        } else if (points + commas == 1) {
            val mark = if (commas > 0) ',' else '.'
            val (head, tail) = body.split(mark)
            if (mark == ',' && tail.length == 3 && Regex("^[1-9][0-9]{0,2}$").matches(head)) {
                whole = head + tail
            } else {
                whole = head
                decimals = tail
            }
        }
        if ((whole.isEmpty() && decimals.isEmpty()) || decimals.length > 2) return Reading.Unreadable
        // Cents are an `Int` here (iOS has 64 bits): a larger amount is refused, never wrapped into another one.
        val cents = (whole.ifEmpty { "0" } + decimals.padEnd(2, '0')).toIntOrNull() ?: return Reading.Unreadable
        return Reading.Amount(cents)
    }

    /**
     * What a money box shows once the cursor leaves it: the amount as it was understood ("1,500"
     * becomes "1,500.00"), so a misreading is seen before saving. Unreadable text stays as typed.
     */
    fun tidy(text: String): String = parse(text)?.let { short(it).drop(1) } ?: text

    /** The sentence under an amount that can't be read. */
    val unreadableMessage: String get() = L("This amount isn’t clear. Write it like 45000 or 45,000.00.")

    /** Cents as the text a money field starts with ("123.50"). */
    fun input(cents: Int?): String = if (cents == null) "" else String.format(Locale.US, "%.2f", cents / 100.0)
}

object DateText {
    /** An ISO timestamp, a "yyyy-MM-dd" day (noon on the business's clock) or epoch seconds/ms. */
    fun parse(value: String?): Instant? {
        if (value.isNullOrEmpty()) return null
        runCatching { return Instant.parse(value) }
        runCatching { return java.time.OffsetDateTime.parse(value).toInstant() }
        if (value.length == 10) runCatching {
            return LocalDate.parse(value).atTime(12, 0).atZone(Workspace.shared.timeZone).toInstant()
        }
        value.toDoubleOrNull()?.let { n -> return if (n > 1e12) Instant.ofEpochMilli(n.toLong()) else Instant.ofEpochSecond(n.toLong()) }
        // "2026-11-04 10:00:00" (SQLite)
        runCatching { return LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).toInstant(ZoneOffset.UTC) }
        return null
    }

    fun iso(date: Instant): String = DateTimeFormatter.ISO_INSTANT.format(date.truncatedTo(ChronoUnit.MILLIS))

    /** "2026-11-04" on the business's clock. */
    fun dayKey(date: Instant = Instant.now(), zone: ZoneId? = null): String =
        date.atZone(zone ?: Workspace.shared.timeZone).toLocalDate().toString()

    /** A localized format from a skeleton ("EEEdMMM"), as iOS `setLocalizedDateFormatFromTemplate`. */
    fun format(date: Instant, template: String, zone: ZoneId? = null): String {
        val pattern = DateFormat.getBestDateTimePattern(appLocale, template)
        return DateTimeFormatter.ofPattern(pattern, appLocale).withZone(zone ?: Workspace.shared.timeZone).format(date)
    }

    /** "10:30 a.m." */
    fun time(date: Instant?, zone: ZoneId? = null): String = date?.let { format(it, "jmm", zone) } ?: "—"
    fun time(iso: String?): String = time(parse(iso))

    /** "mié 4 nov" */
    fun day(date: Instant?, zone: ZoneId? = null): String = date?.let { format(it, "EEEdMMM", zone) } ?: "—"
    fun day(iso: String?): String = day(parse(iso))

    /** "miércoles 4 de noviembre" */
    fun longDay(date: Instant?, zone: ZoneId? = null): String = date?.let { format(it, "EEEEdMMMM", zone) } ?: "—"

    /** "4 nov 2026" */
    fun date(date: Instant?, zone: ZoneId? = null): String = date?.let { format(it, "dMMMyyyy", zone) } ?: "—"
    fun date(iso: String?): String = date(parse(iso))

    /** "mié 4 nov, 10:30 a.m." — or "Hoy, 10:30 a.m." / "Mañana, …". */
    fun dayTime(date: Instant?, zone: ZoneId? = null): String =
        if (date == null) "—" else "${relativeDay(date, zone)}, ${time(date, zone)}"
    fun dayTime(iso: String?): String = dayTime(parse(iso))

    /** "Hoy", "Mañana", "Ayer" or the short day. */
    fun relativeDay(date: Instant, zone: ZoneId? = null): String {
        val z = zone ?: Workspace.shared.timeZone
        val day = date.atZone(z).toLocalDate()
        val today = LocalDate.now(z)
        return when (day) {
            today -> L("Today")
            today.plusDays(1) -> L("Tomorrow")
            today.minusDays(1) -> L("Yesterday")
            else -> day(date, zone)
        }
    }

    /** The same inside a sentence: "tomorrow", "Dec 12" ("Next visit tomorrow"). */
    fun dayInText(date: Instant): String {
        val z = Workspace.shared.timeZone
        val day = date.atZone(z).toLocalDate()
        val today = LocalDate.now(z)
        if (day in today.minusDays(1)..today.plusDays(1)) return relativeDay(date).lowercase(appLocale)
        return format(date, if (day.year == today.year) "dMMM" else "dMMMyyyy")
    }

    /** "hace 5 min" / "in 2 h". */
    fun ago(date: Instant?): String {
        if (date == null) return "—"
        return android.text.format.DateUtils.getRelativeTimeSpanString(
            date.toEpochMilli(), System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS,
            android.text.format.DateUtils.FORMAT_ABBREV_RELATIVE,
        ).toString()
    }
    fun ago(iso: String?): String = ago(parse(iso))

    /** Today's date on the business's clock. */
    fun today(zone: ZoneId? = null): LocalDate = LocalDate.now(zone ?: Workspace.shared.timeZone)
}

object NameText {
    private val titles = setOf("dr", "dra", "mvz", "lic", "ing", "mr", "mrs", "ms", "prof", "profa")

    /** "Dra. Vera Campos" → "Vera Campos": a title is not part of anyone's initials. */
    private fun withoutTitle(name: String?): String {
        val words = (name ?: "").split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 2 || words[0].lowercase().filter { it.isLetter() } !in titles) return words.joinToString(" ")
        return words.drop(1).joinToString(" ")
    }

    /** "MG" from "María García". */
    fun initials(name: String?): String {
        val letters = withoutTitle(name).split(" ").filter { it.isNotEmpty() }.take(2).map { it.first().toString() }.joinToString("")
        return if (letters.isEmpty()) "?" else letters.uppercase()
    }

    /** The first two letters of a name ("Prueba Destino" → "PR"), as the web's client avatars draw them. */
    fun firstLetters(name: String?): String {
        val letters = withoutTitle(name).filter { it.isLetter() }.take(2)
        return if (letters.isEmpty()) "?" else letters.uppercase()
    }

    fun firstName(name: String?): String = (name ?: "").split(" ").firstOrNull { it.isNotEmpty() } ?: ""
}

/** null for an empty or blank string (Swift `nonEmpty`), trimmed otherwise. */
val String?.nonEmpty: String? get() = this?.trim()?.takeIf { it.isNotEmpty() }
