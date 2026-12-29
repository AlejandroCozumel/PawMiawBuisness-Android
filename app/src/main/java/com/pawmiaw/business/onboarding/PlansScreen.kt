package com.pawmiaw.business

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

//
//  Pay first: the plans, in the app (iOS PlansScreen.swift; web components/app/
//  provider-activation-panel.tsx with plans/provider-plan-cards.tsx). The Monthly / Annual
//  switch, Starter, Business and Clínica with what each includes, Enterprise as a quote, and
//  what every plan has. The trial line is for someone who never had a plan
//  (`access.hadPlan == false`). Choosing a plan goes through `PlanPurchase.start`, which for
//  now opens the web's checkout; coming back, "Check again" reads the workspace again (the app
//  also does on returning from the background).
//
//  Shown in place of the workspace for a business that never paid, and as a sheet from the
//  paused screen ("Choose a plan"), the read-only strip and "Create my business".








@Composable
fun OnboardPlansScreen(
    /** The business, or null for someone who has none yet (the web's checkout makes it). */
    workspace: ProviderWorkspace?,
    modifier: Modifier = Modifier,
    /** Presented as a sheet: the way out, instead of the account buttons. */
    onClose: (() -> Unit)? = null,
) {
    val store = Workspace.shared
    val session = SessionStore.shared
    val openURL = rememberOpenURL()
    val scope = rememberCoroutineScope()
    val cycle = remember { mutableStateOf(PlanCycle.monthly) }
    var opened by remember { mutableStateOf<PlanCatalogEntry?>(null) }
    var startingFree by remember { mutableStateOf(false) }
    var movingToFree by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }

    // Free days only for someone who never had a plan (the server says so in `access.hadPlan`).
    val offersTrial = when {
        workspace == null -> true
        workspace.access?.hadPlan != null -> workspace.access.hadPlan != true
        else -> workspace.billingProvider == null
    }
    // Only the owner or whoever manages billing buys the plan.
    val canChoose = workspace?.let { PlanAccess.managesPlan(it) } ?: true

    // Reads the business again: paid, the gate opens setup (or the workspace) on its own.
    suspend fun check() {
        checking = true
        try {
            // Stripe first, so a plan just paid there opens without waiting for its webhook.
            if (workspace != null) PlanAccess.askStripe()
            // The plans stay open when it fails, so it says why here.
            store.load(showLoading = false)?.let {
                if (it !is kotlinx.coroutines.CancellationException) Toast.error(it)
                return
            }
            val current = store.current
            if (current != null && !PlanAccess.of(current).locked) onClose?.invoke()
            else if (opened != null) Toast.show(L("No active plan found yet. If you just paid, wait a moment and try again."))
        } finally {
            checking = false
        }
    }

    Box(modifier.fillMaxSize().background(Theme.canvas).then(if (onClose == null) Modifier.statusBarsPadding() else Modifier)) {
        PageScroll(refresh = { check() }) {
            OnboardWordmark(28.dp)
            // Intro
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (offersTrial) {
                    val blue = Theme.blue
                    Text(
                        buildAnnotatedString {
                            append(L("Start your"))
                            append(" ")
                            withStyle(SpanStyle(color = blue)) { append(L("14-day free trial")) }
                        },
                        style = Theme.heading(30),
                        color = Theme.inkStrong,
                    )
                    Text(
                        L("Pick a plan; nothing is charged for 14 days and no card is needed. Then set up your business details and hours."),
                        style = Theme.text(16),
                        color = Theme.inkSoft,
                    )
                    Text(L("14 days free · no card needed · cancel anytime"), style = Theme.text(14, FontWeight.Bold), color = Theme.blue)
                } else {
                    Text(L("Choose a plan to reopen your workspace"), style = Theme.heading(30), color = Theme.inkStrong)
                    Text(L("Your workspace and its data are saved. Choose a plan to open it again."), style = Theme.text(16), color = Theme.inkSoft)
                }
                workspace?.name?.let { Text(it, style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkSoft) }
            }
            opened?.let { plan ->
                NoticeCard(
                    tone = NoticeCard.Tone.info,
                    title = LF("Finish %@ in the browser, then come back here.", plan.name),
                    message = L("Once you finish there, this business opens here on its own. If it doesn’t, check again."),
                    icon = "external-link",
                    look = NoticeCard.Look.banner,
                    actionTitle = L("Check again"),
                    actionVariant = ButtonVariant.primary,
                    isWorking = checking,
                    action = { scope.launch { check() } },
                )
            }
            Segmented(
                options = listOf(
                    Segmented.Option(PlanCycle.monthly, L("Monthly")),
                    Segmented.Option(PlanCycle.annual, L("Annual") + " · " + L("2 months free")),
                ),
                selection = cycle,
                look = Segmented.Look.raised,
                label = L("Billing cycle"),
                fill = true,
            )
            if (cycle.value == PlanCycle.annual) {
                Text(L("Annual plans bill 10 months upfront."), style = Theme.text(13), color = Theme.inkSoft)
            }
            OnboardGrid(minimum = 300.dp, spacing = 16.dp, count = PlanCatalog.plans.size + 1) { index, cell ->
                if (index == 0) {
                    Card(padding = 20.dp, tint = Hue.mint.color, modifier = cell) {
                        Text(L("NO CARD NEEDED").uppercase(appLocale), Modifier.background(Hue.mint.color, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
                            style = brandText(11, FontWeight.ExtraBold), color = Theme.inkOnBright)
                        Text(L("Free"), style = Theme.heading(28), color = Theme.inkStrong)
                        Text(L("1 user · 1 location · 1 GB"), style = Theme.text(14, FontWeight.Bold), color = Theme.blue)
                        Text(L("Work on your own at one location with the core workspace. Upgrade whenever your team grows."), style = Theme.text(14), color = Theme.inkSoft)
                        PlanBullet("1 user · 1 location · 1 GB")
                        PlanBullet("No Olfato AI")
                        Text(L("No charges"), style = Theme.heading(24), color = Theme.inkStrong)
                        if (canChoose) PMButton(if (workspace == null) L("Start on Free") else L("Continue on Free"),
                            systemImage = "leaf", variant = ButtonVariant.outline, fullWidth = true, isWorking = startingFree) {
                            if (workspace != null) movingToFree = true
                            else if (!startingFree) {
                                startingFree = true
                                store.launch {
                                    try {
                                        API.post<kotlinx.serialization.json.JsonElement>("/provider-subscriptions/free", mapOf("newWorkspace" to true))
                                        store.load(showLoading = false)?.let { throw it }
                                        onClose?.invoke()
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        Toast.error(e, fallback = L("Could not start the Free plan."))
                                    } finally {
                                        startingFree = false
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val plan = PlanCatalog.plans[index - 1]
                    PlanCard(plan, cycle.value, offersTrial, canChoose, cell) {
                        opened = plan
                        PlanPurchase.start(plan, cycle.value, openURL)
                    }
                }
            }
            if (movingToFree) AppSheet(onDismissRequest = { movingToFree = false }) { ContinueOnFreeSheet() }






            if (!canChoose) {
                Text(
                    L("Your role can view this workspace, but only a billing manager can activate the subscription."),
                    style = Theme.text(14, FontWeight.Medium),
                    color = Theme.inkSoft,
                )
            }
            EnterpriseCard { openURL(PlanPurchase.salesURL) }
            Card(padding = 20.dp) {
                Text(L("Every plan has the whole workspace"), style = Theme.heading(20), color = Theme.inkStrong)
                Text(L("Paid plans differ only in locations and users."), style = Theme.text(14), color = Theme.inkSoft)
                OnboardGrid(minimum = 240.dp, spacing = 8.dp, count = PlanCatalog.everyPlanIncludes.size) { index, cell ->
                    PlanBullet(PlanCatalog.everyPlanIncludes[index], cell)
                }
            }
            // Footer
            PMButton(L("I already did: check again"), variant = ButtonVariant.outline, fullWidth = true, isWorking = checking) { scope.launch { check() } }
            if (onClose != null) {
                PMButton(L("Not now"), variant = ButtonVariant.ghost, fullWidth = true) { onClose() }
            } else {
                if (store.workspaces.size > 1) {
                    PMButton(L("Choose another business"), systemImage = "arrow-left-right", variant = ButtonVariant.outline, fullWidth = true) { store.leaveToChooser() }
                }
                PMButton(L("Sign out"), systemImage = "log-out", variant = ButtonVariant.outline, fullWidth = true) { scope.launch { session.signOut() } }
            }
        }
    }
}

@Composable
private fun PlanCard(
    plan: PlanCatalogEntry,
    cycle: PlanCycle,
    offersTrial: Boolean,
    canChoose: Boolean,
    modifier: Modifier,
    choose: () -> Unit,
) {
    val featured = plan.key == PlanCatalog.featuredKey
    val shape = RoundedCornerShape(Theme.cardRadius)
    val accent = plan.accent
    Column(
        modifier
            .alpha(if (canChoose) 1f else 0.7f)
            .cardShadow(shape)
            .background(Theme.wash(accent, if (featured) 30.0 else 16.0), shape)
            .border(Theme.borderWidth, if (featured) Theme.blue else Theme.borderSoft, shape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PlanBadge(L(plan.badge), accent)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(plan.name, style = Theme.heading(28), color = Theme.inkStrong)
            Text(L(plan.summary), style = Theme.text(14, FontWeight.Bold), color = Theme.blue)
            Text(L(plan.description), style = Theme.text(14), color = Theme.inkSoft)
        }
        PlanPrice(plan, cycle, offersTrial)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            plan.highlights.forEach { PlanBullet(it) }
        }
        val label = if (offersTrial) "${L("Start free trial")}: ${plan.name}" else LF("Choose %@", plan.name)
        PMButton(
            if (offersTrial) L("Start free trial") else LF("Choose %@", plan.name),
            trailingIcon = "arrow-right",
            variant = if (featured) ButtonVariant.primary else ButtonVariant.outline,
            fullWidth = true,
            enabled = canChoose,
            modifier = Modifier.semantics { contentDescription = label },
            action = choose,
        )
    }
}

/** PLACEHOLDER prices (PlanCatalog): Google Play's replace them. */
@Composable
private fun PlanPrice(plan: PlanCatalogEntry, cycle: PlanCycle, offersTrial: Boolean) {
    val savings = PlanCatalog.usd(plan.annualSavings)
    val box = RoundedCornerShape(Theme.boxRadius)
    val pill = RoundedCornerShape(50)
    Column(
        Modifier
            .fillMaxWidth()
            .background(Theme.surface.copy(alpha = 0.7f), box)
            .border(Theme.borderWidth, Theme.borderSoft, box)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (cycle == PlanCycle.annual) {
            Text(
                LF("%@ USD a year paid monthly", PlanCatalog.usd(plan.monthly * 12)),
                style = Theme.text(12, FontWeight.Bold).copy(textDecoration = TextDecoration.LineThrough),
                color = Theme.inkSoft,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            Text(PlanCatalog.usd(plan.price(cycle)), style = Theme.heading(36), color = Theme.inkStrong, modifier = Modifier.alignByBaseline())
            Text(
                if (cycle == PlanCycle.annual) L("USD / year") else L("USD / month"),
                style = Theme.text(14, FontWeight.Bold),
                color = Theme.inkSoft,
                modifier = Modifier.alignByBaseline(),
            )
        }
        Text(
            if (cycle == PlanCycle.annual) {
                if (offersTrial) L("14 days free, then billed yearly") else L("Billed yearly · cancel anytime")
            } else {
                if (offersTrial) LF("14 days free, then %@ USD each month", PlanCatalog.usd(plan.monthly)) else L("Billed monthly · cancel anytime")
            },
            style = Theme.text(12, FontWeight.SemiBold),
            color = Theme.inkSoft,
        )
        Text(
            if (cycle == PlanCycle.annual) LF("≈ %1\$@ USD / month · Save %2\$@", PlanCatalog.usd(plan.annualPerMonth), savings)
            else LF("Save %@ a year with annual", savings),
            style = Theme.text(12, FontWeight.Bold),
            color = Theme.blue,
            modifier = Modifier
                .background(Theme.wash(Theme.lime, 30.0), pill)
                .border(Theme.borderWidth, Theme.lime, pill)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun EnterpriseCard(talkToSales: () -> Unit) {
    val enterprise = PlanCatalog.enterprise
    Card(padding = 20.dp, tint = Theme.lavender) {
        PlanBadge(L(enterprise.badge), Theme.lavender)
        Text(L("Enterprise"), style = Theme.heading(28), color = Theme.inkStrong)
        Text(L(enterprise.summary), style = Theme.text(14, FontWeight.Bold), color = Theme.blue)
        Text(L(enterprise.description), style = Theme.text(14), color = Theme.inkSoft)
        enterprise.highlights.forEach { PlanBullet(it) }
        Text(L("Quote"), style = Theme.heading(24), color = Theme.inkStrong)
        Text(L("Quote based on locations, users, and migration scope."), style = Theme.text(12, FontWeight.SemiBold), color = Theme.inkSoft)
        PMButton(L("Talk to sales"), trailingIcon = "arrow-right", variant = ButtonVariant.outline, fullWidth = true, action = talkToSales)
    }
}

@Composable
private fun PlanBadge(text: String, accent: androidx.compose.ui.graphics.Color) {
    Text(
        text.uppercase(appLocale),
        style = brandText(11, FontWeight.ExtraBold).tracking(11 * 0.12),
        color = Theme.inkStrong,
        modifier = Modifier.background(accent, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun PlanBullet(text: String, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Glyph("check", 16.dp, tint = Theme.blue, modifier = Modifier.padding(top = 1.dp))
        Text(L(text), style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkStrong)
    }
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

/**
 * iOS `LazyVGrid(columns: [GridItem(.adaptive(minimum:))])`: as many columns of at least
 * `minimum` as fit, each row's cells sharing the width, cells at the top.
 */
@Composable
fun OnboardGrid(
    minimum: Dp,
    spacing: Dp,
    count: Int,
    modifier: Modifier = Modifier,
    cell: @Composable (index: Int, modifier: Modifier) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = maxOf(1, ((maxWidth + spacing) / (minimum + spacing)).toInt())
        Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
            (0 until count).chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.Top) {
                    row.forEach { cell(it, Modifier.weight(1f)) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
