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

/**
 * After setup's last save (iOS SetupReady.swift): "Veterinaria Sol is ready!" and the one choice
 * left, try Business for the free days or stay on Free. With nothing to choose (a plan already
 * paid, free days used and no store, someone who doesn't manage the plan) it is a few things that
 * help on day one, each opening the workspace right at that place.
 */
@Composable
internal fun ReadyPage(workspace: ProviderWorkspace, state: OnboardSetupState) {
    val scope = rememberCoroutineScope()
    val name = state.business?.name ?: workspace.name
    val manages = PlanAccess.managesPlan(workspace)
    val onFree = PlanAccess.of(workspace).phase == "free"
    /** Which of the ways in is opening. */
    var opening by remember { mutableStateOf<StartAction?>(null) }
    var offer by remember { mutableStateOf<PlanOffer?>(null) }
    /** The offer was asked for (read or not): what the page is about is known. */
    var asked by remember { mutableStateOf(!manages) }
    var tries by remember { mutableStateOf(true) }
    var starting by remember { mutableStateOf(false) }
    var showsPlans by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<PlanDone?>(null) }
    LaunchedEffect(Unit) {
        if (manages) offer = PlanOffer.readOrNull()
        asked = true
    }

    fun start(action: StartAction) {
        if (opening != null) return
        opening = action
        SetupSession.pending = workspace.clinicId to action
        scope.launch {
            try {
                // The plan or the setup changed: read before the workspace opens.
                Workspace.shared.load(showLoading = false)?.let {
                    SetupSession.pending = null
                    Toast.error(it)
                    return@launch
                }
                SetupSession.linkPlan = null
                SetupSession.ready = null
                announceDataChanged()
            } finally {
                opening = null
            }
        }
    }

    CompositionLocalProvider(LocalOnboarding provides true, LocalModalAsPage provides true) {
        val finished = done
        val known = offer
        val trial = known?.freeDays
        when {
            finished != null -> PlanDonePage(
                finished, doneTitle = L("Go to Home"), isWorking = opening == StartAction.home,
                linkTitle = L("Invite your team"), onLink = { start(StartAction.invite) },
            ) { start(StartAction.home) }
            !asked -> LoadingState(modifier = Modifier.fillMaxSize().background(Theme.surface))
            // The owner of a business on Free with something to try or to buy; anyone else goes straight to work.
            manages && onFree && known != null && (trial != null || known.payments.playStore != null) -> {
                // A link may have named a plan (`?plan=clinic`); else Business.
                val plan = PlanCatalog.plans.firstOrNull { it.key == SetupSession.linkPlan } ?: PlanCatalog.plans.first { it.key == PlanCatalog.featuredKey }
                PlanHeroPage(
                    art = PlanArt.crew, title = LF("%@ is ready!", name), message = L("How do you want to start?"),
                    primaryTitle = if (!tries) L("Start on Free") else if (trial != null) LF("Start %d days free", trial.days) else L("See the plans"),
                    isWorking = starting || opening == StartAction.home,
                    linkTitle = L("See all plans"), onLink = { showsPlans = true },
                    onPrimary = {
                        when {
                            !tries -> start(StartAction.home)
                            trial == null -> showsPlans = true
                            !starting -> {
                                starting = true
                                scope.launch {
                                    try {
                                        // The workspace is read again only on the way in: reading it here would open it over this page.
                                        val started = PlanOffer.startTrial(plan.plan)
                                        done = PlanDone.Trial(plan.plan, DateText.parse(started.trialEndsAt), trial.days)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        Toast.error(e)
                                        PlanOffer.readOrNull()?.let { offer = it }
                                    } finally {
                                        starting = false
                                    }
                                }
                            }
                        }
                    },
                ) {
                    Disabled(starting || opening != null) {
                        FilledGrid(minimum = 320.dp, stretch = true) {
                            PlanTile(
                                icon = plan.icon, hue = plan.hue, title = if (trial == null) plan.name else LF("Try %@", plan.name),
                                lead = trial?.let { LF("%d days free", it.days) }, detail = if (trial == null) L(plan.summary) else L("no card"),
                                price = if (trial == null) PlanCatalog.usd(plan.monthly) else null, unit = if (trial == null) L("a month@price") else null,
                                highlights = listOf(LF("Up to %d people", plan.seats), LP(plan.locations, "%d location", "%d locations"), L("Olfato AI and your own brand")),
                                on = tries,
                            ) { tries = true }
                            PlanTile(
                                icon = "store", hue = Hue.butter, title = L("Stay on Free"), detail = L(PlanCatalog.freePlan.summary), price = PlanCatalog.usd(0),
                                highlights = PlanCatalog.freePlan.highlights.map { L(it) }, on = !tries, open = LocalSizeClass.current == SizeClass.regular,
                            ) { tries = false }
                        }
                    }
                }
            }
            else -> {
                val kinds = state.business?.enabledCategories.orEmpty()
                val ways = listOfNotNull(
                    ReadyWay(StartAction.client, L("Add your first client"), "user-plus", Hue.sky),
                    // Free is for one person: no team to invite.
                    if (onFree) null else ReadyWay(StartAction.invite, L("Invite your team"), "users-round", Hue.lavender),
                    when {
                        // A hotel or a daycare and nothing else: its prices are its rooms', in Stays.
                        kinds.isNotEmpty() && kinds.all { it in OnboardSetupModel.stayOnly } -> ReadyWay(StartAction.stayPrices, L("Set your stay prices"), "badge-dollar-sign", Hue.peach)
                        state.offeredServices.any { (it.priceAmount ?: 0) <= 0 } -> ReadyWay(StartAction.prices, L("Set your prices"), "badge-dollar-sign", Hue.peach)
                        else -> ReadyWay(StartAction.booking, L("Book a visit"), "calendar-plus", Hue.butter)
                    },
                )
                PlanHeroPage(
                    art = PlanArt.crew, title = LF("%@ is ready!", name), message = L("Things that help on day one:"),
                    primaryTitle = L("Go to Home"), isWorking = opening == StartAction.home, onPrimary = { start(StartAction.home) },
                ) {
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
    }
    if (showsPlans) {
        AppSheet(onDismissRequest = { showsPlans = false }) {
            OnboardPlansScreen(
                workspace = workspace, picks = SetupSession.linkPlan ?: PlanCatalog.featuredKey, doneTitle = L("Go to Home"),
                onInvite = { showsPlans = false; start(StartAction.invite) },
            ) { changed ->
                showsPlans = false
                if (changed) start(StartAction.home)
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
