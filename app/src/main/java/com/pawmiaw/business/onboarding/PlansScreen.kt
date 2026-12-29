package com.pawmiaw.business

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

//
//  Choose the plan, setup's first bar (iOS PlansScreen.swift; web components/app/
//  provider-activation-panel.tsx): the same header and one big button as every drawer. Monthly /
//  Annual, the plans as tiles with one chosen (Business to start with), Enterprise as a quote,
//  and what every plan has. The free days are for someone who never had a plan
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
    val cycle = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(PlanCycle.monthly) }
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

    var selected by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(PlanCatalog.featuredKey) }
    androidx.compose.runtime.LaunchedEffect(SetupSession.linkPlan) {
        SetupSession.linkPlan?.let { selected = it; SetupSession.linkPlan = null }
    }
    val picked = PlanCatalog.plans.find { it.key == selected }
    val label = when {
        picked == null -> if (workspace == null) L("Start on Free") else L("Continue on Free")
        offersTrial -> L("Start 14 days free")
        else -> LF("Choose %@", picked.name)
    }
    var leaving by remember { mutableStateOf(false) }
    fun purchase() {
        if (startingFree || movingToFree || !canChoose) return
        if (picked != null) {
            startingFree = true
            scope.launch {
                kotlinx.coroutines.delay(750)
                startingFree = false
            }
            opened = picked
            PlanPurchase.start(picked, cycle.value, openURL)
            return
        }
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
    CompositionLocalProvider(LocalOnboarding provides true, LocalModalAsPage provides (onClose == null), LocalDismiss provides (onClose ?: { leaving = true })) {
        ProviderModal(
            if (offersTrial) L("Choose your plan") else L("Choose a plan to reopen your workspace"),
            modifier = modifier, steps = if (offersTrial) setupSteps(0) else null,
            cancelTitle = if (onClose != null) L("Cancel") else L("Leave"),
            primaryTitle = label, isWorking = startingFree, onPrimary = { purchase() },
            primaryHint = if (canChoose) null else L("Your role can view this workspace, but only a billing manager can activate the subscription."),
        ) {
            OnboardLine(if (offersTrial) L("14 days free. No card.") else L("Everything you had is saved."))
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
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 512.dp
                FilledGrid(minimum = 250.dp, stretch = true) {
                    // PLACEHOLDER prices (PlanCatalog): Google Play's replace them.
                    PlanCatalog.plans.forEach { plan ->
                        key(plan.key) {
                            PlanTile(
                                name = plan.name, summary = L(plan.summary), price = PlanCatalog.usd(plan.price(cycle.value)),
                                unit = if (cycle.value == PlanCycle.annual) L("USD / year") else L("USD / month"), highlights = plan.highlights,
                                on = selected == plan.key, wide = wide, enabled = canChoose,
                            ) { selected = plan.key }
                        }
                    }
                    PlanTile(
                        name = L("Free"), summary = L("1 user · 1 location · 1 GB"), price = PlanCatalog.usd(0), unit = L("No card, no end date"),
                        highlights = listOf("The whole workspace for one person", "No Olfato AI", "Move up when your team grows"),
                        on = picked == null, wide = wide, enabled = canChoose,
                    ) { selected = "free" }
                }
            }
            Row(
                Modifier.fillMaxWidth().background(Theme.surfaceMuted, RoundedCornerShape(Theme.boxRadius)).padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(L("Enterprise"), style = Theme.text(15, FontWeight.Bold), color = Theme.inkStrong)
                    Text(L("Groups and chains"), style = Theme.text(13), color = Theme.inkSoft)
                }
                OnboardLink(L("Talk to sales")) { openURL(PlanPurchase.salesURL) }
            }
            StitchedDivider()
            Text(L("Every plan has the whole workspace"), style = Theme.heading(18), color = Theme.inkStrong)
            FilledGrid(minimum = 230.dp, spacing = 8.dp) { PlanCatalog.everyPlanIncludes.forEach { PlanBullet(it) } }
            if (opened == null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    OnboardLink(L("Already paid on the web? Check again")) { if (!checking) scope.launch { check() } }
                    if (checking) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Theme.inkSoft)
                }
            }
        }
    }
    if (movingToFree) AppSheet(onDismissRequest = { movingToFree = false }) { ContinueOnFreeSheet() }
    if (leaving) OnboardLeaveSheet { leaving = false }
}

/** A plan as a tile: one is chosen. On a phone what it has shows for the chosen one. */
@Composable
private fun PlanTile(
    name: String, summary: String, price: String, unit: String, highlights: List<String>,
    on: Boolean, wide: Boolean, enabled: Boolean, choose: () -> Unit,
) {
    val shape = RoundedCornerShape(Theme.boxRadius)
    val cost: @Composable () -> Unit = {
        Column(horizontalAlignment = if (wide) Alignment.Start else Alignment.End) {
            Text(price, style = Theme.heading(if (wide) 28 else 22), color = Theme.inkStrong)
            Text(unit, style = Theme.text(12, FontWeight.SemiBold), color = Theme.inkSoft, textAlign = if (wide) TextAlign.Start else TextAlign.End)
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .background(if (on) Theme.wash(Hue.sky.color, 14.0) else Theme.surface, shape)
            .border(Theme.borderWidth, if (on) Theme.blue else Theme.borderSoft, shape)
            .plainButton(enabled = enabled, role = Role.RadioButton, onClick = choose)
            .semantics { selected = on }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ChoiceTick(on = on)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, style = Theme.heading(19), color = Theme.inkStrong)
                Text(summary, style = Theme.text(13, FontWeight.Medium), color = Theme.inkSoft)
            }
            if (!wide) cost()
        }
        if (wide) cost()
        if (wide || on) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { highlights.forEach { PlanBullet(it) } }
    }
}

@Composable
private fun PlanBullet(text: String, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Glyph("check", 15.dp, tint = Theme.blue, modifier = Modifier.padding(top = 2.dp))
        Text(L(text), style = Theme.text(14), color = Theme.inkStrong)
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
