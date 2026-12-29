package com.pawmiaw.business.money

import android.content.Context
import android.icu.text.RelativeDateTimeFormatter
import android.icu.util.ULocale
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.pawmiaw.business.*
import com.pawmiaw.business.team.LocalLeaveTeamEditor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max

//
//  BillingScreen.kt (iOS BillingScreen.swift)
//
//  Subscription: the plan the business is on and until when, what it holds and how much of it is
//  used, what it costs, and what to do next. During the free days: the days left, that nothing is
//  charged, and the two ways on (stay on the plan, or continue on Free). Plans are chosen and
//  bought in the app (OnboardPlansScreen, PlanPurchase); a plan bought in a store is managed
//  there; one paid on the web keeps its card and its receipts here, and Stripe's pages for the rest.
//

/** A plan state's words and colour (web `statusMeta`). */
private data class CashPlanStatus(val label: String, val state: ProviderState, val short: String, val meaning: String)

/** The notice when the plan needs someone. */
private data class CashPlanNotice(val tone: NoticeCard.Tone, val title: String, val body: String, val action: String?, val payNow: Boolean = false)

/** What the page knows about billing, read by its cards (iOS: the screen's state and computed properties). */
private class CashBillingContext(
    val billing: CashBillingSummary?,
    val billingError: String?,
    val members: Int?,
    /** Paused: on Free they take no place; on a paid plan the server still counts them. */
    val waitingPeople: Int,
    val invitations: Int?,
    val canManage: Boolean,
    val onStripe: Boolean,
    val store: Boolean,
    val switching: String?,
    val offer: PlanOffer?,
    /** Google Play's own prices, by product. */
    val prices: Map<String, String>,
    val openWeb: () -> Unit,
    val openPlans: () -> Unit,
    val openFree: () -> Unit,
    val retry: () -> Unit,
    val switchTo: (ProviderWorkspace) -> Unit,
) {
    /** Our team set the plan up by hand: no card behind it. */
    val byHand: Boolean get() = onStripe && billing != null && !billing.available
    val seatsUsed: Int? get() = members?.let { m -> invitations?.let { m + it } }
}

private const val billingSupportEmail = "contact@pawmiaw.com"

@Composable
fun BillingScreen(modifier: Modifier = Modifier) {
    val workspace = Workspace.shared
    val openURL = rememberOpenURL()
    val scope = rememberCoroutineScope()
    var billing by remember { mutableStateOf<CashBillingSummary?>(null) }
    var billingError by remember { mutableStateOf<String?>(null) }
    var billingLoading by remember { mutableStateOf(false) }
    var members by remember { mutableStateOf<Int?>(null) }
    var waitingPeople by remember { mutableStateOf(0) }
    var invitations by remember { mutableStateOf<Int?>(null) }
    var offer by remember { mutableStateOf<PlanOffer?>(null) }
    var prices by remember { mutableStateOf(emptyMap<String, String>()) }
    var choosingPlan by remember { mutableStateOf(false) }
    var movingToFree by remember { mutableStateOf(false) }
    val leaveTeamEditor = LocalLeaveTeamEditor.current
    var switching by remember { mutableStateOf<String?>(null) }

    val current = workspace.current
    val canView = (current?.canManagePlan ?: false) || workspace.moneyLevel >= MoneyLevel.finances

    suspend fun load() {
        val open = workspace.current
        val allowed = (open?.canManagePlan ?: false) || workspace.moneyLevel >= MoneyLevel.finances
        if (!allowed || open == null) return
        workspace.refresh()
        if (workspace.current?.canManagePlan == true) {
            PlanOffer.readOrNull()?.let {
                offer = it
                prices = PlanPurchase.prices(it)
            }
        }
        // Stripe's card and receipts; a store's plan only says how often it is paid.
        if (workspace.current?.let { PlanAccess.onStripe(it) || PlanAccess.inStore(it) } == true) {
            billingLoading = true
            try {
                billing = API.get("/provider-subscriptions/summary")
                billingError = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                billingError = errorText(failure)
            } finally {
                billingLoading = false
            }
        }
        if (workspace.can(Permission.staffView)) {
            supervisorScope {
                val memberList = async {
                    try {
                        API.get<List<CashMember>>("/provider-workspaces/${open.clinicId}/members")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Throwable) {
                        null
                    }
                }
                val invitationList = async {
                    try {
                        API.get<List<CashInvitation>>("/provider-workspaces/${open.clinicId}/invitations")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Throwable) {
                        null
                    }
                }
                val people = memberList.await()
                val waiting = invitationList.await()
                if (people != null && waiting != null) {
                    val now = Instant.now()
                    waitingPeople = people.count { it.status == "suspended" }
                    members = if (workspace.current?.let(::billingIsFree) == true) people.size - waitingPeople else people.size
                    invitations = waiting.count { it.status == "pending" && (DateText.parse(it.expiresAt) ?: Instant.MIN) > now }
                }
            }
        }
    }

    val context = CashBillingContext(
        billing = billing,
        billingError = billingError,
        members = members,
        waitingPeople = waitingPeople,
        invitations = invitations,
        canManage = current?.canManagePlan ?: workspace.can(Permission.billingManage),
        onStripe = current?.billingProvider == "stripe",
        store = current?.billingProvider == "apple_iap" || current?.billingProvider == "google_play",
        switching = switching,
        offer = offer,
        prices = prices,
        openPlans = { choosingPlan = true },
        openFree = { movingToFree = true },
        // A plan paid on the web changes there: the plan, the card, cancelling or keeping it.
        openWeb = { openURL(APIConfig.webURL("provider/billing").toString()) },
        retry = { scope.launch { load() } },
        switchTo = { entry ->
            leaveTeamEditor {
                switching = entry.clinicId
                workspace.launch {
                    try {
                        workspace.choose(entry)
                    } finally {
                        switching = null
                    }
                }
            }
        },
    )

    providerPage(L("Subscription"), root = true, modifier = modifier) {
        PageScroll(refresh = { load() }) {
            if (!canView) {
                NoAccessState(message = L("Ask the workspace owner for business finances to see the plan."))
            } else if (current != null) {
                BillingContent(current, context)
            } else {
                ModuleHeader(icon = "circle-dollar-sign", title = L("Subscription"), storageKey = "billing")
                EmptyState(systemImage = "building-2", title = L("No workspace is open"), message = L("Open a workspace to see its plan."), panel = true)
            }
        }
        ReloadsOnScope { load() }
    }
    if (choosingPlan && current != null) AppSheet(onDismissRequest = { choosingPlan = false }) {
        OnboardPlansScreen(workspace = current) { choosingPlan = false; scope.launch { load() } }
    }
    if (movingToFree) AppSheet(onDismissRequest = { movingToFree = false }) { ContinueOnFreeSheet { movingToFree = false; scope.launch { load() } } }
}

// MARK: Content

@Composable
private fun BillingContent(w: ProviderWorkspace, ctx: CashBillingContext) {
    val workspace = Workspace.shared
    val openURL = rememberOpenURL()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var paying by remember { mutableStateOf(false) }
    val change = billingChange(w, ctx, context)
    ModuleHeader(icon = "circle-dollar-sign", title = L("Subscription"), storageKey = "billing")
    billingNotice(w, ctx)?.let { notice ->
        NoticeCard(
            tone = notice.tone,
            title = notice.title,
            message = notice.body,
            actionTitle = if (ctx.canManage) notice.action else null,
            actionVariant = if (notice.payNow) ButtonVariant.primary else ButtonVariant.outline,
            isWorking = notice.payNow && paying,
            action = if (!ctx.canManage || notice.action == null) null else if (!notice.payNow) change else ({
                if (!paying) {
                    paying = true
                    scope.launch {
                        try {
                            // A new card pays the bill owed and the renewals (PlanAccess.updateCard).
                            PlanAccess.updateCard(openURL)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Toast.error(e)
                        } finally {
                            paying = false
                        }
                    }
                }
            }),
        )
    }
    // A smaller plan booked for the end of the paid period.
    val pending = PlanAccess.planName(w.planPending)
    if (pending != null) {
        val at = DateText.parse(w.planPendingAt)
        NoticeCard(
            tone = NoticeCard.Tone.info,
            title = if (at != null) LF("The plan changes to %1\$@ on %2\$@", pending, PlanAccess.day(at)) else LF("The plan changes to %@ at the end of the period", pending),
            message = L("Until then everything stays as it is."),
            icon = "repeat",
            actionTitle = if (ctx.canManage && change != null) L("Review@plan") else null,
            action = if (ctx.canManage) change else null,
        )
    }
    FilledGrid(minimum = 420.dp, spacing = 16.dp, stretch = true) {
        BillingPlanCard(w, ctx)
        BillingUsageCard(w, ctx)
    }
    BillingActions(w, ctx)
    BillingIncludes(w)
    if (ctx.onStripe) BillingPayment(w, billingStatusMeta(w.billingStatus), ctx)
    if (ctx.onStripe && !ctx.byHand) BillingReceipts(ctx)
    if (workspace.workspaces.size > 1) BillingWorkspaces(w, ctx)
    AuditHistoryCard(
        entityType = "clinic_billing",
        entityId = w.organizationId,
        title = L("Subscription history"),
        description = L("Every change to the plan, its status, renewal dates and users."),
    )
}

/** Where this plan is changed: the web's page, Google Play's, or the plans here; null for one of the App Store. */
private fun billingChange(w: ProviderWorkspace, ctx: CashBillingContext, context: Context): (() -> Unit)? {
    val phase = PlanAccess.of(w).phase
    return when {
        ctx.onStripe && !ctx.byHand && phase != "locked" -> ctx.openWeb
        PlanAccess.onGooglePlay(w) && phase in listOf("cancel_pending", "payment_retrying") -> ({ PlanPurchase.manage(context) })
        PlanAccess.onAppStore(w) && phase != "locked" -> null
        else -> ctx.openPlans
    }
}

// MARK: The plan

private fun billingHue(plan: String?): Hue = PlanCatalog.entry(plan)?.hue ?: Hue.butter
private fun billingIcon(plan: String?): String = PlanCatalog.entry(plan)?.icon ?: "store"

@Composable
private fun BillingPlanCard(w: ProviderWorkspace, ctx: CashBillingContext) {
    val phase = PlanAccess.of(w).phase
    val hue = billingHue(w.plan)
    val left = PlanAccess.trialDaysLeft(w)
    Column(
        Modifier.fillMaxWidth().background(Theme.wash(hue.color, 32.0), RoundedCornerShape(Theme.cardRadius)).padding(20.dp).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).background(Theme.surface, RoundedCornerShape(Theme.chipRadius)), contentAlignment = Alignment.Center) {
                Glyph(billingIcon(w.plan), 26.dp, tint = hue.ink)
            }
            Column(Modifier.weight(1f)) {
                Text(PlanAccess.planName(w.plan) ?: L("No plan yet"), style = Theme.heading(28), color = Theme.inkStrong)
                Text(
                    left?.let { LP(it, "%d day left", "%d days left") } ?: if (billingIsFree(w)) L(PlanCatalog.freePlan.summary) else billingStatusMeta(w.billingStatus).label,
                    style = Theme.text(16, FontWeight.SemiBold), color = Theme.inkMuted,
                )
            }
        }
        if (left != null && !ctx.byHand) {
            val days = max(ctx.offer?.trial?.days ?: 7, left)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(days) { day ->
                    Box(Modifier.weight(1f).height(10.dp).background(if (day < days - left) Theme.blue else Theme.surface, CapsuleShape))
                }
            }
        }
        Text(billingSentence(w, phase), style = Theme.text(16), color = Theme.inkStrong)
    }
}

/** Until when, and what happens then. */
private fun billingSentence(w: ProviderWorkspace, phase: String?): String {
    // The server keeps a phase up to 48 h past its date; one already past is left out.
    val until = PlanAccess.of(w).until?.takeIf { PlanAccess.isAhead(it) }?.let { PlanAccess.day(it) }
    return when (phase) {
        "free" -> L("No end date, and nothing to pay.")
        "trial" -> until?.let { LF("Free until %@. Nothing is charged.", it) } ?: L("Nothing is charged.")
        "payment_retrying" -> L("The last payment didn’t go through. Everything stays open while it is tried again.")
        "cancel_pending" -> until?.let { LF("It ends on %@ and won’t renew. Nothing is deleted.", it) } ?: L("It won’t renew. Nothing is deleted.")
        "locked" -> L("Paused. Nothing was deleted.")
        else -> until?.let { LF("Everything is open. It renews on %@.", it) } ?: L("Everything is open.")
    }
}

// MARK: What it holds, and what it costs

private class BillingUse(val icon: String, val hue: Hue, val title: String, val value: String, val detail: String? = null, val open: (() -> Unit)? = null)

@Composable
private fun BillingUsageCard(w: ProviderWorkspace, ctx: CashBillingContext) {
    val workspace = Workspace.shared
    val nav = LocalNavigator.current
    val entry = PlanCatalog.entry(w.plan)
    val seats = w.seatLimit ?: entry?.seats ?: 1
    val places = w.locationLimit ?: entry?.locations ?: 1
    val used = ctx.seatsUsed
    val waiting = ctx.invitations ?: 0
    val locale = appLocale
    val rows = buildList {
        add(
            BillingUse(
                "users-round", Hue.sky, L("People"), used?.let { LF("%1\$d of %2\$d", it, seats) } ?: LP(seats, "%d person", "%d people"),
                detail = if (ctx.waitingPeople > 0) LP(ctx.waitingPeople, "%d person is paused", "%d people are paused") else if ((used ?: 0) >= seats && seats > 1) L("Every place is taken. Invitations count too.") else if (waiting > 0) LP(waiting, "%d invitation waiting", "%d invitations waiting") else null,
                open = if (workspace.can(Permission.staffView)) ({ nav.push(ProviderRoute.section(ProviderSection.staff)) }) else null,
            ),
        )
        add(BillingUse("map-pin", Hue.mint, L("Locations"), LF("%1\$d of %2\$d", max(1, workspace.activeLocations.size), places)))
        val storage = ctx.offer?.storage
        val room = storage?.limitBytes
        if (storage != null && room != null) {
            add(
                BillingUse(
                    "folder", Hue.butter, L("Files"), LF("%1\$@ of %2\$@", PlanLimit.bytes(storage.usedBytes, locale), PlanLimit.bytes(room, locale)),
                    detail = if (storage.nearlyFull) L("Almost full") else null,
                    open = { PlanLimitCenter.show(PlanLimit(code = "storage_limit_reached", plan = w.plan, limit = room, current = storage.usedBytes)) },
                ),
            )
        }
        billingCost(w, entry, ctx)?.let { add(it) }
        if (ctx.canManage && w.role == "owner" && PlanAccess.of(w).phase == "trial" && !ctx.byHand && !ctx.store) {
            add(BillingUse("repeat", Hue.grey, L("Continue on Free"), L("Nothing is deleted"), open = ctx.openFree))
        }
    }
    ListCard {
        rows.forEachIndexed { index, row ->
            if (index > 0) RowDivider()
            val open = row.open
            Row(
                Modifier.fillMaxWidth().then(if (open != null) Modifier.plainButton(onClick = open) else Modifier.semantics(mergeDescendants = true) {})
                    .heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FormMark(row.icon, hue = row.hue, size = 44.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(row.title, style = Theme.heading(17), color = Theme.inkStrong)
                    Text(row.value, style = Theme.text(15), color = Theme.inkSoft)
                    row.detail?.let { Text(it, style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkMuted) }
                }
                if (open != null) Glyph("chevron-right", 18.dp, tint = Theme.inkSoft)
            }
        }
    }
}

private fun billingCost(w: ProviderWorkspace, entry: PlanCatalogEntry?, ctx: CashBillingContext): BillingUse? {
    if (entry == null || ctx.byHand) return null
    val cycle = PlanCycle.entries.firstOrNull { it.rawValue == ctx.billing?.billingCycle } ?: PlanCycle.monthly
    // A store writes its own price on its page; here it is Google Play's when it is the one paid.
    val shown = if (PlanAccess.onAppStore(w)) null else ctx.offer?.product(entry.plan, cycle)?.let { ctx.prices[it.playId] }
    val price = shown ?: (PlanCatalog.usd(entry.price(cycle)) + " USD")
    val value = if (cycle == PlanCycle.annual) LF("%@ a year", price) else LF("%@ a month", price)
    return when {
        PlanAccess.onGooglePlay(w) -> BillingUse("credit-card", Hue.peach, L("Paid on Google Play"), value)
        PlanAccess.onAppStore(w) -> BillingUse("credit-card", Hue.peach, L("Paid in the App Store"), value, L("Change it or cancel it there, on the iPhone that bought it."))
        ctx.onStripe -> // What the web charges can differ from the list (an earlier price, add-ons): the next charge says it below.
            BillingUse("credit-card", Hue.peach, L("Paid on the web"), if (cycle == PlanCycle.annual) L("Annual") else L("Monthly"))
        PlanAccess.of(w).phase == "trial" -> BillingUse("credit-card", Hue.peach, LF("To stay on %@", entry.name), value)
        else -> null
    }
}

// MARK: What to do next

@Composable
private fun BillingActions(w: ProviderWorkspace, ctx: CashBillingContext) {
    val context = LocalContext.current
    val phase = PlanAccess.of(w).phase
    val trial = ctx.offer?.freeDays
    when {
        !ctx.canManage -> Text(L("Only the workspace owner can change or cancel the plan. You can see everything here."), style = Theme.text(14), color = Theme.inkSoft)
        ctx.onStripe && !ctx.byHand && phase != "locked" ->
            PMButton(L("Manage plan on the web"), systemImage = "external-link", variant = ButtonVariant.outline, fullWidth = true) { ctx.openWeb() }
        PlanAccess.onGooglePlay(w) && phase != "locked" -> FilledGrid(minimum = 260.dp) {
            PMButton(L("Change plan"), systemImage = "repeat", fullWidth = true) { ctx.openPlans() }
            PMButton(L("Manage in Google Play"), systemImage = "smartphone", variant = ButtonVariant.outline, fullWidth = true) { PlanPurchase.manage(context) }
        }
        !ctx.store || phase == "locked" -> {
            val name = PlanAccess.planName(w.plan)
            PMButton(
                when {
                    trial != null -> LF("Try a plan %d days free", trial.days)
                    phase == "trial" && !ctx.byHand && name != null -> LF("Stay on %@", name)
                    else -> L("Choose a plan")
                },
                systemImage = "sparkles", fullWidth = true,
            ) { ctx.openPlans() }
        }
    }
}

@Composable
private fun BillingIncludes(w: ProviderWorkspace) {
    val mine = PlanCatalog.entry(w.plan)?.highlights ?: PlanCatalog.freePlan.highlights
    ListCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(L("What you have"), style = Theme.heading(20), color = Theme.inkStrong)
            FilledGrid(minimum = 280.dp, spacing = 10.dp) { (mine + PlanCatalog.everyPlanIncludes).forEach { PlanPoints(listOf(L(it)), size = 15) } }
        }
    }
}

// MARK: Payment

@Composable
private fun BillingPayment(w: ProviderWorkspace, status: CashPlanStatus, ctx: CashBillingContext) {
    val openURL = rememberOpenURL()
    val next = billingNextEvent(w, ctx)
    val paymentProblem = w.billingStatus == "grace_period" || w.billingStatus == "past_due"
    val cancellable = ctx.canManage && ctx.onStripe && !ctx.byHand && (w.billingStatus ?: "") in listOf("trialing", "active", "grace_period", "past_due")
    val soft = Theme.inkSoft
    ListCard {
        BillingPanelTitle(
            "credit-card",
            L("Payment"),
            if (ctx.byHand) L("Our team set this plan up for you. There is no card on file and nothing to pay here.")
            else if (ctx.onStripe) L("Payments are handled by Stripe. PawMiaw never sees your card.") else null,
        )
        RowDivider()
        BillingDetailRow("sparkles", status.state.color, L("Status")) {
            StatusChip(text = status.label, state = status.state)
            BillingRowDetail(status.meaning)
        }
        RowDivider()
        BillingDetailRow("calendar-clock", Theme.mango, next.first) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(next.second?.let { billingLongDate(it) } ?: "—") }
                    next.second?.let { withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = soft)) { append(" · ${billingRelativeDays(it)}") } }
                },
                style = Theme.text(16),
                color = Theme.inkStrong,
            )
            ctx.billing?.nextCharge?.let { charge ->
                Text(LF("%@ will be charged", cashMoney(charge.amount, charge.currency.uppercase())), style = Theme.text(16, FontWeight.Bold).monospacedDigit(), color = Theme.inkStrong)
            }
            BillingRowDetail(next.third)
        }
        RowDivider()
        BillingDetailRow("circle-dollar-sign", Theme.aqua, if (ctx.byHand) L("Set up by") else L("Billed through")) {
            BillingRowValue(if (ctx.byHand) L("The PawMiaw team") else "Stripe")
            BillingRowDetail(if (ctx.byHand) L("Not paid with a card. To change or end it, write to us.") else L("The card and cancelling are handled on Stripe’s secure page."))
        }
        if (ctx.onStripe && !ctx.byHand) {
            RowDivider()
            BillingCardRow(paymentProblem, ctx)
        }
        val failed = ctx.billingError
        if (failed != null && ctx.billing == null) {
            RowDivider()
            Row(
                Modifier.fillMaxWidth().padding(16.dp).semantics { stateDescription = failed },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(L("Could not load the receipts."), modifier = Modifier.weight(1f), style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkStrong)
                PMButton(L("Try again"), variant = ButtonVariant.outline, size = ButtonSize.compact) { ctx.retry() }
            }
        }
        if (cancellable) {
            BillingFooterStrip {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (w.billingStatus == "trialing") L("Not for you? Cancel before the trial ends and pay nothing.") else L("No longer need it? You keep access until the paid time ends."),
                        style = Theme.text(14),
                        color = Theme.inkSoft,
                    )
                    PMButton(
                        if (w.billingStatus == "trialing") L("Cancel trial") else L("Cancel plan"),
                        variant = ButtonVariant.destructive,
                        size = ButtonSize.compact,
                        fullWidth = true,
                    ) { ctx.openWeb() }
                }
            }
        } else if (ctx.byHand && ctx.canManage) {
            val blue = Theme.blue
            BillingFooterStrip {
                CompositionLocalProvider(LocalContentColor provides Theme.inkSoft) {
                    Row(
                        Modifier.plainButton { openURL("mailto:$billingSupportEmail") },
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Glyph("mail", 16.dp, modifier = Modifier.padding(top = 2.dp))
                        Text(
                            buildAnnotatedString {
                                append(L("To change or end this plan, write to"))
                                append(" ")
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = blue)) { append(billingSupportEmail) }
                            },
                            style = Theme.text(14),
                            color = Theme.inkSoft,
                        )
                    }
                }
            }
        } else if (!ctx.canManage && w.billingProvider != null) {
            BillingFooterStrip {
                CompositionLocalProvider(LocalContentColor provides Theme.inkSoft) {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Glyph("lock", 16.dp, modifier = Modifier.padding(top = 2.dp))
                        Text(
                            if (ctx.onStripe) L("Only the workspace owner can change the plan, update the card or cancel. You can see everything here.")
                            else L("Only the workspace owner can change or cancel the plan. You can see everything here."),
                            style = Theme.text(14),
                            color = Theme.inkSoft,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BillingCardRow(paymentProblem: Boolean, ctx: CashBillingContext) {
    val card = ctx.billing?.card
    val month = card?.expMonth
    val year = card?.expYear
    val expiry = if (month != null && year != null) String.format(Locale.US, "%02d/%02d", month, year % 100) else null
    val expired = if (month != null && year != null) {
        // The first day of the month after the card's last one, on the business's calendar.
        val firstAfter = runCatching { LocalDate.of(year, 1, 1).plusMonths(month.toLong()).atStartOfDay(Workspace.shared.timeZone).toInstant() }.getOrNull()
        firstAfter?.let { it <= Instant.now() } ?: false
    } else {
        false
    }
    val name = card?.last4?.let { last4 ->
        listOfNotNull(card.brand?.split(" ")?.joinToString(" ") { word -> word.lowercase().replaceFirstChar { it.titlecase(Locale.getDefault()) } }, "···· $last4").joinToString(" ")
    }
    val tail = if (name != null) expiry?.let { " · " + if (expired) LF("Expired %@", it) else LF("Expires %@", it) } ?: "" else ""
    val tailInk = if (expired) Theme.destructive else Theme.inkSoft
    BillingDetailRow(
        "credit-card", Theme.lime, L("Payment method"),
        action = if (ctx.canManage) ({
            PMButton(L("Update card"), systemImage = "credit-card", variant = if (paymentProblem) ButtonVariant.primary else ButtonVariant.outline, size = ButtonSize.compact) { ctx.openWeb() }
        }) else null,
    ) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(name ?: L("Card saved in Stripe")) }
                withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = tailInk)) { append(tail) }
            },
            style = Theme.text(16),
            color = Theme.inkStrong,
        )
        BillingRowDetail(
            if (paymentProblem) L("The last charge failed on this card.")
            else if (expired) L("This card has expired. Update it before the next charge.")
            else L("The card Stripe charges for each renewal."),
        )
    }
}

// MARK: Receipts

@Composable
private fun BillingReceipts(ctx: CashBillingContext) {
    ListCard {
        BillingPanelTitle("receipt-text", L("Receipts"), L("What PawMiaw has charged for this plan. Open one or download it as a PDF."), accent = Hue.sky.color)
        RowDivider()
        val billing = ctx.billing
        if (billing != null) {
            if (billing.receipts.isEmpty()) {
                Text(
                    if (billing.reachable) L("No receipts yet. The first one arrives with the first charge.") else L("Stripe did not answer just now, so the receipts can’t be shown. Try again in a moment."),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                    style = Theme.text(14),
                    color = Theme.inkSoft,
                )
            } else {
                billing.receipts.forEachIndexed { index, receipt ->
                    if (index > 0) RowDivider()
                    BillingReceiptRow(receipt)
                }
                BillingFooterStrip {
                    Text(
                        LP(billing.receipts.size, "%d receipt", "%d receipts, the most recent first") + (if (billing.reachable) "" else " · " + L("Stripe did not answer everything; some may be missing.")),
                        style = Theme.text(12, FontWeight.SemiBold),
                        color = Theme.inkSoft,
                    )
                }
            }
        } else if (ctx.billingError != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(L("Could not load the receipts."), modifier = Modifier.weight(1f), style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkStrong)
                PMButton(L("Try again"), variant = ButtonVariant.outline, size = ButtonSize.compact) { ctx.retry() }
            }
        } else {
            Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Theme.inkSoft, strokeWidth = 2.dp)
            }
        }
    }
}

@Composable
private fun BillingReceiptRow(receipt: CashBillingSummary.Receipt) {
    val openURL = rememberOpenURL()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(billingLongDate(receipt.date), style = Theme.text(16, FontWeight.Bold), color = Theme.inkStrong)
                Text(receipt.number ?: L("Receipt"), style = Theme.text(14), color = Theme.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(cashMoney(receipt.amount, receipt.currency.uppercase()), style = Theme.text(16, FontWeight.Bold).monospacedDigit(), color = Theme.inkStrong)
                StatusChip(text = billingReceiptStatus(receipt.status), state = billingReceiptState(receipt.status))
            }
        }
        val url = receipt.url.nonEmpty
        val pdf = receipt.pdfUrl.nonEmpty
        if (url != null || pdf != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (url != null) {
                    PMButton(
                        if (receipt.status == "open") L("Pay") else L("Open@link"),
                        systemImage = "external-link",
                        variant = if (receipt.status == "open") ButtonVariant.primary else ButtonVariant.outline,
                        size = ButtonSize.compact,
                        fullWidth = true,
                        modifier = Modifier.weight(1f),
                    ) { openURL(url) }
                }
                if (pdf != null) {
                    PMButton(L("PDF"), systemImage = "download", variant = ButtonVariant.outline, size = ButtonSize.compact, fullWidth = true, modifier = Modifier.weight(1f)) { openURL(pdf) }
                }
            }
        }
    }
}

// MARK: Workspaces

@Composable
private fun BillingWorkspaces(w: ProviderWorkspace, ctx: CashBillingContext) {
    val workspace = Workspace.shared
    ListCard {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(L("Your workspaces"), style = Theme.heading(20), color = Theme.inkStrong)
                Text(L("Each one has its own plan. Switching changes which one opens on this device."), style = Theme.text(14), color = Theme.inkSoft)
            }
            Box(
                Modifier.defaultMinSize(minWidth = 28.dp, minHeight = 28.dp).background(Theme.blue, CapsuleShape).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("${workspace.workspaces.size}", style = Theme.text(14, FontWeight.Bold), color = Theme.onBlue)
            }
        }
        for (entry in workspace.workspaces) {
            RowDivider()
            val entryStatus = billingStatusMeta(entry.billingStatus)
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).background(Theme.wash(billingHue(entry.plan).color, 55.0), CircleShape), contentAlignment = Alignment.Center) {
                        Text(entry.name.trim().take(1).uppercase(), style = Theme.heading(18), color = Theme.inkOnBright)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(entry.name, style = Theme.text(16, FontWeight.Bold), color = Theme.inkStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${WorkspaceRole.label(entry.role)} · ${PlanAccess.planName(entry.plan) ?: L("No plan yet")}", style = Theme.text(14), color = Theme.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    StatusChip(text = entryStatus.label, state = entryStatus.state)
                }
                if (entry.clinicId == w.clinicId) {
                    CompositionLocalProvider(LocalContentColor provides Theme.blue) {
                        Row(Modifier.height(40.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Glyph("check", 16.dp)
                            Text(L("Open now"), style = Theme.text(14, FontWeight.Bold), color = Theme.blue)
                        }
                    }
                } else {
                    PMButton(
                        L("Switch to it"),
                        systemImage = "repeat",
                        variant = ButtonVariant.outline,
                        size = ButtonSize.compact,
                        isWorking = ctx.switching == entry.clinicId,
                        enabled = ctx.switching == null,
                    ) { ctx.switchTo(entry) }
                }
            }
        }
    }
}

// MARK: Pieces of the cards

/** A card's title (web `PanelTitle`): a 40 badge, the title in Fredoka 20, one line. */
@Composable
private fun BillingPanelTitle(icon: String, title: String, hint: String?, accent: Color = Theme.aqua) {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconBadge(icon = icon, accent = accent, size = 40.dp, iconSize = 20.dp, ink = IconBadge.Ink.strong)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme.heading(20), color = Theme.inkStrong)
            if (hint != null) Text(hint, style = Theme.text(14), color = Theme.inkSoft)
        }
    }
}

/** One fact about billing (web `DetailRow`): a 32 badge, the label as an eyebrow, the value; the action under it. */
@Composable
private fun BillingDetailRow(icon: String, accent: Color, label: String, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(icon = icon, accent = accent, size = 32.dp, iconSize = 16.dp, ink = IconBadge.Ink.strong)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label.uppercase(), style = brandText(10.9, FontWeight.ExtraBold).tracking(1.31), color = Theme.inkSoft)
                content()
            }
        }
        action?.invoke()
    }
}

@Composable
private fun BillingRowValue(text: String) {
    Text(text, style = Theme.text(16, FontWeight.Bold), color = Theme.inkStrong)
}

@Composable
private fun BillingRowDetail(text: String) {
    Text(text, style = Theme.text(14), color = Theme.inkSoft)
}

/** The muted strip at a card's foot (web: the cancel row, the receipts count). */
@Composable
private fun BillingFooterStrip(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        RowDivider()
        Box(Modifier.fillMaxWidth().background(Theme.surfaceMuted).padding(horizontal = 16.dp, vertical = 12.dp)) { content() }
    }
}

// MARK: Words

private fun billingStatusMeta(status: String?): CashPlanStatus = when (status) {
    "trialing" -> CashPlanStatus(L("Free trial"), ProviderState.upcoming, L("Nothing charged yet"), L("Everything is open. Nothing has been charged yet."))
    "active" -> CashPlanStatus(L("Active"), ProviderState.done, L("Renews on its own"), L("Everything is open and the plan renews on its own."))
    "grace_period" -> CashPlanStatus(L("Payment issue"), ProviderState.waiting, L("The card needs updating"), L("The last charge failed. The workspace stays open while it is retried."))
    "past_due" -> CashPlanStatus(L("Payment failed"), ProviderState.problem, L("The card needs updating"), L("The last charge failed. Update the card to keep the workspace open."))
    "canceled" -> CashPlanStatus(L("Canceled@plan"), ProviderState.closed, L("Won’t renew"), L("It will not renew. The team keeps access until the paid time ends."))
    "expired" -> CashPlanStatus(L("Ended"), ProviderState.closed, L("Choose a plan to reopen"), L("The plan ended. Choose one again to reopen the workspace."))
    "free" -> CashPlanStatus(L("Free@plan"), ProviderState.done, L("No charges"), L("Open with no end date. Nothing is charged."))
    else -> CashPlanStatus(L("No plan"), ProviderState.closed, L("Choose a plan to start"), L("Choose a plan to open the provider tools."))
}

/** The next event's label, its day and what it means. */
private fun billingNextEvent(w: ProviderWorkspace, ctx: CashBillingContext): Triple<String, String?, String> = when (w.billingStatus) {
    "trialing" -> if (ctx.byHand) {
        Triple(L("Free days end"), w.trialEndsAt ?: w.currentPeriodEndsAt, L("Nothing is charged. After this day the workspace closes until a plan is chosen; nothing is deleted."))
    } else if (w.billingHasPaymentMethod == false) {
        // No card yet: nothing is charged when the free days end.
        Triple(L("Free days end"), w.trialEndsAt ?: w.currentPeriodEndsAt, L("There is no card, so nothing is charged when the free days end."))
    } else {
        Triple(L("First charge"), w.trialEndsAt ?: w.currentPeriodEndsAt, L("When the free days end, Stripe charges the card you added."))
    }
    "active" -> Triple(L("Renews"), w.currentPeriodEndsAt, L("The plan renews and is charged on this day."))
    "grace_period", "past_due" -> Triple(L("Payment due"), w.currentPeriodEndsAt, L("Update the card so the next retry goes through."))
    "canceled" -> Triple(L("Access ends"), w.currentPeriodEndsAt, L("No more charges. The team can use the workspace until this day."))
    "expired" -> Triple(L("Ended"), w.currentPeriodEndsAt, L("The workspace is closed until a plan is chosen again."))
    "free" -> Triple(L("Next charge"), null, L("No charges"))
    else -> Triple(L("Next charge"), null, L("Starts when a plan is chosen."))
}

/** The Free plan (`billingStatus` or `access.phase` "free"): open with no end date, nothing charged. */
private fun billingIsFree(w: ProviderWorkspace): Boolean =
    w.billingStatus == "free" || w.plan == "free" || w.access?.phase == "free"

/** "9 de octubre de 2026". */
private fun billingLongDate(iso: String?): String {
    val date = DateText.parse(iso) ?: return "—"
    return DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(appLocale).withZone(ZoneId.systemDefault()).format(date)
}

/** "en 14 días", "mañana", "hace 3 días". */
private fun billingRelativeDays(iso: String?): String {
    val date = DateText.parse(iso) ?: return ""
    val zone = ZoneId.systemDefault()
    val days = ChronoUnit.DAYS.between(LocalDate.now(zone), date.atZone(zone).toLocalDate()).toInt()
    val formatter = RelativeDateTimeFormatter.getInstance(ULocale.forLocale(appLocale))
    val named: String? = when (days) {
        0 -> formatter.format(RelativeDateTimeFormatter.Direction.THIS, RelativeDateTimeFormatter.AbsoluteUnit.DAY)
        1 -> formatter.format(RelativeDateTimeFormatter.Direction.NEXT, RelativeDateTimeFormatter.AbsoluteUnit.DAY)
        -1 -> formatter.format(RelativeDateTimeFormatter.Direction.LAST, RelativeDateTimeFormatter.AbsoluteUnit.DAY)
        2 -> formatter.format(RelativeDateTimeFormatter.Direction.NEXT_2, RelativeDateTimeFormatter.AbsoluteUnit.DAY)
        -2 -> formatter.format(RelativeDateTimeFormatter.Direction.LAST_2, RelativeDateTimeFormatter.AbsoluteUnit.DAY)
        else -> null
    }
    if (!named.isNullOrEmpty()) return named
    return if (days >= 0) {
        formatter.format(days.toDouble(), RelativeDateTimeFormatter.Direction.NEXT, RelativeDateTimeFormatter.RelativeUnit.DAYS)
    } else {
        formatter.format((-days).toDouble(), RelativeDateTimeFormatter.Direction.LAST, RelativeDateTimeFormatter.RelativeUnit.DAYS)
    }
}

private fun billingReceiptStatus(status: String): String = when (status) {
    "paid" -> L("Paid@status")
    "open" -> L("To pay")
    "void" -> L("Voided")
    "uncollectible" -> L("Not collected")
    "draft" -> L("Draft")
    else -> status
}

private fun billingReceiptState(status: String): ProviderState = when (status) {
    "paid" -> ProviderState.done
    "open" -> ProviderState.waiting
    "uncollectible" -> ProviderState.problem
    "draft" -> ProviderState.upcoming
    else -> ProviderState.closed
}

/** The notice when the plan needs someone, read from the server's `access` (PlanAccess). */
private fun billingNotice(w: ProviderWorkspace, ctx: CashBillingContext): CashPlanNotice? {
    val r = PlanAccess.of(w)
    // The server keeps a phase up to 48 h past its date; one already past is left out.
    val until = r.until?.takeIf { PlanAccess.isAhead(it) }?.let { PlanAccess.day(it) }
    if (r.locked) return when (r.reason) {
        null, "never_paid" -> CashPlanNotice(
            NoticeCard.Tone.info, L("This workspace has no plan yet"),
            if (ctx.canManage) L("Choose a plan to open the provider tools.") else L("The workspace owner needs to choose a plan before the team can use the provider tools."),
            L("Choose a plan"),
        )
        "payment_failed" -> {
            val pays = ctx.onStripe && PlanAccess.paysNow(w)
            CashPlanNotice(
                NoticeCard.Tone.problem, PlanAccess.lockedTitle(w).orEmpty(),
                if (ctx.canManage) PlanAccess.lockedText(w).orEmpty() else L("The business is paused until the workspace owner pays the plan. Nothing was deleted."),
                if (pays) L("Update card and pay") else L("Choose a plan"), payNow = pays,
            )
        }
        else -> CashPlanNotice(
            NoticeCard.Tone.warning, PlanAccess.lockedTitle(w) ?: L("This plan has ended"),
            if (ctx.canManage) PlanAccess.lockedText(w).orEmpty() else L("Nothing was deleted. The workspace owner can choose a plan again to reopen the workspace for your team."),
            L("Choose a plan"),
        )
    }
    return when (r.phase) {
        "payment_retrying" -> CashPlanNotice(
            NoticeCard.Tone.warning, L("The last payment didn’t go through"),
            listOfNotNull(
                if (ctx.store) LF("Update how you pay in %@ so your team keeps access.", PlanAccess.storeName(w))
                else if (ctx.canManage) L("The workspace stays open while Stripe tries again. Update the card so your team keeps access.")
                else L("The workspace stays open while Stripe tries again. Ask the workspace owner to update the card."),
                until?.let { LF("If it isn’t paid by %@, the workspace pauses.", it) },
            ).joinToString(" "),
            if (ctx.onStripe) L("Update card and pay") else if (PlanAccess.onGooglePlay(w)) L("Open Google Play") else null,
            payNow = ctx.onStripe,
        )
        "cancel_pending" -> CashPlanNotice(
            NoticeCard.Tone.warning, until?.let { LF("Your plan ends on %@", it) } ?: L("This plan has ended"),
            if (ctx.canManage) L("Everything stays open until then, and nothing is deleted. Changed your mind? Keep your plan and it renews as before.")
            else L("Everything stays open until then, and nothing is deleted. Only the workspace owner can keep the plan."),
            if (ctx.onStripe || PlanAccess.onGooglePlay(w)) L("Keep my plan") else null,
        )
        else -> null
    }
}
