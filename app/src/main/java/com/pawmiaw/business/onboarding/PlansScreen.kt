package com.pawmiaw.business

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pawmiaw.business.money.CashBillingSummary
import com.revenuecat.purchases.Offering
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement

//
//  The plans (iOS PlansScreen.swift): Free, Starter, Business and Clínica as tiles, one picked, and
//  one button. Someone who still has their free days starts them on the plan picked (our server
//  gives them, no card); anyone else sees that plan's paywall (PlanPaywall), or, with none published,
//  buys it from here on Google Play (PlanPurchase). A plan bought in the
//  App Store, or paid on the web, is changed where it is paid.
//
//  A sheet from the ready page, the paused screen, Subscription, Home's banners and the limits; the
//  whole page for a business that never had a plan.
//

@Composable
fun OnboardPlansScreen(
    /** The business, or null for someone who has none yet (it is made with the plan). */
    workspace: ProviderWorkspace?,
    modifier: Modifier = Modifier,
    /** The plan marked when it opens: a key of PlanCatalog, or "free". */
    picks: String? = null,
    /** The last page's button; the ready page goes to Home. */
    doneTitle: String = L("Done"),
    /** "Invite your team" on the last page (the ready page's). */
    onInvite: (() -> Unit)? = null,
    /** Presented as a sheet: the way out, instead of the account buttons. `true` once a plan started. */
    onClose: ((changed: Boolean) -> Unit)? = null,
) {
    val store = Workspace.shared
    val openURL = rememberOpenURL()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val creates = workspace == null
    val phase = workspace?.let { PlanAccess.of(it).phase ?: if (PlanAccess.of(it).open) null else "locked" }
    val cycle = rememberSaveable { mutableStateOf(PlanCycle.monthly) }
    /** How often the plan running is paid. */
    var paidCycle by remember { mutableStateOf<PlanCycle?>(null) }
    /** A plan's key, or "free". */
    var chosen by rememberSaveable {
        mutableStateOf(picks ?: PlanCatalog.entry(workspace?.plan)?.key?.takeIf { phase != "locked" } ?: PlanCatalog.featuredKey)
    }
    var offer by remember { mutableStateOf(PlanOffer.known(creates)) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var prices by remember { mutableStateOf(emptyMap<String, String>()) }
    var working by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    /** Paid, and not opened yet: "Check again". */
    var settling by remember { mutableStateOf(false) }
    var movingToFree by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<PlanDone?>(null) }
    /** The plans' paywalls, by key. Empty until they are published. */
    var paywalls by remember { mutableStateOf(emptyMap<String, Offering>()) }
    var paywall by remember { mutableStateOf<PlanCatalogEntry?>(null) }

    // Only the owner or whoever manages billing buys the plan.
    val canChoose = workspace?.let { PlanAccess.managesPlan(it) } ?: true
    val isFree = chosen == "free"
    val plan = PlanCatalog.plans.firstOrNull { it.key == chosen }
    /** A plan being paid: Free waits until it ends. */
    val pays = phase in listOf("active", "payment_retrying", "cancel_pending")
    val onStripe = pays && workspace?.billingProvider == "stripe"
    val trial = offer?.freeDays
    // The month or the year is chosen on the paywall.
    val choosesOnPaywall = trial == null && PlanCatalog.plans.all { it.key in paywalls }

    suspend fun load() {
        try {
            val read = PlanOffer.read(creates)
            offer = read
            loadError = null
            if (pays && paidCycle == null) {
                val summary = try {
                    API.get<CashBillingSummary>("/provider-subscriptions/summary")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                PlanCycle.entries.firstOrNull { it.rawValue == summary?.billingCycle }?.let { paidCycle = it; cycle.value = it }
            }
            prices = PlanPurchase.prices(read)
            if (canChoose && !onStripe && read.freeDays == null && workspace != null) {
                paywalls = PlanPurchase.paywalls(read, workspace.organizationId)
                if (PlanCatalog.plans.all { it.key in paywalls }) cycle.value = PlanCycle.monthly
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = errorText(e)
        }
    }
    LaunchedEffect(Unit) { load() }

    /** The plan changed: the workspace is read again, and this closes. */
    fun readAgain() {
        done = null
        store.launch {
            store.load(showLoading = false)?.let { Toast.error(it) }
            announceDataChanged()
        }
    }
    // Swiped away on the last page: the plan already changed.
    DisposableEffect(Unit) { onDispose { if (done != null) readAgain() } }

    val finished = done
    if (finished != null) {
        CompositionLocalProvider(LocalModalAsPage provides (onClose == null)) {
            PlanDonePage(
                finished, modifier, doneTitle = if (onClose == null) L("Continue") else doneTitle,
                linkTitle = if (onInvite != null) L("Invite your team") else null, onLink = onInvite?.let { invite -> { done = null; invite() } },
            ) {
                readAgain()
                onClose?.invoke(true)
            }
        }
        return
    }

    fun price(entry: PlanCatalogEntry): String? = offer?.product(entry.plan, entry.sold(cycle.value))?.let { prices[it.playId] }
    fun per(text: String, cycle: PlanCycle) = if (cycle == PlanCycle.annual) LF("%@ a year", text) else LF("%@ a month", text)

    // Google Play changes to a smaller plan, or to another cycle, when the paid time ends.
    fun waitsForRenewal(entry: PlanCatalogEntry): Boolean {
        val now = PlanCatalog.entry(workspace?.plan)
        return pays && now != null && entry.seats <= now.seats
    }

    fun run(action: suspend () -> Unit) {
        if (working) return
        working = true
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.error(e)
                // The free days or Free were used meanwhile: the page says what is left.
                PlanOffer.readOrNull(creates)?.let { offer = it }
            } finally {
                working = false
            }
        }
    }

    fun buy(entry: PlanCatalogEntry, paid: PlanCycle) {
        val known = offer ?: return
        run {
            when (PlanPurchase.buy(context.findActivity(), entry, entry.sold(paid), known, creates, waitsForRenewal(entry))) {
                PlanPurchase.Outcome.bought -> if (waitsForRenewal(entry)) {
                    Toast.show(LF("Your plan changes to %@ on the next renewal.", entry.name))
                    store.load(showLoading = false)
                    onClose?.invoke(true)
                } else done = PlanDone.Bought(entry.plan)
                PlanPurchase.Outcome.settling -> settling = true
                PlanPurchase.Outcome.waiting -> Toast.show(L("Google Play is waiting for your payment. Your plan opens as soon as it arrives."))
                PlanPurchase.Outcome.cancelled -> Unit
            }
        }
    }

    fun start() {
        if (offer == null) return
        when {
            isFree && workspace != null -> movingToFree = true
            isFree -> run {
                API.post<JsonElement>("/provider-subscriptions/free", mapOf("newWorkspace" to true))
                store.load(showLoading = false)?.let { throw it }
                onClose?.invoke(true)
            }
            plan == null -> Unit
            trial != null -> run {
                val started = PlanOffer.startTrial(plan.plan, creates)
                done = PlanDone.Trial(plan.plan, DateText.parse(started.trialEndsAt), trial.days)
            }
            choosesOnPaywall -> paywall = plan
            else -> buy(plan, cycle.value)
        }
    }

    fun check(work: suspend () -> Unit) {
        if (checking) return
        checking = true
        scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.error(e)
            } finally {
                checking = false
            }
        }
    }

    fun restore() {
        val known = offer ?: return
        val organization = workspace?.organizationId ?: return
        check {
            if (PlanPurchase.restore(known, organization)) {
                store.load(showLoading = false)
                Toast.show(L("Your plan is back"))
                onClose?.invoke(true)
            } else Toast.show(L("This Google account has no plan for this business."))
        }
    }

    // MARK: Words

    val line = when {
        trial != null -> LF("%d days free on the one you pick. No card.", trial.days)
        phase == "trial" -> workspace?.let { PlanAccess.of(it).until }?.let { LF("You are in your free days until %@.", PlanAccess.day(it)) }
        phase == "locked" && PlanAccess.of(workspace!!).reason != "never_paid" -> L("Everything you had is saved.")
        else -> null
    }
    val button = when {
        offer == null -> null
        isFree -> if (creates) L("Start on Free") else L("Continue on Free")
        trial != null -> LF("Start %d days free", trial.days)
        phase == "trial" && workspace?.plan == plan?.plan -> LF("Stay on %@", plan?.name.orEmpty())
        else -> LF("Choose %@", plan?.name.orEmpty())
    }
    // Why the plan picked can't start here.
    val hint = when {
        offer == null -> null
        !canChoose -> L("Only the owner, or whoever manages the plan, can change it.")
        isFree -> if (phase == "free") L("This is your plan now.") else if (creates && offer?.free?.available == false) L("You already have a business on Free. Pick a plan for this one.") else null
        trial != null -> null
        onStripe -> L("This business already pays for a plan, and it doesn’t change here.")
        pays && workspace?.billingProvider == "apple_iap" -> L("This plan was bought in the App Store. Change it there, on the iPhone that bought it.")
        pays && workspace?.plan == plan?.plan && paidCycle == plan?.sold(cycle.value) && (!choosesOnPaywall || plan?.monthlyOnly == true) -> L("This is your plan now.")
        offer?.payments?.playStore == null -> L("Plans can’t be bought in the app yet. We’re finishing it.")
        else -> null
    }
    val note = if (offer == null || hint != null || isFree || trial != null || choosesOnPaywall || plan == null) null
    else LF("%@. It renews on its own until you cancel it in Google Play.", per(price(plan) ?: (PlanCatalog.usd(plan.price(plan.sold(cycle.value))) + " USD"), plan.sold(cycle.value)))

    CompositionLocalProvider(LocalOnboarding provides true, LocalModalAsPage provides (onClose == null), LocalDismiss provides ({ if (onClose != null) onClose(false) else leaving = true })) {
        ProviderModal(
            L("Choose your plan"), modifier = modifier,
            cancelTitle = if (onClose != null) L("Cancel") else L("Leave"),
            primaryTitle = button, isWorking = working, primaryHint = hint, primaryNote = note, onPrimary = { start() },
        ) {
            val failed = loadError
            if (offer == null) {
                if (failed != null) ErrorState(message = failed) { load() } else LoadingState()
                return@ProviderModal
            }
            if (line != null) OnboardLine(line)
            if (settling) {
                NoticeCard(
                    tone = NoticeCard.Tone.info, title = L("Google Play has your payment"), message = L("Your plan opens here in a moment."), icon = "smartphone",
                    look = NoticeCard.Look.banner, actionTitle = L("Check again"), actionVariant = ButtonVariant.primary, isWorking = checking,
                    action = {
                        check {
                            if (plan != null && PlanPurchase.sync(plan.plan)) { settling = false; done = PlanDone.Bought(plan.plan) }
                            else Toast.show(L("Not yet. Wait a moment and check again."))
                        }
                    },
                )
            }
            if (!choosesOnPaywall) Segmented(
                options = listOf(
                    Segmented.Option(PlanCycle.monthly, L("Monthly")),
                    Segmented.Option(PlanCycle.annual, L("Annual") + " · " + L("2 months free")),
                ),
                selection = cycle,
                look = Segmented.Look.raised,
                label = L("Billing cycle"),
                fill = true,
            )
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 612.dp
                Disabled(!canChoose || working) {
                    FilledGrid(minimum = 300.dp, stretch = true) {
                        if (!pays) {
                            PlanTile(
                                icon = "store", hue = Hue.butter, title = L("Free@plan"), detail = L(PlanCatalog.freePlan.summary), price = PlanCatalog.usd(0), unit = L("always@price"),
                                badge = if (phase == "free") L("Your plan") else null, highlights = PlanCatalog.freePlan.highlights.map { L(it) }, on = isFree, open = wide,
                            ) { chosen = "free" }
                        }
                        PlanCatalog.plans.forEach { entry ->
                            key(entry.key) {
                                PlanTile(
                                    icon = entry.icon, hue = entry.hue, title = entry.name, detail = L(entry.summary) + if (entry.sold(cycle.value) == cycle.value) "" else " · " + L("Paid monthly"),
                                    price = price(entry) ?: PlanCatalog.usd(entry.price(entry.sold(cycle.value))), unit = if (entry.sold(cycle.value) == PlanCycle.annual) L("a year@price") else L("a month@price"),
                                    badge = if (workspace?.plan != entry.plan) null else if (pays) L("Your plan") else if (phase == "trial") L("Your free days") else null,
                                    highlights = entry.highlights.map { L(it) }, on = chosen == entry.key, open = wide,
                                ) { chosen = entry.key }
                            }
                        }
                    }
                }
            }
            StitchedDivider()
            Text(L("Every plan has the whole workspace"), style = Theme.heading(18), color = Theme.inkStrong)
            FilledGrid(minimum = 230.dp, spacing = 8.dp) { PlanCatalog.everyPlanIncludes.forEach { PlanPoints(listOf(L(it))) } }
            val known = offer
            if (trial == null && known?.payments?.playStore != null) {
                FlowLayout(spacing = 18.dp) {
                    if (workspace != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OnboardLink(L("Restore purchases")) { restore() }
                            if (checking) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Theme.inkSoft)
                        }
                    }
                    OnboardLink(L("Terms")) { openURL("https://www.pawmiaw.com/terms") }
                    OnboardLink(L("Privacy")) { openURL("https://www.pawmiaw.com/privacy") }
                }
            }
        }
    }
    paywall?.let { entry ->
        paywalls[entry.key]?.let { offering ->
            PlanPaywall(
                offering,
                onBuy = { paid ->
                    paywall = null
                    if (pays && workspace?.plan == entry.plan && paidCycle == paid) Toast.show(L("This is your plan now.")) else buy(entry, paid)
                },
                onRestore = { paywall = null; restore() },
                onClose = { paywall = null },
            )
        }
    }
    if (movingToFree) AppSheet(onDismissRequest = { movingToFree = false }) { ContinueOnFreeSheet(doneTitle = doneTitle) { movingToFree = false; onClose?.invoke(true) } }
    if (leaving) OnboardLeaveSheet { leaving = false }
}

/** The PawMiaw wordmark, centred (iOS `Image("Wordmark")` on the gate's screens). */
@Composable
fun OnboardWordmark(height: Dp, centered: Boolean = true) {
    Box(
        Modifier.fillMaxWidth().padding(vertical = if (centered) 8.dp else 0.dp),
        contentAlignment = if (centered) Alignment.Center else Alignment.CenterStart,
    ) {
        val painter = painterResource(R.drawable.wordmark)
        val size = painter.intrinsicSize
        val ratio = if (size.isSpecified && size.height > 0f) size.width / size.height else 4f
        Image(painter, contentDescription = "PawMiaw", contentScale = ContentScale.Fit, modifier = Modifier.height(height).aspectRatio(ratio))
    }
}
