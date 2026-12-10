package com.pawmiaw.business

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit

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
    /** trial | active | payment_retrying | cancel_pending | free | locked (`free`: the Free plan, open with no end date) */
    val phase: String? = null,
    /** never_paid | trial_ended | payment_failed | plan_ended | refunded (locked only) */
    val reason: String? = null,
    /** Open phases: the trial end, the end of the grace days, the renewal, or when a cancelled plan ends. */
    val until: String? = null,
    /** Locked: when it closed. */
    val since: String? = null,
    /** It has had a plan or a trial before (a new plan has no free days). */
    val hadPlan: Boolean? = null,
    /** When the payment failed (while retrying, and once paused for it); missing from an older server. */
    val paymentFailedAt: String? = null,
)

/** `POST /provider-subscriptions/stripe/card`. */
@Serializable
private data class PlanCardAnswer(val url: String)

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
        /** When the payment failed (null: not sent by an older server). */
        val paymentFailedAt: Instant?,
        /** Read from the server's `access` (false: worked out the old way, no reason known). */
        val fromServer: Boolean,
    ) {
        val locked: Boolean get() = !open
    }

    fun of(w: ProviderWorkspace): Reading {
        val access = w.access
        if (access?.open == null) {
            val open = legacyCanUse(w)
            return Reading(open, null, null, null, null, w.trialEndsAt != null, null, fromServer = false)
        }
        return Reading(
            open = access.open,
            phase = access.phase,
            reason = if (access.open) null else access.reason,
            until = DateText.parse(access.until),
            since = DateText.parse(access.since),
            hadPlan = access.hadPlan ?: false,
            paymentFailedAt = DateText.parse(access.paymentFailedAt),
            fromServer = true,
        )
    }

    /** The rule the app used before the server sent `access` (web lib/provider-workspace-access.ts). */
    fun legacyCanUse(w: ProviderWorkspace): Boolean {
        val status = w.billingStatus ?: return false
        if (w.billingProvider == null) return false
        return when (status) {
            "active", "grace_period", "free" -> true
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

    /** The business's clock (`availability.timezone`, as the rest of the app), else the phone's. */
    fun zone(w: ProviderWorkspace?): ZoneId =
        w?.availability?.timezone?.nonEmpty?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()

    /** Whether [date] is still ahead (the server keeps a phase up to 48 h past its date). */
    fun isAhead(date: Instant?, now: Instant = Instant.now()): Boolean = date != null && date > now

    /**
     * Calendar days left until [until] on the business's clock, as the web counts them: never 0
     * while the end is still ahead, so the last day reads 1 (0 once it passed).
     */
    fun daysLeft(until: Instant, zone: ZoneId, now: Instant = Instant.now()): Int {
        if (until <= now) return 0
        val days = ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), until.atZone(zone).toLocalDate()).toInt()
        return maxOf(1, days)
    }

    /** "9 de octubre de 2026" on the business's clock (as Billing writes dates). */
    fun longDate(date: Instant?, w: ProviderWorkspace?): String {
        date ?: return "—"
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(appLocale).withZone(zone(w)).format(date)
    }

    /** The plan's name as the plans page shows it: Free, Starter, Business, Clínica. */
    fun planName(plan: String?): String? = when (plan) {
        "free" -> L("Free@plan")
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
            "trial_ended" -> r.since?.let { LF("Your trial ended on %@", longDate(it, w)) } ?: L("Your trial ended")
            "payment_failed" -> L("We couldn’t charge your plan")
            "plan_ended" -> r.since?.let { LF("Your plan ended on %@", longDate(it, w)) } ?: L("Your plan ended")
            "refunded" -> L("Your plan was refunded")
            else -> null
        }
    }

    fun lockedText(w: ProviderWorkspace): String? {
        val r = of(w)
        return when (r.reason) {
            "trial_ended" -> LF("Everything you added is saved. Choose a plan to keep using %@.", w.name)
            // The day the payment failed (`paymentFailedAt`), never when it closed; no date from an older server.
            "payment_failed" -> r.paymentFailedAt?.let { LF("The payment of %1\$@ didn’t go through and %2\$@ is paused. Update the card or pay the bill, and it opens right away, just as you left it.", longDate(it, w), w.name) }
                ?: LF("The last payment didn’t go through and %@ is paused. Update the card or pay the bill, and it opens right away, just as you left it.", w.name)
            "plan_ended" -> LF("Everything is saved. Choose a plan and %@ opens again.", w.name)
            "refunded" -> LF("Choose a plan to open %@ again.", w.name)
            else -> null
        }
    }

    /**
     * "Continue on Free" on the paused screen: the owner alone (the server refuses anyone else,
     * `owner_only`), once a plan or a trial ended for any reason — never before a first plan.
     */
    fun offersFree(w: ProviderWorkspace): Boolean {
        val r = of(w)
        return r.locked && r.fromServer && r.reason != null && r.reason != "never_paid" && w.role == "owner"
    }

    /** The locked screen's button: pay what is owed, or choose a plan. */
    fun paysNow(w: ProviderWorkspace): Boolean = of(w).reason == "payment_failed"

    fun primaryTitle(w: ProviderWorkspace): String = if (paysNow(w)) L("Update card and pay") else L("Choose a plan")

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

    /** The locked screen's or strip's button: a new card that pays the bill, or the plans on the web. */
    suspend fun primaryAction(w: ProviderWorkspace, openURL: (String) -> Unit) {
        if (paysNow(w)) updateCard(openURL) else openURL(billingURL())
    }

    /**
     * "Actualizar tarjeta": Stripe's page saves a new card for the plan, which then pays the bill
     * owed and every renewal (paying the bill alone keeps the old card on file for the next one;
     * paw-miaw-backend `applyUpdatedCard`). False when there is no plan left to put a card on (the
     * workspace is read again, so the plans show); an older server opens the web's page.
     */
    suspend fun updateCard(openURL: (String) -> Unit): Boolean {
        return try {
            val answer: PlanCardAnswer = API.post("/provider-subscriptions/stripe/card", mapOf("returnPath" to "/provider/billing"))
            openURL(answer.url)
            true
        } catch (e: APIError) {
            when {
                e.code == "plan_missing" -> {
                    Workspace.shared.load()
                    false
                }
                e.status == 404 -> {
                    openURL(billingURL())
                    true
                }
                else -> throw e
            }
        }
    }

    /**
     * "Revisar otra vez", and coming back to the app: Stripe is asked about the plan now, so a
     * payment its webhook hasn't brought yet opens the business at once. Never fails: an older
     * server, or Stripe being slow, only means the saved status is read after it.
     */
    suspend fun askStripe() {
        try {
            API.send("POST", "/provider-subscriptions/stripe/refresh")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // The reload that follows reads what is saved.
        }
    }

    /** A plan worth asking Stripe about on returning: paused, or a payment being retried. */
    fun inTrouble(w: ProviderWorkspace?): Boolean {
        val r = w?.let { of(it) } ?: return false
        return r.fromServer && (r.locked || r.phase == "payment_retrying")
    }
}
