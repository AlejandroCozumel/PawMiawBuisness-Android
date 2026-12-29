package com.pawmiaw.business

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

internal enum class StartAction { client, invite, prices, stayPrices, booking, home }

internal object SetupSession {
    var generation = 0
    var linkPlan by mutableStateOf<String?>(null)
    var ready by mutableStateOf<Pair<String, OnboardSetupState>?>(null)
    var pending: Pair<String, StartAction>? = null
    /** Stays opens on its rooms and their prices, once. */
    var stayRooms = false
    fun reset() {
        generation++
        ready = null
        linkPlan = null
        pending = null
        stayRooms = false
    }
}

@Composable
internal fun ReadyPage(workspace: ProviderWorkspace, state: OnboardSetupState) {
    val scope = rememberCoroutineScope()
    /** Which of the ways in is opening. */
    var opening by remember { mutableStateOf<StartAction?>(null) }
    fun start(action: StartAction) {
        if (opening != null) return
        opening = action
        SetupSession.pending = workspace.clinicId to action
        scope.launch {
            try {
                if (Workspace.shared.current?.setupCompletedAt == null) {
                    Workspace.shared.load(showLoading = false)?.let {
                        SetupSession.pending = null
                        Toast.error(it)
                        return@launch
                    }
                }
                SetupSession.ready = null
                announceDataChanged()
            } finally {
                opening = null
            }
        }
    }
    val kinds = state.business?.enabledCategories.orEmpty()
    val third = when {
        // A hotel or a daycare and nothing else: its prices are its rooms', in Stays.
        kinds.isNotEmpty() && kinds.all { it in OnboardSetupModel.stayOnly } -> ReadyWay(StartAction.stayPrices, L("Set your stay prices"), "badge-dollar-sign", Hue.peach)
        state.offeredServices.any { (it.priceAmount ?: 0) <= 0 } -> ReadyWay(StartAction.prices, L("Set your prices"), "badge-dollar-sign", Hue.peach)
        else -> ReadyWay(StartAction.booking, L("Book a visit"), "calendar-plus", Hue.butter)
    }
    val ways = listOf(
        ReadyWay(StartAction.client, L("Add your first client"), "user-plus", Hue.sky),
        ReadyWay(StartAction.invite, L("Invite your team"), "users-round", Hue.lavender),
        third,
    )
    CompositionLocalProvider(LocalOnboarding provides true, LocalModalAsPage provides true, LocalDismiss provides { start(StartAction.home) }) {
        ProviderModal(
            LF("%@ is ready", state.business?.name ?: workspace.name), showsCancel = false, primaryTitle = L("Go to Home"),
            isWorking = opening == StartAction.home, primaryDisabled = opening != null, onPrimary = { start(StartAction.home) },
        ) {
            IconBadge(icon = "party-popper", accent = Theme.lime, size = 72.dp, iconSize = 32.dp, ink = IconBadge.Ink.strong, washPercent = 45.0)
            OnboardLine(L("Three things that help on day one:"))
            FilledGrid(minimum = 260.dp, stretch = true) {
                ways.forEach { way ->
                    key(way.action) {
                        Disabled(opening != null) { OnboardTile(way.title, way.icon, way.hue, isWorking = opening == way.action) { start(way.action) } }
                    }
                }
            }
        }
    }
}

private data class ReadyWay(val action: StartAction, val title: String, val icon: String, val hue: Hue)

/** A big way in: its mark, what it does and an arrow. */
@Composable
internal fun OnboardTile(title: String, icon: String, hue: Hue, detail: String? = null, isWorking: Boolean = false, action: () -> Unit) {
    val shape = RoundedCornerShape(Theme.boxRadius)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 80.dp)
            .background(Theme.surface, shape)
            .border(Theme.borderWidth, Theme.borderSoft, shape)
            .plainButton(onClick = action)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FormMark(icon, hue = hue, size = 48.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme.heading(18), color = Theme.inkStrong)
            if (detail != null) Text(detail, style = Theme.text(14), color = Theme.inkSoft)
        }
        if (isWorking) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Theme.inkSoft)
        else Glyph("chevron-right", 18.dp, tint = Theme.inkSoft)
    }
}

@Composable
internal fun ReadyDestination() {
    val nav = LocalNavigator.current
    var action by remember { mutableStateOf(SetupSession.pending?.takeIf { it.first == Workspace.shared.current?.clinicId }?.second) }
    LaunchedEffect(Unit) {
        SetupSession.pending = null
        when (action) {
            StartAction.booking -> nav.push(ProviderRoute.bookVisit(BookingPrefill()))
            StartAction.invite -> nav.push(ProviderRoute.section(ProviderSection.staff, invite = true))
            StartAction.stayPrices -> {
                SetupSession.stayRooms = true
                nav.push(ProviderRoute.section(ProviderSection.stays))
            }
            else -> Unit
        }
    }
    if (action == StartAction.client || action == StartAction.prices) {
        AppSheet(onDismissRequest = { action = null }) {
            if (action == StartAction.client) com.pawmiaw.business.clients.ClientsCreateSheet { nav.push(ProviderRoute.client(it.id)) }
            else com.pawmiaw.business.home.HomePricesSheet()
        }
    }
}

internal val LocalStartInvite = compositionLocalOf { false }
