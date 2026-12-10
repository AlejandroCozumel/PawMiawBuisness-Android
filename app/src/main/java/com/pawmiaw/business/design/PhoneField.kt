package com.pawmiaw.business

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

//
//  A phone number with its country (iOS PhoneField.swift; web components/ui/phone-input.tsx,
//  laid out as form-kit.css's phone tile): the country is the tile's tinted left part (its flag
//  and "+52", a tap opens a searchable list of dialing codes), the name and the number beside
//  it, on the phone pad.
//
//  The value is E.164 ("+525512345678") or "" — the one shape the server stores and every
//  screen can format. An older free-text number is read in and shown as its number, and written
//  in that shape once it is edited; a whole number pasted or autofilled ("+54 9 11 1234-5678")
//  is adopted with its own country.
//

/** Dialing codes and the reading of stored numbers. */
object PhoneText {
    /** ISO country → its calling code (ITU E.164), without the "+". */
    val callingCodes: Map<String, String> by lazy {
        val table = "AD376 AE971 AF93 AG1 AI1 AL355 AM374 AO244 AR54 AS1 AT43 AU61 AW297 AX358 AZ994 BA387 BB1 BD880 BE32 BF226 BG359 BH973 " +
            "BI257 BJ229 BL590 BM1 BN673 BO591 BQ599 BR55 BS1 BT975 BW267 BY375 BZ501 CA1 CC61 CD243 CF236 CG242 CH41 CI225 CK682 " +
            "CL56 CM237 CN86 CO57 CR506 CU53 CV238 CW599 CX61 CY357 CZ420 DE49 DJ253 DK45 DM1 DO1 DZ213 EC593 EE372 EG20 EH212 ER291 " +
            "ES34 ET251 FI358 FJ679 FK500 FM691 FO298 FR33 GA241 GB44 GD1 GE995 GF594 GG44 GH233 GI350 GL299 GM220 GN224 GP590 GQ240 " +
            "GR30 GT502 GU1 GW245 GY592 HK852 HN504 HR385 HT509 HU36 ID62 IE353 IL972 IM44 IN91 IO246 IQ964 IR98 IS354 IT39 JE44 " +
            "JM1 JO962 JP81 KE254 KG996 KH855 KI686 KM269 KN1 KP850 KR82 KW965 KY1 KZ7 LA856 LB961 LC1 LI423 LK94 LR231 LS266 LT370 " +
            "LU352 LV371 LY218 MA212 MC377 MD373 ME382 MF590 MG261 MH692 MK389 ML223 MM95 MN976 MO853 MP1 MQ596 MR222 MS1 MT356 " +
            "MU230 MV960 MW265 MX52 MY60 MZ258 NA264 NC687 NE227 NF672 NG234 NI505 NL31 NO47 NP977 NR674 NU683 NZ64 OM968 PA507 " +
            "PE51 PF689 PG675 PH63 PK92 PL48 PM508 PR1 PS970 PT351 PW680 PY595 QA974 RE262 RO40 RS381 RU7 RW250 SA966 SB677 SC248 " +
            "SD249 SE46 SG65 SH290 SI386 SJ47 SK421 SL232 SM378 SN221 SO252 SR597 SS211 ST239 SV503 SX1 SY963 SZ268 TC1 TD235 TG228 " +
            "TH66 TJ992 TK690 TL670 TM993 TN216 TO676 TR90 TT1 TV688 TW886 TZ255 UA380 UG256 US1 UY598 UZ998 VA39 VC1 VE58 VG1 VI1 " +
            "VN84 VU678 WF681 WS685 XK383 YE967 YT262 ZA27 ZM260 ZW263"
        table.split(" ").filter { it.length > 2 }.associate { it.take(2) to it.drop(2) }
    }

    /** Where a code is shared, the country a bare "+1"/"+7"/"+44" opens on. */
    private val primary = mapOf(
        "1" to "US", "7" to "RU", "44" to "GB", "47" to "NO", "61" to "AU", "212" to "MA", "262" to "RE", "290" to "SH",
        "358" to "FI", "39" to "IT", "590" to "GP", "599" to "CW",
    )

    /** The country to start on: the business's, else the app's language (Spanish → Mexico, English → US). */
    val defaultCountry: String
        get() {
            val country = Workspace.shared.current?.country?.uppercase()
            if (country != null && callingCodes[country] != null) return country
            return if (LocalizationManager.currentLanguage == AppLanguage.english) "US" else "MX"
        }

    fun code(country: String): String = callingCodes[country.uppercase()] ?: ""

    /** 🇲🇽 from "MX". */
    fun flag(country: String): String = buildString {
        for (letter in country.uppercase()) if (letter in 'A'..'Z') appendCodePoint(127_397 + letter.code)
    }

    /**
     * The country and national digits of an E.164 number ("+525512345678" → MX, "5512345678"),
     * reading its longest known code; `preferring` wins where a code is shared.
     */
    fun split(e164: String, preferring: String? = null): Pair<String, String>? {
        if (!e164.startsWith("+")) return null
        val digits = e164.filter(Char::isDigit)
        for (length in minOf(3, digits.length) downTo 1) {
            val code = digits.take(length)
            val countries = callingCodes.filter { it.value == code }.keys
            if (countries.isEmpty()) continue
            val country = preferring?.takeIf { it in countries } ?: primary[code] ?: countries.sorted().first()
            return country to digits.drop(length)
        }
        return null
    }

    /**
     * Whatever is stored ("+52 55 1234 5678", "55 1234 5678", "0052…", "52 55…") as E.164 under
     * `country`; null when there are no digits to read.
     */
    fun e164(value: String?, country: String): String? {
        val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val digits = raw.filter(Char::isDigit)
        if (digits.length < 4) return null
        if (raw.startsWith("+")) return "+$digits"
        if (digits.startsWith("00")) return "+" + digits.drop(2)
        val code = code(country)
        // "52 55 1234 5678" under Mexico: the code was already there, without its "+".
        if (code.isNotEmpty() && digits.startsWith(code) && digits.length > 10) return "+$digits"
        return "+$code$digits"
    }

    /** A number to read: "+52 55 1234 5678", "+1 (555) 123-4567"; text that isn't one stays as it is. */
    fun display(value: String): String {
        val e164 = e164(value, defaultCountry) ?: return value
        val (country, national) = split(e164) ?: return value
        return "+${code(country)} ${grouped(national, country)}"
    }

    /** The national digits in readable groups. */
    fun grouped(digits: String, country: String): String {
        fun groups(sizes: List<Int>): String {
            val out = mutableListOf<String>()
            var at = 0
            for (size in sizes) {
                if (at >= digits.length) break
                out.add(digits.substring(at, minOf(digits.length, at + size)))
                at += size
            }
            if (at < digits.length) out.add(digits.substring(at))
            return out.joinToString(" ")
        }
        return when {
            code(country) == "1" && digits.length == 10 -> "(${digits.substring(0, 3)}) ${digits.substring(3, 6)}-${digits.substring(6)}"
            digits.length == 10 -> groups(listOf(2, 4, 4))
            digits.length == 9 -> groups(listOf(3, 3, 3))
            digits.length == 8 -> groups(listOf(4, 4))
            else -> groups(listOf(3, 3, 4))
        }
    }

    /** True for "" (no phone) or a number with a country and enough digits to dial (7–15). */
    fun isValidOptional(value: String?): Boolean {
        val text = value.nonEmpty ?: return true
        if (!text.startsWith("+")) return false
        val (country, national) = split(text) ?: return false
        return (national.length + code(country).length) in 7..15 && national.length >= 4
    }
}

/**
 * A phone number with its country as one tile (web `PhoneInput` in a `FormField`): the flag and
 * "+52" on the tinted left part, the name and the number beside it. `phone` is E.164 or "".
 * `defaultCountry`: the country to start on when there is no number yet (the business's otherwise).
 */
@Composable
fun PhoneField(
    label: String,
    phone: MutableState<String>,
    key: String? = null,
    form: FormState? = null,
    hint: String? = null,
    optional: Boolean = false,
    required: Boolean = false,
    prompt: String? = null,
    defaultCountry: String? = null,
    modifier: Modifier = Modifier,
) {
    var country by remember { mutableStateOf("") }
    var national by remember { mutableStateOf("") }
    var choosing by remember { mutableStateOf(false) }
    // What this field last sent up: anything else arriving came from outside (a saved client loading).
    var emitted by remember { mutableStateOf<String?>(null) }
    var typing by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }

    val error = key?.let { form?.error(it) }
    val hue = LocalFormHue.current ?: Hue.sky
    val shape = RoundedCornerShape(Theme.boxRadius)
    val startCountry = defaultCountry?.uppercase() ?: PhoneText.defaultCountry
    // Saved text that isn't a number: it says so under the tile.
    val unreadable = phone.value.isNotEmpty() && PhoneText.e164(phone.value, startCountry) == null
    val shownCountry = country.ifEmpty { startCountry }

    fun set(value: String) {
        emitted = value
        if (value != phone.value) phone.value = value
        if (key != null) form?.clear(key)
    }

    fun emit() {
        set(if (national.isEmpty()) "" else "+${PhoneText.code(country)}$national")
    }

    // The value from outside: its own country when it has one, else the field's.
    fun read() {
        val start = country.ifEmpty { startCountry }
        val parts = PhoneText.e164(phone.value, start)?.let { PhoneText.split(it, preferring = start) }
        if (parts != null) {
            country = parts.first
            national = parts.second
            // Older text ("+52 55 1234 5678") shows as its number and is sent as E.164 once edited;
            // left alone it stays as saved, so an untouched form isn't a change.
        } else {
            if (country.isEmpty()) country = start
            if (phone.value.isEmpty()) national = ""
        }
    }

    LaunchedEffect(phone.value) { if (phone.value != emitted) read() }

    // The number as typed (digits), in readable groups once the field is left.
    val numberText = stateOf(
        { if (typing) national else PhoneText.grouped(national, country) },
        { typed: String ->
            // A whole number (autofill, paste): taken with its own country.
            val trimmed = typed.trim()
            val whole = if (trimmed.startsWith("+") || trimmed.filter(Char::isDigit).startsWith("00")) {
                PhoneText.e164(trimmed, country)?.let { PhoneText.split(it, preferring = country) }
            } else null
            if (whole != null) {
                country = whole.first
                national = whole.second
            } else {
                national = typed.filter(Char::isDigit).take(15 - PhoneText.code(country).length)
            }
            emit()
        },
    )

    val motion = tween<Color>(160, easing = EaseOut)
    val edge by animateColorAsState(if (error != null) Theme.coral else if (typing) Theme.mango else Theme.borderSoft, motion, label = "edge")
    val ringShown by animateFloatAsState(if (typing || error != null) 1f else 0f, tween(160, easing = EaseOut), label = "ring")
    val ring = if (error != null) Theme.coral.copy(alpha = 0.2f) else Theme.mango.copy(alpha = 0.5f)

    Column(modifier.formScrollTarget(key ?: label, form), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .outerRing(ring, ringShown, Theme.boxRadius)
                .background(Theme.inputFill, shape)
                .clip(shape)
                .border(Theme.borderWidth, edge, shape),
        ) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 64.dp)) {
                val countryWords = "${CountryPicker.name(shownCountry) ?: shownCountry} +${PhoneText.code(shownCountry)}"
                Row(
                    Modifier
                        .width(116.dp)
                        .fillMaxHeight()
                        .background(Theme.wash(hue.color, 22.0))
                        .plainButton(label = L("Phone country")) { choosing = true }
                        .semantics { stateDescription = countryWords },
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(PhoneText.flag(shownCountry), style = Theme.text(20))
                    Text("+${PhoneText.code(shownCountry)}", style = Theme.text(14, FontWeight.SemiBold).monospacedDigit(), color = Theme.inkStrong)
                    Glyph("chevron-down", 13.dp, tint = Theme.inkStrong, modifier = Modifier.graphicsLayer { alpha = 0.6f })
                }
                Box(Modifier.width(Theme.borderWidth).fillMaxHeight().background(Theme.borderSoft))
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pointerInput(Unit) { detectTapGestures { runCatching { requester.requestFocus() } } }
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                ) {
                    val soft = Theme.inkSoft
                    val coral = Theme.coral
                    val optionalWord = L("optional")
                    Text(
                        buildAnnotatedString {
                            withStyle(Theme.text(12, FontWeight.SemiBold).toSpanStyle().copy(color = soft)) { append(label) }
                            if (required) withStyle(Theme.text(12, FontWeight.Bold).toSpanStyle().copy(color = coral)) { append(" *") }
                            if (optional) withStyle(Theme.text(12).toSpanStyle().copy(color = soft)) { append(" · $optionalWord") }
                        },
                        style = Theme.text(12),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    PlainTextField(
                        numberText,
                        prompt ?: "",
                        Modifier
                            .fillMaxWidth()
                            .onFocusChanged { typing = it.isFocused }
                            .semantics { contentDescription = label },
                        keyboard = KeyboardType.Phone,
                        capitalization = KeyboardCapitalization.None,
                        autocorrect = false,
                        style = Theme.text(15, FontWeight.Bold).copy(color = Theme.inkStrong),
                        focusRequester = requester,
                    )
                }
            }
            if (unreadable) {
                StitchedDivider()
                FlowLayout(spacing = 4.dp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(LF("Saved as “%@”: type it again with its country, or", phone.value), style = Theme.text(12), color = Theme.inkSoft)
                    Text(L("remove it"), style = Theme.text(12, FontWeight.Bold), color = Theme.blueText, modifier = Modifier.plainButton { set("") })
                }
            }
        }
        if (error != null) Text(error, style = Theme.text(12, FontWeight.Medium), color = Theme.coral)
        hint.nonEmpty?.let { Text(it, style = Theme.text(12), color = Theme.inkSoft) }
    }
    if (choosing) {
        AppSheet(onDismissRequest = { choosing = false }) {
            PhoneCountryPicker(selection = country) { picked ->
                country = picked
                emit()
            }
        }
    }
}

/** The dialing codes, searchable by country, "+52" or "MX" (accents and case ignored). Put it in an `AppSheet`. */
@Composable
fun PhoneCountryPicker(selection: String, onPick: (String) -> Unit) {
    val dismiss = LocalDismiss.current
    val query = remember { mutableStateOf("") }
    val language = LocalizationManager.currentLanguage
    val all = remember(language) { CountryPicker.all.filter { PhoneText.callingCodes[it.first] != null } }
    val needle = CountryPicker.fold(query.value.trim())
    val digits = needle.filter(Char::isDigit)
    val shown = all.filter { (code, name) ->
        needle.isEmpty() || CountryPicker.fold(name).contains(needle) || code.lowercase() == needle ||
            (digits.isNotEmpty() && PhoneText.code(code).startsWith(digits))
    }
    val first = if (needle.isEmpty()) shown.filter { it.first in PhoneCountryPickerKnown } else emptyList()
    val rest = if (needle.isEmpty()) shown.filter { it.first !in PhoneCountryPickerKnown } else shown
    Column(Modifier.fillMaxWidth().sheetPresentation(setOf(PresentationDetent.large)).background(Theme.canvas)) {
        // The navigation bar: Cancel, the title inline.
        Box(Modifier.fillMaxWidth().padding(top = 18.dp).heightIn(min = 44.dp).padding(horizontal = 16.dp)) {
            Text(L("Cancel"), style = Theme.text(17), color = Theme.blue, modifier = Modifier.align(Alignment.CenterStart).plainButton { dismiss() })
            Text(
                L("Phone country"),
                style = Theme.text(17, FontWeight.SemiBold),
                color = Theme.inkStrong,
                modifier = Modifier.align(Alignment.Center).semantics { heading() },
            )
        }
        // `.searchable`: the search bar under the title.
        Row(
            Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .fillMaxWidth()
                .height(36.dp)
                .background(PhoneSearchFill.resolve(), RoundedCornerShape(10.dp))
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph("search", 16.dp, tint = Theme.inkSoft)
            Spacer(Modifier.width(6.dp))
            PlainTextField(
                query,
                L("Search country or code"),
                Modifier.weight(1f),
                capitalization = KeyboardCapitalization.None,
                autocorrect = false,
                style = Theme.text(16).copy(color = Theme.inkStrong),
                imeAction = ImeAction.Search,
            )
            if (query.value.isNotEmpty()) {
                Glyph("circle-x", 16.dp, tint = Theme.inkSoft, modifier = Modifier.plainButton(label = L("Clear")) { query.value = "" })
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)) {
            if (shown.isEmpty()) {
                item { Text(L("No country found."), style = Theme.text(16), color = Theme.inkSoft, modifier = Modifier.padding(vertical = 12.dp)) }
            }
            listOf(first, rest).filter { it.isNotEmpty() }.forEachIndexed { section, countries ->
                if (section > 0) item { Spacer(Modifier.height(20.dp)) }
                itemsIndexed(countries, key = { _, country -> "$section-${country.first}" }) { index, (code, name) ->
                    val radius = Theme.boxRadius
                    val rowShape = RoundedCornerShape(
                        topStart = if (index == 0) radius else 0.dp,
                        topEnd = if (index == 0) radius else 0.dp,
                        bottomStart = if (index == countries.lastIndex) radius else 0.dp,
                        bottomEnd = if (index == countries.lastIndex) radius else 0.dp,
                    )
                    Column(Modifier.fillMaxWidth().background(Theme.surface, rowShape)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .semantics { if (code == selection) selected = true }
                                .plainButton {
                                    onPick(code)
                                    dismiss()
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(PhoneText.flag(code), style = Theme.text(16))
                            Text(name, style = Theme.text(16), color = Theme.inkStrong, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("+${PhoneText.code(code)}", style = Theme.text(13).monospacedDigit(), color = Theme.inkSoft)
                            if (code == selection) Glyph("check", 16.dp, tint = Theme.blue)
                        }
                        if (index != countries.lastIndex) {
                            Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(1.dp).background(Theme.borderSoft))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

private val PhoneCountryPickerKnown = setOf("MX", "US", "CO", "AR", "CL", "PE", "ES", "GT", "CR", "CA")

/** The search bar's grey (iOS `tertiarySystemFill`). */
private val PhoneSearchFill = SchemeColor(Color(118, 118, 128).copy(alpha = 0.12f), Color(118, 118, 128).copy(alpha = 0.24f))
