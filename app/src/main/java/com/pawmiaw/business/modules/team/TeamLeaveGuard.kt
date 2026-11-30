package com.pawmiaw.business.team

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.pawmiaw.business.*

//
//  TeamLeaveGuard.kt (iOS TeamLeaveGuard.swift)
//
//  "¿Salir sin guardar?" (web: the blocker on routes/provider.settings.tsx
//  and provider.availability.tsx): while a page has changes that aren't
//  saved, its back button asks first, in the app's sheet, and the swipe back
//  waits. Every `TeamSaveSection` says by its title when it has unsaved
//  changes (`TeamUnsavedKey`, in TeamShared.kt), so a page knows which parts
//  would be lost.
//
//  iOS `.modifier(TeamLeaveGuard(dirty: …, message: …))` → call `TeamLeaveGuard(dirty = …, message = …)`
//  inside the page's `providerPage { }` content: the bar's back arrow and the system back
//  (the shell's `PageBackHandler`) ask while `dirty`.
//

data class TeamUnsavedChange(val message: String, val icon: String)

/**
 * What the open pages haven't saved, oldest first: one can be open on top of another. A page under
 * another stays composed (`NavStack`), so it leaves this list only when it is closed.
 */
class TeamUnsavedEdits {
    private val entries = LinkedHashMap<Any, TeamUnsavedChange>()

    /** Everything that would be lost, or null when nothing would. */
    val pending: TeamUnsavedChange?
        get() {
            val last = entries.values.lastOrNull() ?: return null
            return TeamUnsavedChange(message = entries.values.joinToString(" ") { it.message }, icon = last.icon)
        }

    fun report(editor: Any, change: TeamUnsavedChange?) {
        if (change == null) entries.remove(editor) else entries[editor] = change
    }

    fun clear() = entries.clear()
}

/** An action waiting for "Leave without saving?". */
class PendingTeamLeave(val change: TeamUnsavedChange, val action: () -> Unit)

/** iOS `@Environment(\.reportTeamUnsavedChange)`: a page tells the shell what it hasn't saved. */
val LocalReportTeamUnsavedChange = staticCompositionLocalOf<(Any, TeamUnsavedChange?) -> Unit> { { _, _ -> } }

/** iOS `@Environment(\.leaveTeamEditor)`: runs the action, asking first when it would lose unsaved changes. */
val LocalLeaveTeamEditor = staticCompositionLocalOf<(() -> Unit) -> Unit> { { action -> action() } }

/** While `dirty`, the back of a pushed page (or a sheet's root page) asks before leaving. */
@Composable
fun TeamLeaveGuard(
    dirty: Boolean,
    message: String,
    /** Availability asks with its clock (web `ProviderConfirmModal`, Clock3); Settings with the triangle. */
    systemImage: String? = null,
) {
    val dismiss = LocalDismiss.current
    // iOS `@Environment(\.isPresented)`: a page pushed on a stack, or shown in a sheet.
    val isPresented = LocalIsPushedPage.current || LocalAppSheet.current != null
    var asking by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val guarding = dirty && isPresented
    val report = LocalReportTeamUnsavedChange.current
    val editor = remember { Any() }
    val unsaved = if (dirty) TeamUnsavedChange(message, systemImage ?: "triangle-alert") else null

    DisposableEffect(unsaved) {
        report(editor, unsaved)
        onDispose { }
    }
    DisposableEffect(Unit) { onDispose { report(editor, null) } }

    // iOS hides the bar's back button and puts its own "‹ Back" that asks first.
    PageBackHandler(enabled = guarding) { asking = true }

    if (asking) {
        AppSheet(onDismissRequest = {
            asking = false
            if (leaving) {
                leaving = false
                report(editor, null)
                dismiss()
            }
        }) {
            ConfirmSheet(
                title = L("Leave without saving?"),
                message = message,
                confirmTitle = L("Leave without saving"),
                destructive = true,
                cancelTitle = L("Keep editing"),
                icon = systemImage ?: "triangle-alert",
            ) { _ ->
                leaving = true
            }
        }
    }
}
