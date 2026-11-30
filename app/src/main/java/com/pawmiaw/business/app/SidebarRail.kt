package com.pawmiaw.business

import android.view.KeyEvent
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

//
//  The tablet's sidebar, whole or as a rail of icons (iOS `SidebarRail` in AppShell.swift, web
//  `collapsible="icon"`): what the sidebar's parts read, the choice kept on this device, and the
//  rules with no screen in them. How it is drawn is in AppShell.kt.
//

/** iOS `SidebarRail`. */
class SidebarRail(
    /** Only the icons: names and groups' titles are left out, the numbers sit on their corners. */
    val collapsed: Boolean = false,
    /** Turns one into the other; null where the sidebar isn't docked (the phone's slides in whole). */
    val toggle: (() -> Unit)? = null,
)

/** iOS `@Environment(\.sidebarRail)`. */
val LocalSidebarRail = compositionLocalOf { SidebarRail() }

/** Whether this device keeps its docked sidebar folded (iOS `@AppStorage("pawmiaw.negocios.sidebar.collapsed")`). */
class SidebarChoice(stored: Boolean, private val keep: (Boolean) -> Unit) {
    var collapsed: Boolean by mutableStateOf(stored)
        private set

    fun toggle() {
        collapsed = !collapsed
        keep(collapsed)
    }

    companion object {
        private const val KEY = "pawmiaw.negocios.sidebar.collapsed"

        val shared: SidebarChoice by lazy {
            SidebarChoice(AppContext.defaults.getBoolean(KEY, false)) { AppContext.defaults.edit().putBoolean(KEY, it).apply() }
        }
    }
}

object SidebarRules {
    /** Ctrl+B and nothing else: with Alt it is AltGr, which types a letter on some keyboards. */
    fun isShortcut(keyCode: Int, ctrl: Boolean, shift: Boolean, alt: Boolean, meta: Boolean): Boolean =
        keyCode == KeyEvent.KEYCODE_B && ctrl && !shift && !alt && !meta

    /** A page's icon, for whoever can't see its name and number: "Agenda, 3". */
    fun spoken(title: String, count: Int): String = when {
        count <= 0 -> title
        count > 99 -> "$title, 99+"
        else -> "$title, $count"
    }
}
