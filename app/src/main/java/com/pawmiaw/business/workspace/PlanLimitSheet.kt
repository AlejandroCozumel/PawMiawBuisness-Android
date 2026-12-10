package com.pawmiaw.business

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonElement
import java.text.NumberFormat
import java.util.Locale

//
//  The plan's limits, said once (paw-miaw-backend lib/provider-free-plan.ts; the free-plan
//  contract): a refusal past the plan's users, locations, storage or Olfato AI opens one sheet
//  that says what the plan holds and the way on. Whoever manages the plan gets "See plans" (the
//  web's Subscription page) and "Not now"; anyone else is told whom to ask, and only "OK".
//
//  `PlanLimit` is the refusal read (pure, tested in PlanLimitTest); `PlanLimitCenter` holds the
//  one shown, and `PlanLimitHost` (on the root, over every sheet) shows it. Uploads past the
//  storage reach it from the API client itself; the other refusals from the screens that ask.
//

/** A refusal at the plan's edge, as the server sent it. */
data class PlanLimit(
    /** seat_limit_reached | location_plan_required | location_limit_reached | storage_limit_reached | olfato_plan_required | olfato_plan_quota */
    val code: String,
    /** The plan refusing (`free`, `basic`, …), from the refusal or the open business. */
    val plan: String? = null,
    /** Users, locations, bytes or questions the plan holds. */
    val limit: Long? = null,
    /** Bytes stored (storage). */
    val current: Long? = null,
    /** Questions asked this month (Olfato). */
    val used: Long? = null,
    /** When this month's questions start again (ISO). */
    val resetsAt: String? = null,
    /** Locations: past the self-serve maximum, Enterprise is a quote ("Talk to us"). */
    val talkToSales: Boolean = false,
    /** The server's sentence, for a refusal whose numbers didn't come. */
    val message: String? = null,
    /** Locations: the page's own words for that path (PlacesLocationRules.errorText). */
    val detail: String? = null,
    /**
     * Another business's plan (accepting an invitation): nobody here manages it, so the sheet
     * only says whom to ask — [askName], the person who invited them — and "OK".
     */
    val foreign: Boolean = false,
    val askName: String? = null,
) {
    enum class Kind { seatsFree, seatsPaid, locations, storage, olfatoPlan, olfatoQuota }

    val kind: Kind
        get() = when (code) {
            "seat_limit_reached" -> if (plan == "free") Kind.seatsFree else Kind.seatsPaid
            "location_plan_required", "location_limit_reached" -> Kind.locations
            "storage_limit_reached" -> Kind.storage
            "olfato_plan_required" -> Kind.olfatoPlan
            else -> Kind.olfatoQuota
        }

    /** The sheet's header icon. */
    val icon: String
        get() = when (kind) {
            Kind.seatsFree, Kind.seatsPaid -> "users-round"
            Kind.locations -> "map-pin"
            Kind.storage -> "cloud-upload"
            Kind.olfatoPlan, Kind.olfatoQuota -> "sparkles"
        }

    /**
     * The sheet's words as English keys (the sheet translates them): the title, and the body's
     * key with its arguments, or `bodyText` already in words when the numbers didn't come.
     */
    data class Words(val title: String, val body: String? = null, val arguments: List<Any?> = emptyList(), val bodyText: String? = null)

    /** `date`: how a reset date reads ("1 de enero de 2027"); `locale`: how sizes read. */
    fun words(locale: Locale = Locale.US, date: (String) -> String = { it }): Words = when (kind) {
        Kind.seatsFree -> Words(
            "Your plan is full",
            "The Free plan is for one person. Choose a plan to bring your team in: Starter has room for 3, Business for 10.",
        )
        Kind.seatsPaid -> if (limit != null) {
            Words("Your plan is full", "Your plan includes %d users. Move to a bigger plan, or add users from Subscription.", listOf(limit))
        } else {
            Words("Your plan is full", bodyText = message)
        }
        Kind.locations -> if (plan == "free") {
            Words("Your plan has no room for another location", "The Free plan has one location. Move to Business to add another.")
        } else {
            Words("Your plan has no room for another location", bodyText = detail ?: message)
        }
        Kind.storage -> if (limit != null && current != null) {
            Words(
                "Your storage is full",
                "The Free plan holds %1\$@ of files and you're using %2\$@. Choose a plan to keep adding photos and documents; nothing you have is deleted.",
                listOf(bytes(limit, locale), bytes(current, locale)),
            )
        } else {
            Words("Your storage is full", bodyText = message)
        }
        Kind.olfatoPlan -> Words(
            "Olfato AI comes with a paid plan",
            "Ask about your patients, your schedule and your business, with the sources it used. Choose a plan to turn it on.",
        )
        Kind.olfatoQuota -> if (limit != null && resetsAt != null) {
            Words(
                "You've used this month's questions",
                "The Free plan includes %1\$d Olfato AI questions a month. They start again on %2\$@, or choose a plan for Olfato without this limit.",
                listOf(limit, date(resetsAt)),
            )
        } else {
            Words("You've used this month's questions", bodyText = message)
        }
    }

    companion object {
        /** The refusals the sheet says. */
        val codes: Set<String> = setOf(
            "seat_limit_reached", "location_plan_required", "location_limit_reached", "storage_limit_reached",
            "olfato_plan_required", "olfato_plan_quota",
        )

        /**
         * The refusal read from a failed request, or null when it isn't one of the plan's limits.
         * `currentPlan`: the open business's plan, when the refusal doesn't name one.
         */
        fun from(error: Throwable, currentPlan: String? = null, detail: String? = null): PlanLimit? {
            val api = error as? APIError ?: return null
            val code = api.code ?: return null
            if (code !in codes) return null
            val body = api.body
            fun long(key: String): Long? = body[key].double?.toLong()
            return PlanLimit(
                code = code,
                plan = body["plan"].string ?: currentPlan,
                limit = long("limit"),
                current = long("current"),
                used = long("used"),
                resetsAt = body["resetsAt"].string,
                talkToSales = body["talkToSales"].bool ?: false,
                message = api.message.takeIf { it.isNotEmpty() },
                detail = detail,
            )
        }

        /** "The plan is full" known before asking (the invite sheet counts the seats itself). */
        fun seats(plan: String?, limit: Int?): PlanLimit =
            PlanLimit(code = "seat_limit_reached", plan = plan, limit = limit?.toLong())

        /** "1 GB", "850 MB", "1.5 GB": binary units, at most one decimal, in the reader's numbers. */
        fun bytes(value: Long, locale: Locale = Locale.US): String {
            val units = listOf("B", "KB", "MB", "GB", "TB")
            var amount = value.coerceAtLeast(0).toDouble()
            var unit = 0
            while (amount >= 1024 && unit < units.size - 1) {
                amount /= 1024
                unit += 1
            }
            val format = NumberFormat.getNumberInstance(locale).apply {
                maximumFractionDigits = if (unit == 0) 0 else 1
                minimumFractionDigits = 0
            }
            return "${format.format(amount)} ${units[unit]}"
        }
    }
}

/** The limit being shown, for the whole app (one at a time). */
object PlanLimitCenter {
    var shown: PlanLimit? by mutableStateOf(null)

    /** The owner's name by business, once read (null: the team can't be read here). */
    val owners: MutableMap<String, String?> = mutableMapOf()

    fun show(limit: PlanLimit) {
        shown = limit
    }

    /** Opens the sheet when [error] is a plan limit; false otherwise (the caller says it its own way). */
    fun show(error: Throwable, detail: String? = null): Boolean {
        val limit = PlanLimit.from(error, currentPlan = Workspace.shared.current?.plan, detail = detail) ?: return false
        show(limit)
        return true
    }

    /** What the API client opens itself: an upload past the Free plan's storage, from any screen. */
    fun opensByItself(error: Throwable): Boolean = (error as? APIError)?.code == "storage_limit_reached"
}

/** The business's owner's name, read from the team when this person may (cached by business). */
@Composable
fun rememberPlanOwnerName(workspace: ProviderWorkspace?, enabled: Boolean = true): String? {
    val clinicId = workspace?.clinicId
    var name by remember(clinicId) { mutableStateOf(clinicId?.let { PlanLimitCenter.owners[it] }) }
    LaunchedEffect(clinicId, enabled) {
        if (!enabled || clinicId == null || PlanLimitCenter.owners.containsKey(clinicId)) return@LaunchedEffect
        val members = try {
            API.get<List<JsonElement>>("/provider-workspaces/$clinicId/members")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return@LaunchedEffect
        val owner = members.firstOrNull { it["role"].string == "owner" }
        val found = owner?.let { it["displayName"].string.nonEmpty ?: it["name"].string.nonEmpty ?: it["userName"].string.nonEmpty }
        PlanLimitCenter.owners[clinicId] = found
        name = found
    }
    return name
}

/** On the root, after everything else: the limit sheet over whatever is open. */
@Composable
fun PlanLimitHost() {
    val limit = PlanLimitCenter.shown ?: return
    AppSheet(onDismissRequest = { PlanLimitCenter.shown = null }) {
        PlanLimitSheet(limit)
    }
}

/** The sheet itself: the plan's limit, and the way on for whoever may take it. */
@Composable
fun PlanLimitSheet(limit: PlanLimit, modifier: Modifier = Modifier) {
    val workspace = Workspace.shared.current
    val manages = !limit.foreign && (workspace?.let { PlanAccess.managesPlan(it) } ?: false)
    val owner = if (limit.foreign) limit.askName.nonEmpty else rememberPlanOwnerName(workspace, enabled = !manages)
    val openURL = rememberOpenURL()
    val dismiss = LocalDismiss.current
    val words = limit.words(appLocale) { PlanAccess.longDate(DateText.parse(it), workspace) }
    val body = words.bodyText ?: words.body?.let { key -> if (words.arguments.isEmpty()) L(key) else LF(key, *words.arguments.toTypedArray()) }
    val ask = if (manages) null else owner?.let { LF("Ask %@ to choose a plan.", it) } ?: L("Ask the workspace owner to choose a plan.")
    // Past the self-serve maximum, Enterprise is a quote: "Talk to us", as the locations page says.
    val talks = limit.talkToSales && limit.kind == PlanLimit.Kind.locations
    ProviderModal(
        title = L(words.title),
        subtitle = listOfNotNull(body.nonEmpty, ask).joinToString("\n\n"),
        systemImage = limit.icon,
        accent = ModalAccent.pink,
        primaryTitle = when {
            talks -> L("Talk to us")
            manages -> L("See plans")
            else -> L("OK@plan")
        },
        primaryIcon = when {
            talks -> "mail"
            manages -> "sparkles"
            else -> null
        },
        cancelTitle = L("Not now"),
        showsCancel = manages || talks,
        showsBody = false,
        onPrimary = {
            when {
                talks -> openURL("mailto:contact@pawmiaw.com?subject=${Uri.encode(L("PawMiaw Enterprise"))}")
                // Plans are chosen on the web: the business's Subscription page there.
                manages -> openURL(PlanAccess.billingURL())
            }
            dismiss()
        },
        modifier = modifier,
    )
}

/**
 * The plan's limit said in a page rather than a sheet (Olfato AI's gate and its locked bar): the
 * body's words, then "See plans" for whoever manages the plan, or whom to ask. `centered`: a
 * whole-page gate; `compact`: the small button of a bar.
 */
@Composable
fun PlanLimitInline(limit: PlanLimit, modifier: Modifier = Modifier, centered: Boolean = false, compact: Boolean = false) {
    val workspace = Workspace.shared.current
    val manages = workspace?.let { PlanAccess.managesPlan(it) } ?: false
    val owner = rememberPlanOwnerName(workspace, enabled = !manages)
    val openURL = rememberOpenURL()
    val words = limit.words(appLocale) { PlanAccess.longDate(DateText.parse(it), workspace) }
    val body = words.bodyText ?: words.body?.let { key -> if (words.arguments.isEmpty()) L(key) else LF(key, *words.arguments.toTypedArray()) }
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        body.nonEmpty?.let { Text(it, style = Theme.text(14), color = Theme.inkSoft, textAlign = align) }
        if (manages) {
            PMButton(
                L("See plans"),
                systemImage = "sparkles",
                variant = if (compact) ButtonVariant.outline else ButtonVariant.primary,
                size = if (compact) ButtonSize.compact else ButtonSize.regular,
            ) { openURL(PlanAccess.billingURL()) }
        } else {
            val ask = owner?.let { LF("Ask %@ to choose a plan.", it) } ?: L("Ask the workspace owner to choose a plan.")
            Text(ask, style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkStrong, textAlign = align)
        }
    }
}
