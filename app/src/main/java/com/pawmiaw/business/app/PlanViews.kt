package com.pawmiaw.business

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pawmiaw.business.home.HomeAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement

//
//  What people see of a business's plan (PawMiawIos docs/provider-plan-lifecycle-audit.md §3.2):
//  the locked screen by reason (whoever manages the plan; owners and admins may look around
//  read-only; everyone else is told who can fix it), the read-only strip, and Home's banners
//  before anything closes. The reading is PlanAccess.kt.
//

/** Runs a plan button's work with a spinner, saying what went wrong if it fails. */
@Composable
private fun rememberPlanAction(): Pair<Boolean, (suspend () -> Unit) -> Unit> {
    var working by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    return working to { work ->
        if (!working) {
            working = true
            scope.launch {
                try {
                    work()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Toast.error(e)
                } finally {
                    working = false
                }
            }
        }
    }
}

/** The whole app while the plan is paused (web: the shell's locked panel in place of every page). */
@Composable
fun PlanLockedView(workspace: ProviderWorkspace, modifier: Modifier = Modifier) {
    val store = Workspace.shared
    val session = SessionStore.shared
    val openURL = rememberOpenURL()
    val scope = rememberCoroutineScope()
    val (working, perform) = rememberPlanAction()
    val (paying, payBill) = rememberPlanAction()
    val manages = PlanAccess.managesPlan(workspace)
    val title = PlanAccess.lockedTitle(workspace)
    val text = PlanAccess.lockedText(workspace)
    // Before a first plan, or a server that doesn't say why: today's words.
    val legacy = title == null || text == null
    var ownerName by remember(workspace.clinicId) { mutableStateOf<String?>(null) }
    var choosingPlan by remember { mutableStateOf(false) }
    var continuingFree by remember { mutableStateOf(false) }

    if (!manages) {
        // The owner's name, when the server still lets this person read the team.
        LaunchedEffect(workspace.clinicId) {
            val members = runCatching { API.get<List<JsonElement>>("/provider-workspaces/${workspace.clinicId}/members") }.getOrNull()
            val owner = members?.firstOrNull { it["role"].string == "owner" }
            ownerName = owner?.let { it["displayName"].string.nonEmpty ?: it["name"].string.nonEmpty ?: it["userName"].string.nonEmpty }
        }
    }

    Box(modifier.fillMaxSize().background(Theme.canvas).statusBarsPadding()) {
        PageScroll(refresh = { store.load() }) {
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                val painter = painterResource(R.drawable.wordmark)
                val size = painter.intrinsicSize
                val ratio = if (size.isSpecified && size.height > 0f) size.width / size.height else 4f
                Image(painter, contentDescription = "PawMiaw", contentScale = ContentScale.Fit, modifier = Modifier.height(28.dp).aspectRatio(ratio))
            }
            Card(padding = 20.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(icon = if (manages && PlanAccess.paysNow(workspace)) "credit-card" else "lock", accent = Theme.blue, size = 44.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            when {
                                !manages -> PlanAccess.pausedTitle(workspace)
                                legacy -> HomeAccess.lockedTitle(workspace)
                                else -> title!!
                            },
                            style = Theme.heading(22),
                            color = Theme.inkStrong,
                        )
                        Text(workspace.name, style = Theme.text(14, FontWeight.Medium), color = Theme.inkSoft)
                    }
                }
                Text(
                    when {
                        !manages -> PlanAccess.pausedText(workspace, ownerName)
                        legacy -> L("Provider tools are paused until billing is connected. Plans are chosen on the web.")
                        else -> text!!
                    },
                    style = Theme.text(15),
                    color = Theme.inkSoft,
                )
                if (manages) {
                    if (legacy) {
                        PMButton(L("Open the plan on the web"), systemImage = "external-link", fullWidth = true) { openURL(PlanAccess.billingURL()) }
                    } else {
                        PMButton(
                            PlanAccess.primaryTitle(workspace),
                            systemImage = if (PlanAccess.paysNow(workspace)) "credit-card" else "sparkles",
                            fullWidth = true,
                            isWorking = working,
                        ) {
                            // A new card pays the bill and the renewals (paying the bill alone keeps the old card on file);
                            // choosing a plan is the plans, in the app (OnboardPlansScreen).
                            if (PlanAccess.paysNow(workspace)) perform { if (!PlanAccess.updateCard(openURL)) choosingPlan = Workspace.shared.current?.let { PlanAccess.of(it).locked } ?: true }
                            else choosingPlan = true
                        }
                        if (PlanAccess.paysNow(workspace)) {
                            PMButton(L("Pay the bill owed"), systemImage = "receipt", variant = ButtonVariant.outline, fullWidth = true, isWorking = paying) {
                                payBill { PlanAccess.payNow(openURL) }
                            }
                        }
                    }
                }
                // The owner may go on alone on the Free plan once a plan or a trial ended (FreePlanSheet.kt).
                if (PlanAccess.offersFree(workspace)) {
                    PMButton(L("Continue on Free"), systemImage = "sparkles", variant = ButtonVariant.outline, fullWidth = true) { continuingFree = true }
                }
                if (PlanAccess.offersReadOnly(workspace)) {
                    PMButton(L("See it read-only"), systemImage = "eye", variant = ButtonVariant.outline, fullWidth = true) { store.enterReadOnly() }
                }
                // "I already did" fits only whoever can pay or choose the plan.
                PMButton(if (manages) L("I already did: check again") else L("Check again"), variant = ButtonVariant.outline, fullWidth = true) {
                    // Stripe first, so a payment its webhook hasn't brought yet opens the business now.
                    scope.launch {
                        if (PlanAccess.of(workspace).fromServer) PlanAccess.askStripe()
                        store.load()
                    }
                }
            }
            if (store.workspaces.size > 1) {
                PMButton(L("Choose another business"), systemImage = "arrow-left-right", variant = ButtonVariant.outline, fullWidth = true) { store.leaveToChooser() }
            }
            PMButton(L("Sign out"), systemImage = "log-out", variant = ButtonVariant.outline, fullWidth = true) { scope.launch { session.signOut() } }
        }
    }
    if (choosingPlan) {
        AppSheet(onDismissRequest = { choosingPlan = false }) {
            OnboardPlansScreen(workspace = workspace, modifier = Modifier.sheetPresentation(setOf(PresentationDetent.large))) { choosingPlan = false }
        }
    }
    if (continuingFree) {
        AppSheet(onDismissRequest = { continuingFree = false }) {
            ContinueOnFreeSheet()
        }
    }
}

/** Over the whole app while an owner or admin looks at a paused business: "{business} está en pausa · solo lectura". */
@Composable
fun PlanReadOnlyStrip(workspace: ProviderWorkspace, modifier: Modifier = Modifier) {
    val openURL = rememberOpenURL()
    val (working, perform) = rememberPlanAction()
    var choosingPlan by remember { mutableStateOf(false) }
    if (choosingPlan) {
        AppSheet(onDismissRequest = { choosingPlan = false }) {
            OnboardPlansScreen(workspace = workspace, modifier = Modifier.sheetPresentation(setOf(PresentationDetent.large))) { choosingPlan = false }
        }
    }
    Row(
        modifier
            .fillMaxWidth()
            .background(Theme.wash(Theme.mango, 22.0))
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph("lock", 16.dp, tint = Theme.navy)
        Text(
            LF("%@ is paused · read-only", workspace.name),
            Modifier.weight(1f),
            style = Theme.text(14, FontWeight.SemiBold),
            color = Theme.navy,
        )
        if (PlanAccess.managesPlan(workspace)) {
            PMButton(PlanAccess.primaryTitle(workspace), variant = ButtonVariant.outline, size = ButtonSize.compact, isWorking = working) {
                if (PlanAccess.paysNow(workspace)) perform { if (!PlanAccess.updateCard(openURL)) choosingPlan = true } else choosingPlan = true
            }
        }
    }
}

/**
 * Home's warnings before something closes, for whoever manages the plan (the web's shell
 * banner): the trial's last 3 days, a payment being retried, a cancelled plan's last 7 days,
 * and a smaller plan booked.
 */
@Composable
fun PlanBanners(workspace: ProviderWorkspace) {
    if (!PlanAccess.managesPlan(workspace)) return
    var choosingPlan by remember { mutableStateOf(false) }
    if (choosingPlan) {
        AppSheet(onDismissRequest = { choosingPlan = false }) {
            OnboardPlansScreen(workspace = workspace, modifier = Modifier.sheetPresentation(setOf(PresentationDetent.large))) { choosingPlan = false }
        }
    }
    val openURL = rememberOpenURL()
    val (working, perform) = rememberPlanAction()
    val r = PlanAccess.of(workspace)
    val until = r.until
    // A date is shown only while it is still ahead: the server keeps a phase up to 48 h past
    // it while Stripe reports the renewal. The trial's and a cancelled plan's warnings then go;
    // a payment still owed keeps its button, without the date.
    if (r.open && r.fromServer && until != null) {
        val ahead = PlanAccess.isAhead(until)
        val days = PlanAccess.daysLeft(until, PlanAccess.zone(workspace))
        when (r.phase) {
            "trial" -> if (days in 1..3) {
                // A trial started with no card: nothing is charged, and it moves to Free (or pauses) unless one is added.
                val noCard = workspace.billingHasPaymentMethod == false
                NoticeCard(
                    tone = NoticeCard.Tone.info,
                    title = if (noCard) LF("Your free trial ends on %@. Add a card before then to keep your plan; if you don't, nothing is charged and the business moves to the Free plan (one person and one location), or pauses if your team is bigger.", PlanAccess.longDate(until, workspace))
                    else LF("Your free trial ends on %@.", PlanAccess.longDate(until, workspace)),
                    message = if (noCard) null else L("Then the plan is charged to your card."),
                    icon = "clock",
                    look = NoticeCard.Look.banner,
                    actionTitle = L("Review plan"),
                    action = { openURL(PlanAccess.billingURL()) },
                )
            }
            "payment_retrying" -> NoticeCard(
                tone = NoticeCard.Tone.warning,
                title = L("Your last payment didn’t go through."),
                message = if (ahead) LF("Update your card by %1\$@ or %2\$@ pauses.", PlanAccess.longDate(until, workspace), workspace.name)
                else LF("Update your card or %@ pauses.", workspace.name),
                icon = "credit-card",
                look = NoticeCard.Look.banner,
                actionTitle = L("Update card and pay"),
                isWorking = working,
                // A new card pays the bill owed and the renewals (PlanAccess.updateCard).
                action = { perform { if (!PlanAccess.updateCard(openURL)) choosingPlan = true } },
            )
            "cancel_pending" -> if (days in 1..7) {
                NoticeCard(
                    tone = NoticeCard.Tone.warning,
                    title = LF("Your plan ends on %@.", PlanAccess.longDate(until, workspace)),
                    message = L("Everything stays saved."),
                    icon = "calendar-x",
                    look = NoticeCard.Look.banner,
                    actionTitle = L("Keep my plan"),
                    action = { openURL(PlanAccess.billingURL()) },
                )
            }
        }
    }
    val pending = PlanAccess.planName(workspace.planPending)
    val at = DateText.parse(workspace.planPendingAt)
    // A booked date already past (the change is being applied) is no warning: nothing shows.
    if (r.open && pending != null && (at == null || PlanAccess.isAhead(at))) {
        NoticeCard(
            tone = NoticeCard.Tone.info,
            title = at?.let { LF("On %1\$@ %2\$@ moves to %3\$@.", PlanAccess.longDate(it, workspace), workspace.name, pending) }
                ?: LF("%1\$@ moves to %2\$@ at the end of the period.", workspace.name, pending),
            icon = "repeat",
            look = NoticeCard.Look.banner,
            actionTitle = L("Review@plan"),
            action = { openURL(PlanAccess.billingURL()) },
        )
    }
}
