package com.pawmiaw.business.places

import com.pawmiaw.business.LocalizationManager
import com.pawmiaw.business.localized

//
//  The Places module's words: its own table first (Places.json), then the shared one.
//  A same-package function beats the root `L`, so inside the module `L("…")` is this one.
//

fun L(key: String): String = localized(key, "Places")
fun LF(key: String, vararg arguments: Any?): String = LocalizationManager.formatted(key, "Places", arguments)
fun LP(count: Int, one: String, other: String): String = LocalizationManager.format(L(if (count == 1) one else other), arrayOf(count))
