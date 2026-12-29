package com.pawmiaw.business

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

//
//  One field for every photo a form takes (iOS PhotoField.swift): a pet, a person, a logo, a
//  place, a report, drawn as the form kit's `FormPhoto` (FormPhoto.kt): the avatar with its
//  camera badge (round for faces, rounded square otherwise), the words to add or change it
//  beside it, × to take a new pick back out, and "Removed when you save. Undo" when the saved
//  one may go.
//

/** `PhotoField.Shape`. */
object PhotoField {
    enum class Shape { circle, rounded }
}

/**
 * - `currentURL`: the saved photo's URL, if any.
 * - `allowsRemove`: whether the saved photo can be removed from here.
 * - `removeSavedTitle`: the words that remove the SAVED photo, when they should read
 *   differently from removing a new pick ("Use the business’s logo").
 * - `cut`: how much of the photo is kept: a circle for a face, all of it unless told.
 * - `placeholder`: what shows until there is a photo (a person's initials, a pet's species).
 */
@Composable
fun PhotoField(
    label: String,
    hint: String? = null,
    currentURL: String? = null,
    draft: MutableState<PhotoDraft>,
    shape: PhotoField.Shape = PhotoField.Shape.rounded,
    optional: Boolean = true,
    allowsRemove: Boolean = true,
    addTitle: String = L("Add a photo"),
    changeTitle: String = L("Change photo"),
    removeTitle: String = L("Remove"),
    removeSavedTitle: String? = null,
    removedNote: String = L("Removed when you save."),
    key: String? = null,
    form: FormState? = null,
    placeholder: FormPhoto.Placeholder = FormPhoto.Placeholder.image,
    cut: PhotoCut? = null,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableIntStateOf(0) }
    val hasImage = draft.value.preview != null || (currentURL.nonEmpty != null && !draft.value.removed)
    FormField(label = label, key = key, hint = hint, form = form, optional = optional, modifier = modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            FormPhoto(
                label = label, currentURL = currentURL, draft = draft, placeholder = placeholder,
                shape = if (shape == PhotoField.Shape.circle) FormPhoto.Shape.circle else FormPhoto.Shape.rounded,
                size = if (shape == PhotoField.Shape.circle) 72.dp else 88.dp,
                allowsRemove = allowsRemove, removeSavedTitle = removeSavedTitle,
                removedNote = removedNote, openRequest = open, cut = cut,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                if (hasImage) changeTitle else addTitle,
                style = Theme.text(14, FontWeight.Bold),
                color = Theme.blueText,
                modifier = Modifier.plainButton { open += 1 },
            )
            Spacer(Modifier.weight(1f))
        }
    }
}
