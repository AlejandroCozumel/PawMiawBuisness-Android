package com.pawmiaw.business.records

import com.pawmiaw.business.LocalizationManager
import com.pawmiaw.business.localized

// The Records module's own table first (iOS reads Records.strings by #fileID), then the shared one.
fun L(key: String): String = localized(key, "Records")
fun LF(key: String, vararg arguments: Any?): String = LocalizationManager.formatted(key, "Records", arguments)
fun LP(count: Int, one: String, other: String): String = LocalizationManager.format(L(if (count == 1) one else other), arrayOf(count))
