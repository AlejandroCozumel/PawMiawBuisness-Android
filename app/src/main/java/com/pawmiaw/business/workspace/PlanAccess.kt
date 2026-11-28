package com.pawmiaw.business

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.ceil
import kotlin.math.max

//
//  Whether a business's plan lets it work, and why not (paw-miaw-backend src/lib/workspace-access.ts;
//  PawMiawIos docs/provider-plan-lifecycle-audit.md §6). The server decides and sends `access`
//  with every workspace; the app only shows it. The gate, Home's banners, the read-only strip
//  and Billing all read it here. A server that doesn't send `access` yet (older backend) is
//  read the old way (`legacyCanUse`, web lib/provider-workspace-access.ts).
//

/** The workspace's `access` as the server sends it. Every field is optional. */
@Serializable
data class WorkspaceAccessInfo(
    val open: Boolean? = null,
    /** trial | active | payment_retrying | cancel_pending | locked */
    val phase: String? = null,
    /** never_paid | trial_ended | payment_failed | plan_ended | refunded (locked only) */
    val reason: String? = null,
    /** Open phases: the trial end, the end of the grace days, the renewal, or when a cancelled plan ends. */
    val until: String? = null,
    /** Locked: when it closed. */
    val since: String? = null,
    /** It has had a plan or a trial before (a new plan has no free days). */
    val hadPlan: Boolean? = null,
)

/** `POST /provider-subscriptions/stripe/pay-now`. */
@Serializable
private data class PlanPayNowAnswer(val kind: String? = null, val url: String? = null)

object PlanAccess {
    /** One reading of the plan, from `access` when the server sends it. */
    data class Reading(
        val open: Boolean,
        val phase: String?,
        val reason: String?,
        val until: Instant?,
        val since: Instant?,
        val hadPlan: Boolean,
        /** Read from the server's `access` (false: worked out the old way, no reason known). */
        val fromServer: Boolean,
    ) {
        val locked: Boolean get() = !open
    }

    fun of(w: ProviderWorkspace): Reading {
        val access = w.access
        if (access?.open == null) {
            val open = legacyCanUse(w)
            return Reading(open, null, null, null, null, w.trialEndsAt != null, fromServer = false)
        }
        return Reading(
            open = access.open,
            phase = access.phase,
            reason = if (access.open) null else access.reason,
            until = DateText.parse(access.until),
            since = DateText.parse(access.since),
            hadPlan = access.hadPlan ?: false,
            fromServer = true,
        )
    }

    /** The rule the app used before the server sent `access` (web lib/provider-workspace-access.ts). */
    fun legacyCanUse(w: ProviderWorkspace): Boolean {
        val status = w.billingStatus ?: return false
        if (w.billingProvider == null) return false
        return when (status) {
            "active", "grace_period" -> true
            "canceled" -> (DateText.parse(w.currentPeriodEndsAt) ?: Instant.MIN) > Instant.now()
            "trialing" -> (DateText.parse(w.trialEndsAt) ?: Instant.MIN) > Instant.now()
            else -> false
        }
    }

    /** Whoever may pay or choose the plan (the owner, or `billing.manage`). */
    fun managesPlan(w: ProviderWorkspace): Boolean = w.canManagePlan == true

    fun isOwnerOrAdmin(w: ProviderWorkspace): Boolean = w.role == "owner" || w.role == "admin"

    /**
     * Owners and admins may look around a paused business: the server answers their reads and
     * refuses every write (`workspace_locked`). Not before a first plan (nothing to read yet).
     */
    fun offersReadOnly(w: ProviderWorkspace): Boolean {
        val r = of(w)
        return r.locked && r.fromServer && r.reason != "never_paid" && isOwnerOrAdmin(w)
    }

    /**
     * Whole days left until [until], counted up: the last day reads 1, never 0 (0 once it passed).
     */
    fun daysLeft(until: Instant, now: Instant = Instant.now()): Int {
        val seconds = until.epochSecond - now.epochSecond
        if (seconds <= 0) return 0
        return max(1, ceil(seconds / 86_400.0).toInt())
    }

    /** "9 de octubre de 2026" (as Billing writes dates). */
    fun longDate(date: Instant?): String {
        date ?: return "—"
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(appLocale).withZone(ZoneId.systemDefault()).format(date)
    }

    /** The plan's name as the plans page shows it: Starter, Business, Clínica. */
    fun planName(plan: String?): String? = when (plan) {
        "basic" -> L("Starter@plan")
        "pro" -> L("Business@plan")
        "enterprise" -> L("Clinic@plan")
        else -> null
    }

    /** The plan's page on the web (plans, card, keeping a cancelled plan). */
    fun billingURL(): String = APIConfig.webURL("provider/billing").toString()

    // MARK: The locked screen's words (whoever manages the plan)

    /** null: no reason known, or before a first plan (`never_paid`): today's words. */
    fun lockedTitle(w: ProviderWorkspace): String? {
        val r = of(w)
        return when (r.reason) {
            "trial_ended" -> r.since?.let { LF("Your trial ended on %@", longDate(it)) } ?: L("Your trial ended")
            "payment_failed" -> L("We couldn’t charge your plan")
            "plan_ended" -> r.since?.let { LF("Your plan ended on %@", longDate(it)) } ?: L("Your plan ended")
            "refunded" -> L("Your plan was refunded")
            else -> null
        }
    }

    fun lockedText(w: ProviderWorkspace): String? {
        val r = of(w)
        return when (r.reason) {
            "trial_ended" -> LF("Everything you added is saved. Choose a plan to keep using %@.", w.name)
            "payment_failed" -> r.since?.let { LF("The payment of %1\$@ didn’t go through and %2\$@ is paused. Pay now and it opens at once, with everything as you left it.", longDate(it), w.name) }
                ?: LF("The last payment didn’t go through and %@ is paused. Pay now and it opens at once, with everything as you left it.", w.name)
            "plan_ended" -> LF("Everything is saved. Choose a plan and %@ opens again.", w.name)
            "refunded" -> LF("Choose a plan to open %@ again.", w.name)
            else -> null
        }
    }

    /** The locked screen's button: pay what is owed, or choose a plan. */
    fun paysNow(w: ProviderWorkspace): Boolean = of(w).reason == "payment_failed"

    fun primaryTitle(w: ProviderWorkspace): String = if (paysNow(w)) L("Pay now") else L("Choose a plan")

    // MARK: Everyone else

    fun pausedTitle(w: ProviderWorkspace): String = LF("%@ is paused", w.name)

    fun pausedText(w: ProviderWorkspace, ownerName: String?): String =
        ownerName?.nonEmpty?.let { LF("%1\$@’s plan needs attention from %2\$@. Your work is saved and comes back as soon as it’s sorted out.", w.name, it) }
            ?: LF("%@’s plan needs attention from its owner. Your work is saved and comes back as soon as it’s sorted out.", w.name)

    // MARK: Paying

    /**
     * "Pagar ahora": Stripe's page for the bill that is owed, else the plans on the web, else
     * (nothing owed) the workspace read again.
     */
    suspend fun payNow(openURL: (String) -> Unit) {
        val answer: PlanPayNowAnswer = API.post("/provider-subscriptions/stripe/pay-now")
        when (answer.kind) {
            "invoice" -> openURL(answer.url?.nonEmpty ?: billingURL())
            "checkout" -> openURL(billingURL())
            else -> Workspace.shared.refresh()
        }
    }

    /** The locked screen's or strip's button: pay now, or the plans on the web. */
    suspend fun primaryAction(w: ProviderWorkspace, openURL: (String) -> Unit) {
        if (paysNow(w)) payNow(openURL) else openURL(billingURL())
    }
}
