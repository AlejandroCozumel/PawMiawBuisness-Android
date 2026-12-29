package com.pawmiaw.business.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pawmiaw.business.*

//
//  HomeBoard.kt (iOS HomeBoard.swift)
//
//  The day's board (web components/app/today/today-board.tsx): families on
//  their way with an emergency first; the
//  "Hoy" header with the day's activities as tiles (or, for a business that
//  only sees visits, the visits' four numbers as the agenda's filter); the
//  Agenda card — Todos | Mías and "⋯", the state tabs, a service filter, the
//  sections ("AHORA", "POR COBRAR", "PRÓXIMAS", grooms, stays, the hospital,
//  home visits) and "Listo · 3" — and "Te necesita" beside it (below it on a
//  phone). Home is a summary: each part shows a few rows and "Ver todo"
//  opens its page.
//

/** Rows each part of the board shows before "Ver todo". */
object HomeCap {
    const val rows = 5
}

@Composable
fun HomeBoard(
    today: HomeToday,
    model: HomeModel,
    week: HomeWeek? = null,
    /** The page's, as Home measured it. */
    width: Dp,
    open: (ProviderRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    val workspace = Workspace.shared
    val actions = LocalHomeActions.current
    val nav = LocalNavigator.current
    val lens = remember { mutableStateOf(HomeLens.everyone) }
    var filter by remember { mutableStateOf<HomeLane?>(null) }
    var saved by remember { mutableStateOf<HomeActivity?>(null) }
    var service by remember { mutableStateOf<String?>(null) }
    var showDone by remember { mutableStateOf(false) }

    val permissions = HomePermissions(workspace)
    val categories = workspace.current?.enabledCategories ?: emptyList()
    val memberId = today.viewer?.memberId
    val activityKey = HomeActivityStore.key(workspace.current?.clinicId, memberId)

    /** Booking takes creating visits and seeing clients; a walk-in also checking in. */
    val canBook = permissions.create && permissions.clients
    val canWalkIn = canBook && permissions.checkIn

    // MARK: Modules and activity

    val modules = (today.hub?.modules ?: listOf("appointments")).mapNotNull { HomeActivity.from(it) }
        .filter { !(it == HomeActivity.grooming && model.groomingFailed) }
    val options = HomeActivity.options(modules)
    /** With more than one activity the header chooses the activity and the agenda has its own state tabs. */
    val hubHeader = options.size > 1

    val activity: HomeActivity = run {
        val chosen = saved
        if (chosen != null && options.contains(chosen)) return@run chosen
        val stored = HomeActivityStore.read(activityKey)
        if (stored != null && options.contains(stored)) return@run stored
        options.firstOrNull() ?: HomeActivity.all
    }

    val showsVisits = modules.contains(HomeActivity.appointments) && activity.shows(HomeActivity.appointments)
    val entries = today.hub?.entries ?: emptyList()
    val allVisits = today.allVisits

    /** Under Todos, a patient whose visit is still on the agenda shows once — as the visit. */
    fun hubEntries(activity: HomeActivity, onAgenda: Set<String>): List<HomeHubEntry> {
        return entries.filter { entry ->
            val module = HomeActivity.from(entry.module ?: "") ?: return@filter false
            if (!activity.shows(module)) return@filter false
            val source = entry.sourceAppointmentId
            if (activity == HomeActivity.all && source != null && onAgenda.contains(source)) return@filter false
            true
        }
    }

    val hospitalized = entries.filter { it.module == "hospital" }.mapNotNull { it.sourceAppointmentId }.toSet()

    val groomsNeeding = (model.grooming?.items ?: emptyList()).filter { it.attention != null }
    val lateHomeVisits = (model.homeVisits?.items ?: emptyList()).filter { it.late == true }
    val longestWait = today.lane(HomeLane.waiting).mapNotNull { it.waitingMinutes }.maxOrNull()

    val allGrooms = model.grooming?.items.orEmpty().filter { com.pawmiaw.business.services.SvcGroomStage.all.contains(it.groomStage) }

    fun count(option: HomeActivity): Int {
        val seen = allVisits.filter { it.laneValue != HomeLane.missed }
        val visitIds = allVisits.mapTo(HashSet()) { it.id }
        val extraGrooms = allGrooms.count { it.groomStage != "done" && it.appointmentId !in visitIds }
        val onAgenda = seen.filter { it.laneValue in listOf(HomeLane.upcoming, HomeLane.waiting, HomeLane.inService) }.mapTo(HashSet()) { it.id }
        return when (option) {
            HomeActivity.all -> seen.size + extraGrooms + hubEntries(HomeActivity.all, onAgenda).size
            HomeActivity.appointments -> seen.size
            HomeActivity.grooming -> if (model.grooming != null) allGrooms.count { it.groomStage != "done" } else seen.count { it.serviceCategory == "groomer" }
            HomeActivity.home -> model.homeVisits?.counts?.total ?: entries.count { it.module == "home" }
            else -> entries.count { it.module == option.rawValue }
        }
    }

    /** The tile's second line: the one thing about that activity worth knowing at a glance. */
    fun hint(option: HomeActivity): String? {
        val counts = today.counts
        return when (option) {
            HomeActivity.appointments -> {
                val late = counts?.late
                val missed = counts?.missed
                if (late != null && late > 0) LF("%d running late", late)
                else if (missed != null && missed > 0) LF("%d missed@home", missed)
                else null
            }
            HomeActivity.grooming -> {
                val needing = groomsNeeding.size
                if (needing > 0) return LF("%d need you", needing)
                val ready = (model.grooming?.items ?: emptyList()).count { it.groomStage == "ready" }
                if (ready > 0) LF("%d ready for pickup", ready) else null
            }
            HomeActivity.stays -> {
                val of = entries.filter { it.module == "stays" }
                val late = of.count { it.late == true }
                val leaving = of.count { it.status == "leaving" }
                if (late > 0) return LF("%d late@stays", late)
                if (leaving > 0) LF("%d leaving today", leaving) else null
            }
            HomeActivity.hospital -> {
                val due = entries.filter { it.module == "hospital" }.sumOf { it.attention ?: 0 }
                if (due == 0) return null
                if (due == 1) L("1 treatment needs someone") else LF("%d treatments need someone", due)
            }
            HomeActivity.home -> {
                val late = model.homeVisits?.counts?.late ?: entries.count { it.module == "home" && it.late == true }
                if (late > 0) LF("%d late@stays", late) else null
            }
            HomeActivity.all -> null
        }
    }

    fun attention(option: HomeActivity): Boolean = when (option) {
        HomeActivity.appointments -> (today.counts?.late ?: 0) > 0
        HomeActivity.grooming -> groomsNeeding.isNotEmpty()
        HomeActivity.all -> false
        HomeActivity.home -> {
            val late = model.homeVisits?.counts?.late
            if (late != null) late > 0 else entries.any { it.module == "home" && it.late == true }
        }
        else -> entries.any { it.module == option.rawValue && it.late == true }
    }

    /** Only a tile the person picks is remembered; a switch made for them (a visit filter) lasts until they leave. */
    fun pick(option: HomeActivity, remember: Boolean = true) {
        saved = option
        if (remember) HomeActivityStore.save(activityKey, option)
        if (option != HomeActivity.appointments) service = null
    }

    fun pickFilter(next: HomeLane?) {
        filter = next
        if (!showsVisits) pick(HomeActivity.appointments, remember = false)
    }

    // MARK: Visits

    val showsLens = today.viewer?.seesAllVisits == true && permissions.start && memberId != null

    val serviceOptions = buildList {
        for (visit in allVisits) {
            val category = visit.serviceCategory
            if (category != null && !contains(category)) add(category)
        }
    }

    val activeService: String? = service?.takeIf { activity == HomeActivity.appointments && serviceOptions.contains(it) }

    val onlyMine = showsLens && lens.value == HomeLens.mine
    fun matchesLens(assignedId: String?) = !onlyMine || assignedId == memberId

    fun visible(visit: HomeVisit) =
        matchesLens(visit.assigned?.id) && (activeService == null || visit.serviceCategory == activeService)

    val agenda = if (activity == HomeActivity.all && showsVisits) allVisits.filter(::visible) else emptyList()
    val agendaIds = agenda.mapTo(HashSet()) { it.id }
    val onAgenda = agenda.filter { it.laneValue in listOf(HomeLane.upcoming, HomeLane.waiting, HomeLane.inService) }.mapTo(HashSet()) { it.id }
    val canonicalLanes = allVisits.associate { it.id to it.laneValue }
    val grooms = allGrooms.filter { it.appointmentId !in agendaIds && matchesLens(it.groomer?.id) }
    val hub = hubEntries(activity, onAgenda).filter { HomeActivity.from(it.module.orEmpty()) in modules && matchesLens(it.assignedId) }

    fun groomsFor(target: HomeLane?) =
        if (modules.contains(HomeActivity.grooming) && activity.shows(HomeActivity.grooming)) {
            grooms.filter { target == null || (canonicalLanes[it.appointmentId] ?: it.standaloneLane) == target }
        } else emptyList()

    fun hubFor(target: HomeLane?) = hub.filter { target == null || it.scheduleLane == target }

    fun lane(key: HomeLane): List<HomeVisit> = today.lane(key).filter { visible(it) }

    // MARK: Body

    val earlierOpen = (today.needsYou?.unfinished?.count ?: 0) > 0
    val needs = HomeNeedsYou(today = today, model = model, permissions = permissions, grooms = groomsNeeding, lateHome = lateHomeVisits, open = open)

    // MARK: The "Hoy" header

    val stats: List<ModuleStat> = if (hubHeader) {
        // What the day holds, by activity. The visit states live in the agenda.
        options.map { option ->
            ModuleStat(
                option.rawValue, label = option.label, value = "${count(option)}", hint = hint(option), icon = option.icon,
                accent = option.accent, attention = attention(option), active = activity == option,
                action = { pick(option); filter = null },
            )
        }
    } else if (!modules.contains(HomeActivity.appointments)) {
        emptyList()
    } else {
        // Only visits here: the header's numbers are the agenda's filter.
        val counts = today.counts
        val late = counts?.late ?: 0
        val missed = counts?.missed ?: 0
        listOf(
            ModuleStat(
                "visits", label = L("Visits today"), value = "${counts?.total ?: 0}",
                hint = if (late > 0) LF("%d running late", late) else (if (missed > 0) LF("%d missed@home", missed) else null),
                icon = "calendar-clock", accent = Theme.aqua, attention = late > 0, active = filter == null, action = { pickFilter(null) },
            ),
            ModuleStat(
                "waiting", label = L("Waiting@home"), value = "${counts?.waiting ?: 0}", hint = longestWait?.let { LF("Longest %d min", it) },
                icon = "clock-3", accent = Theme.mango, attention = (longestWait ?: 0) >= 20, active = filter == HomeLane.waiting,
                action = { pickFilter(if (filter == HomeLane.waiting) null else HomeLane.waiting) },
            ),
            ModuleStat(
                "in", label = HomeText.inServiceTitle(categories), value = "${counts?.inService ?: 0}", icon = "stethoscope", accent = Theme.blue,
                active = filter == HomeLane.inService, action = { pickFilter(if (filter == HomeLane.inService) null else HomeLane.inService) },
            ),
            ModuleStat(
                "pay", label = L("Unpaid visits"), value = "${counts?.toPay ?: 0}",
                hint = today.collectedToday?.let { LF("%@ collected today", Money.format(it, today.currency)) },
                icon = "hand-coins", accent = Theme.pink, active = filter == HomeLane.toPay,
                action = { pickFilter(if (filter == HomeLane.toPay) null else HomeLane.toPay) },
            ),
        )
    }

    @Composable
    fun header() {
        if (canBook) {
            ModuleHeader(
                icon = "calendar-clock", title = L("Today"), subtitle = HomeDayKey.long(today.date), accent = Theme.blue,
                tool = week?.button, drawer = week?.strip, stats = stats, storageKey = "home",
                actions = {
                    if (canWalkIn && actions != null) {
                        PMButton(L("Walk-in"), systemImage = "zap", variant = ButtonVariant.outline) { actions.walkIn() }
                    }
                    if (canBook && actions != null) {
                        PMButton(L("New appointment"), systemImage = "calendar-plus") { actions.newAppointment() }
                    }
                },
            )
        } else {
            ModuleHeader(
                icon = "calendar-clock", title = L("Today"), subtitle = HomeDayKey.long(today.date), accent = Theme.blue,
                tool = week?.button, drawer = week?.strip, stats = stats, storageKey = "home",
            )
        }
    }

    // MARK: The Agenda card

    val currentFilter = filter
    val boardTitle = if (currentFilter != null) {
        if (currentFilter == HomeLane.inService) HomeText.inServiceTitle(categories) else (if (currentFilter == HomeLane.waiting) L("Waiting@home") else L("Unpaid visits"))
    } else {
        if (activity == HomeActivity.all || activity == HomeActivity.appointments) L("Schedule@home") else activity.label
    }

    fun sessionLane(session: HomeSession): HomeLane {
        val staying = session.staying
        if (staying.any { it.status == "in_progress" }) return HomeLane.inService
        if (staying.any { it.status == "checked_in" }) return HomeLane.waiting
        return HomeLane.upcoming
    }

    /** The row's one-word state (a groom under way says its stage itself, in the row). */
    fun stateLabel(visit: HomeVisit): String = HomeText.laneLabel(visit.laneValue, categories)

    /** The agenda in the order the day needs it: who is here now, who pays, who comes next. */
    @Composable
    fun groups(target: HomeLane?): List<HomeBoardVisitGroup> {
        val inSession: (HomeVisit) -> Boolean = { visit ->
            visit.group?.kind == "session" && visit.laneValue in listOf(HomeLane.upcoming, HomeLane.waiting, HomeLane.inService)
        }
        val sessions = (today.sessions ?: emptyList()).filter { it.status == "active" && matchesLens(it.assignedMember?.id) }
        fun sessionKey(session: HomeSession): Pair<String, HomeLane>? {
            val staying = session.staying
            val live = staying.any { it.status == "in_progress" || it.status == "checked_in" }
            val ahead = staying.any { it.status == "scheduled" } || staying.isEmpty()
            val lane = if (staying.any { it.status == "in_progress" }) HomeLane.inService else (if (live) HomeLane.waiting else HomeLane.upcoming)
            if (target != null && target != lane) return null
            return if (live) "now" to lane else (if (ahead) "upcoming" to lane else null)
        }
        val definitions: List<HomeBoardGroupDefinition> = listOf(
            HomeBoardGroupDefinition("now", L("Now@home"), Theme.blue, listOf(HomeLane.inService, HomeLane.waiting)),
            HomeBoardGroupDefinition("to_pay", L("Unpaid visits"), Theme.pink, listOf(HomeLane.toPay)),
            HomeBoardGroupDefinition("upcoming", L("Upcoming@home"), Theme.aqua, listOf(HomeLane.upcoming)),
        )
        return definitions.mapNotNull { definition ->
            if (target != null && !definition.lanes.contains(target)) return@mapNotNull null
            val visits = definition.lanes.flatMap { lane(it) }.filter { (target == null || it.laneValue == target) && !inSession(it) }
            val folded = HomeFold.together(HomeFold.sorted(visits))
            val groupSessions = sessions.filter { sessionKey(it)?.first == definition.key }
            if (folded.isEmpty() && groupSessions.isEmpty()) return@mapNotNull null
            HomeBoardVisitGroup(id = definition.key, title = definition.title, color = definition.color, visits = folded, sessions = groupSessions)
        }
    }

    val visibleGroups = if (showsVisits) groups(currentFilter) else emptyList()
    val visibleGrooms = groomsFor(currentFilter)
    val visibleHub = hubFor(currentFilter)
    val hasScheduleRows = visibleGroups.isNotEmpty() || visibleGrooms.isNotEmpty() || visibleHub.isNotEmpty()

    @Composable
    fun filterTabCount(target: HomeLane?): Int {
        val visits = if (showsVisits) groups(target).sumOf { it.visits.size + it.sessions.size } else 0
        val done = if (showsVisits && target == null) HomeFold.together(lane(HomeLane.done)).size else 0
        return visits + done + groomsFor(target).size + hubFor(target).size
    }

    @Composable
    fun visitGroups() {
        if (visibleGroups.isEmpty()) {
            if (!hasScheduleRows) {
                val nothingToday = currentFilter == null && !onlyMine && lane(HomeLane.done).size + lane(HomeLane.missed).size == 0
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyState(
                        systemImage = if (nothingToday) "calendar-clock" else "badge-check",
                        title = if (onlyMine && currentFilter == null) L("Nothing assigned to you right now.") else if (nothingToday) L("Nothing booked for today") else (if (currentFilter == null) (if (earlierOpen) L("Nothing left today") else L("Everyone has been seen")) else HomeBoardText.emptyText(currentFilter)),
                        message = when {
                            nothingToday -> L("Walk-ins and new bookings show up here as they come.")
                            earlierOpen && currentFilter == null -> L("Some visits from other days are still open.")
                            currentFilter == null && lane(HomeLane.done).isNotEmpty() -> L("Finished visits are below.")
                            else -> null
                        },
                        accent = Theme.blue,
                    )
                    if (currentFilter != null || onlyMine) {
                        PMButton(if (currentFilter != null) L("See everything") else L("See everyone"), variant = ButtonVariant.outline, size = ButtonSize.header, modifier = Modifier.padding(bottom = 16.dp)) {
                            if (currentFilter != null) filter = null else lens.value = HomeLens.everyone
                        }
                    } else if (nothingToday) {
                        FlowLayout(spacing = 8.dp, centered = true, modifier = Modifier.homeBoardPullUp(12.dp).padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                            if (canWalkIn && actions != null) {
                                PMButton(L("Walk-in"), systemImage = "zap", variant = ButtonVariant.outline, size = ButtonSize.header) { actions.walkIn() }
                            }
                            if (canBook && actions != null) {
                                PMButton(L("New appointment"), systemImage = "calendar-plus", size = ButtonSize.header) { actions.newAppointment() }
                            }
                            PMButtonStyle(ButtonVariant.link, ButtonSize.slim, onClick = { nav.push(ProviderRoute.section(ProviderSection.schedule)) }) {
                                PMButtonContent(title = L("Open the schedule"), icon = "calendar-days", variant = ButtonVariant.link, size = ButtonSize.slim)
                            }
                        }
                    }
                }
            }
        } else {
            for (group in visibleGroups) {
                key(group.id) {
                    val rows: List<HomeBoardGroupRow> = group.sessions.map { HomeBoardGroupRow.session(it) } + group.visits.map { HomeBoardGroupRow.visit(it) }
                    HomeStrip(storageKey = "board:${group.id}", title = group.title, count = rows.size, dot = group.color) {
                        RowList(items = rows.take(HomeCap.rows)) { row ->
                            when (row) {
                                is HomeBoardGroupRow.session ->
                                    HomeSessionRow(session = row.session, stateLabel = HomeText.laneLabel(sessionLane(row.session), categories))
                                is HomeBoardGroupRow.visit -> HomeVisitRow(
                                    visit = row.folded.visit,
                                    together = row.folded.together,
                                    stateLabel = stateLabel(row.folded.visit),
                                    hospitalized = hospitalized.contains(row.folded.visit.id),
                                    compact = false,
                                    permissions = permissions,
                                    categories = categories,
                                    open = open,
                                )
                            }
                        }
                        if (rows.size > HomeCap.rows) {
                            HomeStripMore(more = rows.size - HomeCap.rows, route = ProviderRoute.section(ProviderSection.schedule))
                        }
                    }
                }
            }
        }
    }

    /** "Listo · 3 · Sin realizar: 1": the day's finished and missed visits, folded. */
    @Composable
    fun doneSection() {
        val done = lane(HomeLane.done)
        val missed = lane(HomeLane.missed)
        if (done.size + missed.size > 0) {
            val turn by animateFloatAsState(if (showDone) 180f else 0f, tween(200), label = "done chevron")
            Column(Modifier.fillMaxWidth()) {
                RowDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .plainButton { showDone = !showDone }
                        .semantics { selected = showDone }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val inkStrong = Theme.inkStrong
                    val inkSoft = Theme.inkSoft
                    val strong = Theme.text(14, FontWeight.ExtraBold)
                    val bold = Theme.text(14, FontWeight.Bold)
                    Text(
                        buildAnnotatedString {
                            withStyle(strong.toSpanStyle().copy(color = inkStrong)) { append(L("Done@home") + " · ${done.size}") }
                            withStyle(bold.toSpanStyle().copy(color = inkSoft)) {
                                append(if (missed.isEmpty()) "" else " · " + LF("%d missed@home", missed.size))
                            }
                        },
                        style = strong,
                    )
                    Spacer(Modifier.weight(1f))
                    Glyph("chevron-down", 16.dp, tint = inkSoft, modifier = Modifier.rotate(turn))
                }
                AnimatedVisibility(
                    visible = showDone,
                    enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(200)) + fadeOut(tween(200)),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        val rows = HomeFold.together(HomeFold.sorted(done + missed))
                        RowDivider()
                        RowList(items = rows.take(HomeCap.rows * 2)) { folded ->
                            HomeVisitRow(
                                visit = folded.visit, together = folded.together, stateLabel = stateLabel(folded.visit), hospitalized = false,
                                compact = true, permissions = permissions, categories = categories, open = open,
                            )
                        }
                        if (rows.size > HomeCap.rows * 2) {
                            HomeStripMore(more = rows.size - HomeCap.rows * 2, route = ProviderRoute.section(ProviderSection.appointments))
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun board(modifier: Modifier = Modifier) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(boardTitle, Modifier.weight(1f), style = Theme.heading(20), color = Theme.inkStrong)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (filter != null && !hubHeader) {
                        Chip(text = L("See everything"), tone = Chip.Tone.muted, icon = "x", modifier = Modifier.plainButton { filter = null })
                    }
                    if (showsLens) {
                        Segmented(
                            options = listOf(Segmented.Option(HomeLens.everyone, L("Everyone@home")), Segmented.Option(HomeLens.mine, L("Mine"))),
                            selection = lens, look = Segmented.Look.raised, label = L("Whose"),
                        )
                    }
                    val date = today.date
                    if (permissions.reassign && showsVisits && actions != null && date != null) {
                        AppMenu(label = { IconCircleLabel(size = 32.dp, bordered = false) }) {
                            item(L("Someone is off? Move their day"), icon = "users") { actions.reassignDay(date) }
                        }
                    }
                }
            }
            if (hubHeader && showsVisits) {
                // Where each visit is: the agenda's own tabs, under its title.
                StatusTabs(
                    options = listOf(
                        Triple(HomeLaneFilter.all, L("Everything"), filterTabCount(null)),
                        Triple(HomeLaneFilter.waiting, L("Waiting@home"), filterTabCount(HomeLane.waiting)),
                        Triple(HomeLaneFilter.inService, HomeText.inServiceTitle(categories), filterTabCount(HomeLane.inService)),
                        Triple(HomeLaneFilter.toPay, L("Unpaid visits"), filterTabCount(HomeLane.toPay)),
                    ),
                    selection = stateOf({ HomeLaneFilter.from(filter) }, { filter = it.lane }),
                    tones = mapOf(HomeLaneFilter.waiting to Theme.mango, HomeLaneFilter.inService to Theme.blue, HomeLaneFilter.toPay to Theme.pink),
                )
            }
            if (activity == HomeActivity.appointments && serviceOptions.size > 1) {
                StatusTabs(
                    options = listOf(Triple<String?, String, Int?>(null, L("Every service"), null)) +
                        serviceOptions.map { Triple<String?, String, Int?>(it, HomeServiceName.label(it), null) },
                    selection = stateOf({ activeService }, { service = it }),
                )
            }
            if (showsVisits) visitGroups()
            val showsModuleEmpty = filter == null && !onlyMine && activity != HomeActivity.all && activity != HomeActivity.appointments
            if (modules.contains(HomeActivity.grooming) && activity.shows(HomeActivity.grooming)) {
                HomeGroomingSection(data = model.grooming, full = showsModuleEmpty, itemsOverride = visibleGrooms)
            }
            for (module in listOf(HomeActivity.stays, HomeActivity.hospital, HomeActivity.home)) {
                if (modules.contains(module) && activity.shows(module)) {
                    key(module.rawValue) {
                        if (module == HomeActivity.home && activity == HomeActivity.home && showsModuleEmpty && model.homeVisitsDay != null) {
                            HomeHomeVisitsSection(day = model.homeVisitsDay)
                        } else {
                            HomeHubSection(
                                module = module, entries = visibleHub.filter { it.module == module.rawValue },
                                memberId = memberId, showEmpty = activity == module && showsModuleEmpty,
                            )
                        }
                    }
                }
            }
            if (!showsVisits && !showsModuleEmpty && !hasScheduleRows) {
                EmptyState(systemImage = "badge-check", title = if (onlyMine) L("Nothing assigned to you right now.") else L("Nothing here right now."), accent = Theme.blue)
            }
            if (filter == null && showsVisits) {
                doneSection()
            }
        }
    }

    // The same two side by side or one over the other: folding the sidebar can change that, and
    // what a row is doing (an answer being sent) goes on.
    val currentBoard by rememberUpdatedState<@Composable (Modifier) -> Unit> { board(it) }
    val currentNeeds by rememberUpdatedState(needs)
    val movableBoard = remember { movableContentOf<Modifier> { currentBoard(it) } }
    val movableNeeds = remember { movableContentOf<Modifier> { currentNeeds.body(it) } }

    // Never by a filter that finds nothing: the page doesn't jump on a tap.
    val onlyEarlierWork = earlierOpen && showsVisits && filter == null && !onlyMine && !hasScheduleRows
    /** The agenda and "Te necesita" side by side once there is room (web `xl`). */
    val sideBySide = width >= 940.dp
    Column(
        modifier.fillMaxWidth().alpha(if (model.loading && model.today == null) 0.7f else 1f),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val arrivals = (today.arrivals ?: emptyList()).filter { it.isOpen }
        if (arrivals.isNotEmpty()) {
            MovesWithDay { HomeArrivalsBlock(arrivals = arrivals, canAct = permissions.checkIn) }
        }
        header()
        MovesWithDay {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (sideBySide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                        movableBoard(Modifier.weight(1f))
                        if (needs.hasAnything) movableNeeds(Modifier.width(352.dp))
                    }
                } else {
                    // Nothing left today but visits still open from other days: those come first.
                    for (part in if (needs.hasUrgent || onlyEarlierWork) listOf("needs", "board") else listOf("board", "needs")) {
                        key(part) {
                            if (part == "board") movableBoard(Modifier) else if (needs.hasAnything) movableNeeds(Modifier)
                        }
                    }
                }
                // "All clear" only when it is: never under a late visit or a groom that needs someone.
                if (!needs.hasAnything) {
                    Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Glyph("badge-check", 16.dp, tint = Theme.blue)
                        Text(L("Nothing else needs you today."), style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkSoft)
                    }
                }
            }
        }
    }
}

/** HomeBoard's `VisitGroup`. */
class HomeBoardVisitGroup(
    val id: String,
    val title: String,
    val color: Color,
    val visits: List<HomeFoldedVisit>,
    val sessions: List<HomeSession>,
)

private class HomeBoardGroupDefinition(val key: String, val title: String, val color: Color, val lanes: List<HomeLane>)

/** HomeBoard's `GroupRow`: a group session or a (folded) visit. */
sealed class HomeBoardGroupRow {
    data class session(val session: HomeSession) : HomeBoardGroupRow()
    data class visit(val folded: HomeFoldedVisit) : HomeBoardGroupRow()

    val id: String
        get() = when (this) {
            is session -> "session-${session.id}"
            is visit -> folded.id
        }
}

/** HomeBoard's static words (iOS `HomeBoard.emptyText`). */
object HomeBoardText {
    fun emptyText(lane: HomeLane?): String = when (lane) {
        HomeLane.upcoming -> L("Nobody else is booked today.")
        HomeLane.waiting -> L("Nobody is waiting.")
        HomeLane.inService -> L("Nobody is in right now.")
        HomeLane.toPay -> L("Nothing waiting at the desk.")
        else -> L("Nothing here right now.")
    }
}

enum class HomeLens { everyone, mine }

/** The agenda's state tabs: everything, or one lane. */
enum class HomeLaneFilter {
    all, waiting, inService, toPay;

    val lane: HomeLane?
        get() = when (this) {
            all -> null
            waiting -> HomeLane.waiting
            inService -> HomeLane.inService
            toPay -> HomeLane.toPay
        }

    companion object {
        /** Swift `init(_ lane:)`. */
        fun from(lane: HomeLane?): HomeLaneFilter = when (lane) {
            HomeLane.waiting -> waiting
            HomeLane.inService -> inService
            HomeLane.toPay -> toPay
            else -> all
        }
    }
}

/** A visit and the family's other pets booked with it in the same step of the day: one row. */
data class HomeFoldedVisit(
    val visit: HomeVisit,
    var together: List<HomeVisit>,
) {
    val id: String get() = visit.id
}

object HomeFold {
    private fun triageRank(priority: String?): Int = when (priority) {
        "critical" -> 0
        "urgent" -> 1
        "stable" -> 2
        else -> 3
    }

    /** In a group: the visit under way first, then the longest wait (by triage), then by time. */
    fun sorted(visits: List<HomeVisit>): List<HomeVisit> = visits.sortedWith { left, right ->
        if (left.laneValue.order != right.laneValue.order) return@sortedWith left.laneValue.order.compareTo(right.laneValue.order)
        if (left.laneValue == HomeLane.waiting) {
            val a = triageRank(left.triagePriority)
            val b = triageRank(right.triagePriority)
            if (a != b) return@sortedWith a.compareTo(b)
            return@sortedWith (right.waitingMinutes ?: 0).compareTo(left.waitingMinutes ?: 0)
        }
        (left.startsAt ?: "").compareTo(right.startsAt ?: "")
    }

    fun together(visits: List<HomeVisit>): List<HomeFoldedVisit> {
        val out = mutableListOf<HomeFoldedVisit>()
        val index = HashMap<String, Int>()
        for (visit in visits) {
            val group = visit.group
            if (group == null || group.kind != "household" || visit.laneValue == HomeLane.missed) {
                out.add(HomeFoldedVisit(visit = visit, together = emptyList()))
                continue
            }
            val key = "${group.id}:${visit.laneValue.rawValue}"
            val lead = index[key]
            if (lead != null) {
                out[lead].together = out[lead].together + visit
            } else {
                index[key] = out.size
                out.add(HomeFoldedVisit(visit = visit, together = emptyList()))
            }
        }
        return out
    }
}

/** A service category's name (lib/service-provider-display.ts). */
object HomeServiceName {
    fun label(category: String): String = when (category) {
        "vet" -> L("Veterinary clinic")
        "emergency" -> L("Emergency")
        "groomer" -> L("Grooming")
        "boarding" -> L("Boarding")
        "daycare" -> L("Daycare")
        "sitter" -> L("Pet sitting")
        "walker" -> L("Dog walking")
        "trainer" -> L("Training")
        else -> L("Other")
    }
}

/** SwiftUI `.padding(.top, -x)`: drawn `x` higher, its frame `x` shorter at the top. */
private fun Modifier.homeBoardPullUp(amount: Dp): Modifier = layout { measurable, constraints ->
    val px = amount.roundToPx()
    val placeable = measurable.measure(constraints)
    layout(placeable.width, (placeable.height - px).coerceAtLeast(0)) { placeable.place(0, -px) }
}


private val HomeGroomItem.standaloneLane: HomeLane?
    get() = when (groomStage) {
        "waiting" -> HomeLane.waiting
        "bath", "styling" -> HomeLane.inService
        "ready" -> if (billing in listOf("needs_price", "unpaid")) HomeLane.toPay else HomeLane.inService
        "scheduled" -> HomeLane.upcoming
        "done" -> HomeLane.done
        else -> null
    }

private val HomeHubEntry.scheduleLane: HomeLane?
    get() = when (module) {
        "hospital" -> when (status) {
            "pending" -> HomeLane.waiting
            "admitted" -> HomeLane.inService
            else -> null
        }
        "stays" -> when (status) {
            "checked_in", "leaving" -> HomeLane.inService
            "checked_out" -> HomeLane.done
            "confirmed", "requested" -> HomeLane.upcoming
            else -> null
        }
        "home" -> when (status) {
            "in_progress", "checked_in", "leaving" -> HomeLane.inService
            "done", "checked_out" -> HomeLane.done
            "missed" -> HomeLane.missed
            else -> HomeLane.upcoming
        }
        else -> null
    }
