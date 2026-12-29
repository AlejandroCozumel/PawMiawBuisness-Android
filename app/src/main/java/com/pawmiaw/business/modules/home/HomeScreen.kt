package com.pawmiaw.business.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import com.pawmiaw.business.places.PlacesTimeZones
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pawmiaw.business.*
import com.pawmiaw.business.team.TeamPatientAccess
import com.pawmiaw.business.schedule.*
import com.pawmiaw.business.services.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle

//
//  HomeScreen.kt (iOS HomeScreen.swift)
//
//  Inicio (web routes/provider.index.tsx): one place's day. Until the
//  business is set up it says so (the setup is on the web); with the plan
//  paused it says that; a role that sees nothing of the day is told so.
//  Otherwise: the clock and setup cards, an invited member's reminders,
//  visits to relocate, families' requests, then the day's board
//  (components/app/today/today-board.tsx) and "Te necesita".
//

/** What a role may do on Home (the web's `TodayPermissions`). */
class HomePermissions(w: Workspace) {
    val checkIn: Boolean = w.can(Permission.appointmentsCheckIn)
    val start: Boolean = w.can(Permission.appointmentsComplete)
    val cancel: Boolean = w.can(Permission.appointmentsCancel)
    val edit: Boolean = w.can(Permission.appointmentsEdit)
    val create: Boolean = w.can(Permission.appointmentsCreate)
    val takePayment: Boolean = w.can(Permission.billingRecordPayment)
    val price: Boolean = w.can(Permission.billingEditInvoice)
    val billView: Boolean = w.canAny(Permission.billingView, Permission.financeDesk, Permission.financeView)
    val billSend: Boolean = w.canAny(Permission.billingEditInvoice, Permission.billingFinalizeInvoice)
    val reassign: Boolean = w.can(Permission.appointmentsAssignAnyone)
    val followUps: Boolean = w.can(Permission.followupsEdit)
    val clients: Boolean = w.can(Permission.clientsView)
    val sign: Boolean = w.can(Permission.recordsApprove)
    val register: Boolean = w.canAny(Permission.salesSell, Permission.billingRecordPayment, Permission.registerManage)
    /** billing.waive_visit: "Perdonar el cargo" on a no-show the family disputes (docs/family-money.md §5). */
    val forgive: Boolean = w.can(Permission.billingWaiveVisit)
}

/** Everything Home reads, refreshed together (the board every 30 s, as the web). */
@Stable
class HomeModel {
    var today: HomeToday? by mutableStateOf(null)
    var error: String? by mutableStateOf(null)
    var grooming: HomeGroomingToday? by mutableStateOf(null)
    var groomingFailed: Boolean by mutableStateOf(false)
    var homeVisits: HomeVisitsDay? by mutableStateOf(null)
    var checklist: HomeChecklist? by mutableStateOf(null)
    var reminders: List<HomeMemberReminder> by mutableStateOf(emptyList())
    var relocations: List<HomeRelocationVisit> by mutableStateOf(emptyList())
    var familyRequests: List<HomeFamilyRequest> by mutableStateOf(emptyList())
    /** The Home visits day list whole, for "Llegué" and "Terminar" under Domicilio. */
    var homeVisitsDay: SvcHomeVisitsDay? by mutableStateOf(null)
    /** Nobody has chosen whose history the team sees: the owner and admins are asked. */
    var asksPatientAccess: Boolean by mutableStateOf(false)
    /** An invited member's welcome, whole (shown over Home while `show`). */
    var welcome: HomeWelcomeState? by mutableStateOf(null)
    /** The grooming settings' "simple stages". */
    var simpleStages: Boolean by mutableStateOf(false)
    /** What a Free business may be offered (its card, HomeOfferCard); read now and then, not every 30 s. */
    var offer: PlanOffer? by mutableStateOf(null)
    private var offerRead: Pair<String, Long>? = null
    var loading: Boolean by mutableStateOf(false)
        private set

    /** Whoever pays for the plan: the card, and Google Play listening for a payment that arrives later. */
    suspend fun loadOffer(w: Workspace) {
        val current = w.current ?: return
        if (current.setupCompletedAt == null || !PlanAccess.managesPlan(current) || !PlanAccess.of(current).open) {
            offer = null
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val last = offerRead
        val stale = last == null || last.first != current.clinicId || now - last.second > 600_000 || (offer?.card != null && PlanAccess.of(current).phase != "free")
        if (!stale) return
        val read = PlanOffer.readOrNull() ?: return
        if (w.current?.clinicId != current.clinicId) return
        offer = read
        offerRead = current.clinicId to now
        PlanPurchase.listen(read, current.organizationId)
    }

    /** The place each reading is of: a late one never replaces the board of the place chosen since. */
    private val answers = LatestAnswer<Pair<String, String?>>()

    suspend fun load(w: Workspace) {
        val current = w.current ?: return
        val reading = answers.start(current.clinicId to w.locationId)
        fun place() = (w.current?.clinicId ?: "") to w.locationId
        loading = true
        try {
            coroutineScope {
                val location = w.locationId
                val seesAnything = seesAnything(w)
                val setUp = current.setupCompletedAt != null
                val asksChecklist = setUp && w.can(Permission.workspaceEdit)
                val asksReminders = setUp && current.role != null && current.role != "owner"
                val asksRelocations = !w.onlyOwnCare && w.isOwnerOrAdmin && w.can(Permission.appointmentsView) && w.allLocations.any { it.status == "paused" }
                // The care role answers none: the server refuses to list them.
                val asksRequests = setUp && !w.onlyOwnCare && w.canAny(Permission.staysView, Permission.appointmentsView)

                val todayCall = if (seesAnything && setUp) async {
                    runCatching { API.get<HomeToday>("/provider-today", mapOf("locationId" to location)) }
                } else null
                val checklistCall = if (asksChecklist) async { runCatching { API.get<HomeChecklist>("/provider-setup/checklist") }.getOrNull() } else null
                val remindersCall = if (asksReminders) async {
                    runCatching { API.data("GET", "/provider-member-onboarding", emptyMap(), null) }.getOrNull()
                } else null
                val relocationsCall = if (asksRelocations) async { runCatching { API.get<HomeRelocations>("/provider-locations/relocate") }.getOrNull() } else null
                val requestsCall = if (asksRequests) async {
                    runCatching { API.get<HomeFamilyRequestList>("/provider-requests", mapOf("scope" to "open", "locationId" to location)) }.getOrNull()
                } else null

                val accessCall = if (setUp && w.isOwnerOrAdmin) async {
                    // An older server has no such setting: nothing is asked.
                    runCatching { API.get<TeamPatientAccess>(TeamPatientAccess.path) }.getOrNull()
                } else null

                val answer = todayCall?.await()
                if (!answers.stands(reading, place())) return@coroutineScope
                if (answer == null) {
                    today = null
                } else {
                    answer.onSuccess {
                        if (!answers.takes(reading, place())) return@coroutineScope
                        today = it
                        error = null
                    }.onFailure {
                        if (it !is CancellationException) error = errorText(it)
                    }
                }
                val loadedChecklist = checklistCall?.await()
                val onboardingData = remindersCall?.await()
                val loadedRelocations = relocationsCall?.await()?.visits ?: emptyList()
                val loadedRequests = requestsCall?.await()?.items ?: emptyList()
                val loadedAccess = accessCall?.await()
                if (!answers.stands(reading, place())) return@coroutineScope
                checklist = loadedChecklist
                asksPatientAccess = TeamPatientAccess.asks(loadedAccess, isOwnerOrAdmin = w.isOwnerOrAdmin)
                val onboarding: HomeMemberOnboarding? = onboardingData?.let { runCatching { API.decode<HomeMemberOnboarding>(it) }.getOrNull() }
                reminders = if (onboarding?.applicable == true && onboarding.show != true) (onboarding.reminders ?: emptyList()) else emptyList()
                welcome = if (onboarding?.applicable == true) onboardingData?.let { runCatching { API.decode<HomeWelcomeState>(it) }.getOrNull() } else null
                relocations = loadedRelocations
                familyRequests = loadedRequests

                // Grooming and home visits read their own day lists, as the web's board does.
                val modules = today?.hub?.modules ?: emptyList()
                if (modules.contains("grooming")) {
                    try {
                        val loadedGrooming: HomeGroomingToday = API.get("/provider-grooming/today", mapOf("locationId" to location))
                        if (!answers.stands(reading, place())) return@coroutineScope
                        grooming = loadedGrooming
                        groomingFailed = false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        if (!answers.stands(reading, place())) return@coroutineScope
                        groomingFailed = grooming == null
                    }
                } else {
                    grooming = null
                }
                if (modules.contains("home")) {
                    val data = runCatching { API.data("GET", "/provider-home-visits/today", mapOf("locationId" to location), null) }.getOrNull()
                    if (!answers.stands(reading, place())) return@coroutineScope
                    if (data != null) {
                        homeVisits = runCatching { API.decode<HomeVisitsDay>(data) }.getOrNull()
                        homeVisitsDay = runCatching { API.decode<SvcHomeVisitsDay>(data) }.getOrNull()
                    } else {
                        homeVisits = null
                        homeVisitsDay = null
                    }
                } else {
                    homeVisits = null
                    homeVisitsDay = null
                }
                // "Simple stages": asked only where a groom's stage is shown.
                if (modules.contains("grooming") || (today?.allVisits ?: emptyList()).any { it.groomStage != null }) {
                    val settings = runCatching { API.get<SchedGroomSettings>("/provider-grooming/settings") }.getOrNull()
                    if (answers.stands(reading, place())) simpleStages = settings?.simpleStages ?: simpleStages
                }
            }
        } finally {
            loading = false
        }
    }

    companion object {
        /** Home is the hub: visits, stays, the hospital, money and follow-ups — whichever this role may see. */
        fun seesAnything(w: Workspace): Boolean =
            w.canAny(Permission.appointmentsView, Permission.staysView, Permission.hospitalView, Permission.followupsView, Permission.recordsView) ||
                w.moneyLevel >= MoneyLevel.charging
    }
}

/** Inicio: the place's day, or what stands before it. */
@Composable
fun HomeScreen(modifier: Modifier = Modifier) {
    providerPage(L("Home"), root = true, modifier = modifier) {
        RequireLocation {
            HomeContent()
        }
    }
}

@Composable
private fun HomeContent() {
    val workspace = Workspace.shared
    val model = remember { HomeModel() }
    val dayModel = remember { HomeDayModel() }
    val week = remember { HomeWeekModel() }
    val scope = rememberCoroutineScope()
    val actions = remember { HomeActions(scope) }
    /** Booking takes creating visits and seeing clients. */
    val canBook = workspace.canAll(Permission.appointmentsCreate, Permission.clientsView)
    val current = workspace.current

    suspend fun refresh() {
        model.load(workspace)
        dayModel.load(workspace)
    }

    HomeActionsHost(actions) {
        PageScroll(refresh = { refresh() }) {
            if (current != null) {
                // The plan before the setup, as the gate. Read-only (an owner or admin looking at a
                // paused business) shows the day; what would change it is refused by the server.
                val paused = PlanAccess.of(current).locked && !workspace.inReadOnly
                if (paused) {
                    HomeWebNotice(
                        systemImage = "lock",
                        title = PlanAccess.lockedTitle(current) ?: HomeAccess.lockedTitle(current),
                        message = PlanAccess.lockedText(current) ?: L("Provider tools are paused until a plan is chosen."),
                        actionTitle = L("Open the plan on the web"),
                        path = "/provider/billing",
                        tone = NoticeCard.Tone.warning,
                    )
                } else if (current.setupCompletedAt == null) {
                    HomeWebNotice(
                        systemImage = "wrench",
                        title = L("Finish setting up your workspace"),
                        message = L("Your business details, hours and services are set up on the web. Home opens here once they are done."),
                        actionTitle = L("Open setup on the web"),
                        path = "/provider", tone = NoticeCard.Tone.problem,
                    )
                } else if (!HomeModel.seesAnything(workspace)) {
                    EmptyState(
                        systemImage = "calendar-clock", title = L("Nothing on the Home for your role yet."),
                        message = L("Ask the workspace owner to let your role see visits, stays, the hospital, billing or follow-ups."),
                        accent = Theme.blue, panel = true,
                    )
                } else {
                    HomeContentBody(current, model, dayModel, week, actions, canBook)
                }
            }
        }
    }
    ReloadsOnScope { model.load(workspace) }
    LaunchedEffect(workspace.scopeVersion, current?.plan, current?.access?.phase) {
        while (isActive) {
            model.loadOffer(workspace)
            delay(60_000)
        }
    }
    LaunchedEffect(dayModel.asked, workspace.scopeVersion) { dayModel.load(workspace) }
    LaunchedEffect(workspace.scopeVersion) {
        // The board is a live screen at the front desk.
        while (isActive) {
            delay(30_000)
            if (!isActive) return@LaunchedEffect
            model.load(workspace)
        }
    }
    LaunchedEffect(model.simpleStages) { actions.simpleStages = model.simpleStages }
    // An invited member's welcome opens over Home on their first entry (and stays until they leave it).
    LaunchedEffect(model.welcome?.show) {
        val welcome = model.welcome
        if (welcome?.show == true && !actions.showsWelcome) actions.openWelcome(welcome)
    }
}

@Composable
private fun ColumnScope.HomeContentBody(
    current: ProviderWorkspace,
    model: HomeModel,
    dayModel: HomeDayModel,
    weekModel: HomeWeekModel,
    actions: HomeActions,
    canBook: Boolean,
) {
    val workspace = Workspace.shared
    val scope = rememberCoroutineScope()
    // Before anything closes: the trial's last days, a payment retried, a plan ending or getting smaller.
    PlanBanners(workspace = current)
    model.offer?.let { offer ->
        val card = offer.card ?: return@let
        HomeOfferCard(offer) {
            model.offer = null
            Workspace.shared.launch { runCatching { PlanOffer.dismiss(card) } }
        }
    }
    // A workspace set up before onboarding asked confirms its clock and money once.
    if (workspace.can(Permission.workspaceEdit)) {
        if (current.needsRegionConfirmation == true) {
            HomeRegionCard()
        } else {
            HomeClockCheck()
        }
    }
    if (model.asksPatientAccess) HomePatientAccessCard()
    // An invited member's items left for later: their signature, their credential, the welcome.
    if (model.reminders.isNotEmpty()) {
        HomeRemindersCard(reminders = model.reminders, onHidden = { id -> model.reminders = model.reminders.filter { it.id != id } })
    }
    // Visits left at a location the plan paused (owners and admins): move or cancel them.
    if (model.relocations.isNotEmpty()) {
        HomeRelocateBanner(visits = model.relocations)
    }
    // Families' requests waiting for an answer.
    HomeRequestsBanner(
        requests = model.familyRequests,
        online = model.today?.needsYou?.onlineRequests,
    )
    val today = model.today
    val error = model.error
    if (today != null) {
        val date = today.date ?: ""
        val asked = dayModel.asked ?: date
        val shown = dayModel.shown ?: date
        val seesWeek = workspace.can(Permission.appointmentsView) && date.isNotEmpty()
        val week = rememberHomeWeek(asked, date, weekModel) { dayModel.ask(if (it == date) null else it) }.takeIf { seesWeek }
        // One measure for both, so the week goes from one's header to the other's as it is.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxWidth
            // The week in the header stays still while the day moves around it.
            DayGlideParts(rememberDayGlide(shown = shown, asked = asked)) {
                if (date.isNotEmpty() && shown != date) {
                    HomeDayView(
                        date = shown, asked = asked, today = date, model = dayModel, week = week, width = width,
                        onToday = { dayModel.ask(null) },
                        onNewAppointment = if (canBook) ({ actions.newAppointment(day = shown) }) else null,
                    )
                } else {
                    HomeBoard(today = today, model = model, week = week, width = width, open = { actions.route = it })
                }
            }
        }
    } else if (error != null) {
        ErrorState(message = error) { model.load(workspace) }
    } else {
        LoadingState()
    }
    // Under the day's work, which always comes first.
    val checklist = model.checklist
    if (workspace.can(Permission.workspaceEdit) && checklist != null && checklist.complete != true) {
        HomeChecklistCard(checklist = checklist, onChange = { model.checklist = it })
    }
}

/** Home's week: put away until it is asked for (owner, 30 Nov 2026), each time Home opens. */
@Stable
class HomeWeekModel {
    var open by mutableStateOf(false)
        private set
    val marks = DayMarks()
    val shownWeek = ShownWeek()

    /** Opened again, it is the chosen day's week. */
    fun toggle() {
        open = !open
        if (open) shownWeek.reset()
    }
}

/** The week in Home's header, today's and any other day's alike: its button and, once open, the days. */
class HomeWeek(val button: @Composable () -> Unit, val strip: @Composable () -> Unit)

/** Both parts are moved from one header to the other, not drawn again: a turn under way, the calendar or TalkBack's focus go on. */
@Composable
private fun rememberHomeWeek(day: String, today: String, model: HomeWeekModel, choose: (String) -> Unit): HomeWeek {
    val button by rememberUpdatedState<@Composable () -> Unit> { WeekButton(open = model.open, away = day != today, toggle = model::toggle) }
    val strip by rememberUpdatedState<@Composable () -> Unit> {
        AnimatedVisibility(
            visible = model.open,
            enter = expandVertically(tween(340, easing = weekOpening)) + fadeIn(tween(340, easing = weekOpening)),
            exit = shrinkVertically(tween(340, easing = weekOpening)) + fadeOut(tween(200, easing = weekOpening)),
        ) {
            // On its way out it can't be tapped.
            Disabled(transition.targetState == EnterExitState.PostExit) {
                WeekStrip(
                    day = day, today = today, marks = model.marks, shownWeek = model.shownWeek,
                    first = WeekDays.shift(today, -366), last = WeekDays.shift(today, 366),
                    modifier = Modifier.padding(top = 10.dp),
                    choose = choose,
                )
            }
        }
    }
    return remember { HomeWeek(movableContentOf { button() }, movableContentOf { strip() }) }
}

private val weekOpening = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** "miércoles 4 de noviembre" for the day the server says it is. */
object HomeHeaderDate {
    fun text(day: String?): String = HomeDayKey.long(day)
}

/** Whether the plan lets the business use its tools: the server's `access` (PlanAccess.kt), else the old rule. */
object HomeAccess {
    fun canUse(w: ProviderWorkspace): Boolean = PlanAccess.of(w).open

    fun lockedTitle(w: ProviderWorkspace): String =
        if (w.billingStatus == "trialing") L("Trial ended") else L("Activation needed")
}

/** What only the web does (setup, the plan): the kit's empty state, as a panel, with the way there. */
@Composable
fun HomeWebNotice(
    systemImage: String,
    title: String,
    message: String,
    actionTitle: String,
    path: String,
    tone: NoticeCard.Tone = NoticeCard.Tone.info,
    modifier: Modifier = Modifier,
) {
    val openURL = rememberOpenURL()
    EmptyState(
        systemImage = systemImage,
        title = title,
        message = message + " " + L("Opens PawMiaw on the web."),
        actionTitle = actionTitle,
        action = { openURL(APIConfig.webURL(path).toString()) },
        accent = if (tone == NoticeCard.Tone.problem) Theme.destructive else if (tone == NoticeCard.Tone.warning) Theme.mango else Theme.blue,
        panel = true,
        modifier = modifier,
    )
}

/**
 * "Hoy" follows the place's clock; a place on another zone than this device's is offered this
 * device's: asked, never in one tap (whoever is travelling keeps the place's own), and not
 * offered again once kept.
 */
@Composable
private fun HomeClockCheck() {
    val workspace = Workspace.shared
    var asking by remember { mutableStateOf(false) }
    val selected = if (workspace.multiLocation) workspace.selectedLocation else null
    val saved = selected?.availability?.timezone ?: selected?.timezone ?: workspace.current?.availability?.timezone ?: "UTC"
    val device = ZoneId.systemDefault().id
    // Whose clock it is: the location (the business when it has one).
    val place = selected?.name.nonEmpty ?: workspace.current?.name ?: L("Provider workspace")
    var fixed by remember(selected?.id, workspace.current?.clinicId) { mutableStateOf(false) }
    // "location|zone" pairs kept as they are.
    val keptKey = "${selected?.id ?: workspace.current?.clinicId ?: ""}|$saved|$device"
    var kept by remember { mutableStateOf((AppContext.defaults.getString(homeClockKept, null) ?: "").split("\n").filter { it.isNotEmpty() }) }

    fun offset(zone: String): Int? = runCatching { ZoneId.of(zone).rules.getOffset(Instant.now()).totalSeconds }.getOrNull()

    val differs = !fixed && device != saved && keptKey !in kept && offset(device) != offset(saved)

    fun city(zone: String): String = PlacesTimeZones.cityName(zone)

    fun label(zone: String): String {
        val name = runCatching { ZoneId.of(zone).getDisplayName(TextStyle.FULL, appLocale) }.getOrNull()
        return name?.let { "${city(zone)} ($it)" } ?: city(zone)
    }

    suspend fun fix() {
        val clinicId = workspace.current?.clinicId ?: return
        val path = "/provider-workspaces/$clinicId/availability"
        val query = mapOf("locationId" to workspace.locationId)
        val availability = API.get<Map<String, JsonElement>>(path, query).toMutableMap()
        availability["timezone"] = JsonPrimitive(device)
        // The web sends the whole availability back with the new zone (the server takes it whole).
        API.data("PATCH", path, query, API.encode(JsonObject(availability)))
        Toast.show(LF("%@ now runs on %@.", place, label(device)))
        // After the sheet has closed: hiding the notice takes its sheet with it.
        workspace.launch {
            delay(400)
            fixed = true
            workspace.refresh()
            announceDataChanged()
        }
    }

    if (differs) {
        NoticeCard(
            tone = NoticeCard.Tone.custom(Theme.mango),
            title = LF("%@’s clock is set to %@.", place, label(saved)),
            icon = "clock",
            look = NoticeCard.Look.banner,
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        LF("This device is on %@. “Today”, opening hours and the day’s totals follow the location’s clock.", label(device)),
                        style = Theme.text(14), color = Theme.inkStrong,
                    )
                    FlowLayout(spacing = 8.dp) {
                        PMButton(LF("Keep %@", city(saved)), variant = ButtonVariant.outline, size = ButtonSize.compact) {
                            kept = kept.takeLast(30) + keptKey
                            AppContext.defaults.edit().putString(homeClockKept, kept.joinToString("\n")).apply()
                        }
                        PMButton(LF("Change to %@", city(device)), variant = ButtonVariant.outline, size = ButtonSize.compact) { asking = true }
                    }
                }
            },
        )
        if (asking) {
            AppSheet(onDismissRequest = { asking = false }) {
                ConfirmSheet(
                    title = LF("Change %@’s clock to %@?", place, city(device)),
                    message = L("Booked visits keep their moment, so the time they show can change. Opening hours keep their times on the new clock. Change it only if the location is really there."),
                    confirmTitle = L("Change the clock"), accent = ModalAccent.mango, icon = "clock",
                ) { fix() }
            }
        }
    }
}

private const val homeClockKept = "home.clock.kept"
