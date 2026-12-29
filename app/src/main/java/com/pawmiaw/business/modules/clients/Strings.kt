package com.pawmiaw.business.clients

import com.pawmiaw.business.LocalizationManager
import com.pawmiaw.business.localized

//
//  The Clients module's words: its own table first (Clients.json), then the shared one.
//  A same-package function beats the root `L`, so inside the module `L("…")` is this one.
//

fun L(key: String): String = localized(key, "Clients")
fun LF(key: String, vararg arguments: Any?): String = LocalizationManager.formatted(key, "Clients", arguments)
fun LP(count: Int, one: String, other: String): String = LocalizationManager.format(L(if (count == 1) one else other), arrayOf(count))
