package com.pawmiaw.business

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

//
//  Choosing a country (iOS CountryPicker.swift): a field that shows the chosen one in the
//  app's language and opens a searchable list of every ISO country (accents and case ignored,
//  the two-letter code works too). Used by Home's "Confirma tu región y dinero" and Team's
//  Settings › Region and money. The list is a sheet of its own: Cancel, "Country", the search
//  bar, the countries in one card with a ✓ on the chosen one.
//

/** iOS `CountryPicker.name(_:)` and `CountryPicker.all`. */
object CountryPicker {
    /** A two-letter code in the app's language ("MX" → "México"). */
    fun name(code: String?): String? {
        val upper = code?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        val shown = Locale("", upper).getDisplayCountry(appLocale)
        return if (shown.isNullOrEmpty()) upper else shown
    }

    /** The countries PawMiaw knows the currency, tax and language of (backend `country-defaults.ts`). */
    val known = setOf("MX", "US", "CO", "AR", "CL", "PE", "ES", "GT", "CR", "CA")

    /** Every country, by name in the app's language. */
    val all: List<Pair<String, String>>
        get() {
            val collator = Collator.getInstance(appLocale)
            return Locale.getISOCountries()
                .filter { it.length == 2 && it.all(Char::isLetter) }
                .map { it to (name(it) ?: it) }
                .sortedWith { a, b -> collator.compare(a.second, b.second) }
        }

    /** Accents and case ignored (Swift `.folding(options: [.diacriticInsensitive, .caseInsensitive])`). */
    fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(appLocale)
}

/** The list (put it in an `AppSheet`): a tap picks the country and closes the sheet. */
@Composable
fun CountryPicker(selection: String, onPick: (String) -> Unit) {
    val dismiss = LocalDismiss.current
    val query = remember { mutableStateOf("") }
    val language = LocalizationManager.currentLanguage
    val countries = remember(language) { CountryPicker.all }
    val needle = CountryPicker.fold(query.value.trim())
    val shown = remember(countries, needle) {
        countries.filter { (code, name) -> needle.isEmpty() || CountryPicker.fold(name).contains(needle) || code.lowercase() == needle }
    }
    // Not searching, the ones PawMiaw knows come first.
    val rows = if (needle.isEmpty()) shown.partition { it.first in CountryPicker.known }.toList().flatten() else shown
    Column(Modifier.fillMaxWidth().sheetPresentation(setOf(PresentationDetent.large)).background(Theme.surface)) {
        DrawerHead(L("Country")) { dismiss() }
        SearchField(
            prompt = L("Search"),
            text = query,
            height = 52.dp,
            shape = SearchField.Shape.drawer,
            modifier = Modifier.padding(horizontal = ModalSide, vertical = 8.dp),
        )
        LazyColumn(Modifier.fillMaxWidth().weight(1f).navigationBarsPadding(), contentPadding = PaddingValues(start = ModalSide, end = ModalSide, bottom = 16.dp)) {
            if (rows.isEmpty()) item { EmptyState(systemImage = "globe", title = L("No country found."), accent = Theme.aqua) }
            itemsIndexed(rows, key = { _, country -> country.first }) { index, (code, name) ->
                Column(Modifier.fillMaxWidth()) {
                    if (index > 0) RowDivider()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .semantics { if (code == selection) selected = true }
                            .plainButton {
                                onPick(code)
                                dismiss()
                            },
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(PhoneText.flag(code), style = Theme.text(16))
                        Text(name, style = Theme.text(16, if (code == selection) FontWeight.Bold else FontWeight.Normal), color = Theme.inkStrong, modifier = Modifier.weight(1f))
                        if (code == selection) Glyph("check", 17.dp, tint = Theme.blue)
                    }
                }
            }
        }
    }
}


/** The country as a form field: its flag and name (or "Choose"), the tile's arrow, opening `CountryPicker`. */
@Composable
fun CountryField(
    label: String = L("Country"),
    code: String,
    key: String? = null,
    hint: String? = null,
    form: FormState? = null,
    /** The tile's mark (a Lucide name). */
    icon: String? = null,
    modifier: Modifier = Modifier,
    onPick: (String) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    FormField(label, key = key, hint = hint, form = form, icon = icon, picks = true, modifier = modifier) {
        OpensOnTileTap { picking = true }
        FieldChrome(invalid = key?.let { form?.error(it) } != null, modifier = Modifier.plainButton { picking = true }) {
            if (code.isNotEmpty()) {
                Text(PhoneText.flag(code))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                CountryPicker.name(code) ?: L("Choose"),
                color = if (code.isEmpty()) Theme.inkSoft else Theme.inkStrong,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            // Alone (no tile around it), the arrow is the box's own.
            if (!LocalFormTileActive.current) Glyph("chevron.up.chevron.down", 14.dp, tint = Theme.inkSoft)
        }
    }
    if (picking) {
        AppSheet(onDismissRequest = { picking = false }) {
            CountryPicker(selection = code) { picked ->
                if (key != null) form?.clear(key)
                onPick(picked)
            }
        }
    }
}
