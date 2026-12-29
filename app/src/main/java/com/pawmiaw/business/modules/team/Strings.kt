package com.pawmiaw.business.team

import com.pawmiaw.business.LocalizationManager
import com.pawmiaw.business.localized

// The Team module's own table first (iOS reads Team.strings by #fileID), then the shared one.
fun L(key: String): String = localized(key, "Team")
fun LF(key: String, vararg arguments: Any?): String = LocalizationManager.formatted(key, "Team", arguments)
fun LP(count: Int, one: String, other: String): String = LocalizationManager.format(L(if (count == 1) one else other), arrayOf(count))
