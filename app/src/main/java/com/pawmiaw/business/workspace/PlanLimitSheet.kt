package com.pawmiaw.business

import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.border
import androidx.compose.foundation.background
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
            Kind.storage -> "folder"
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
        // Someone on the team may not know the number.
        Kind.seatsPaid -> if (limit != null && limit > 1) {
            Words("Your plan is full", "Your plan includes %d users. Move to a bigger plan to add someone.", listOf(limit))
        } else {
            Words("Your plan is full", "Every place on the plan is taken.")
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
    val opened = Workspace.shared.current != null
    LaunchedEffect(opened) {
        val code = DebugLaunch.planLimit ?: return@LaunchedEffect
        if (!opened) return@LaunchedEffect
        DebugLaunch.planLimit = null
        PlanLimitCenter.show(PlanLimit(code = code, plan = Workspace.shared.current?.plan, limit = if (code.startsWith("storage")) 1L shl 30 else null))
    }
    val limit = PlanLimitCenter.shown ?: return
    AppSheet(onDismissRequest = { PlanLimitCenter.shown = null }) {
        PlanLimitSheet(limit)
    }
}

/** A quote, or anything the plans don't answer: our team's email. */
internal fun writeToUs(openURL: (String) -> Unit) =
    openURL("mailto:contact@pawmiaw.com?subject=${Uri.encode(L("A bigger plan for my business"))}")

/**
 * The sheet itself (iOS PlanLimitSheet.swift): what ran out, the plans that fix it with one picked,
 * and the way on. Someone who still has their free days starts them right here; anyone else buys the
 * plan picked. A person who doesn't manage the plan reads who to ask.
 */
@Composable
fun PlanLimitSheet(limit: PlanLimit, modifier: Modifier = Modifier) {
    val store = Workspace.shared
    val workspace = store.current
    val manages = !limit.foreign && (workspace?.let { PlanAccess.managesPlan(it) } ?: false)
    val owner = if (limit.foreign) limit.askName.nonEmpty else rememberPlanOwnerName(workspace, enabled = !manages)
    val askWho = owner?.let { LF("Ask %@ to choose a plan.", it) } ?: L("Ask the owner to choose a plan.")
    val openURL = rememberOpenURL()
    val activity = LocalContext.current.findActivity()
    val dismiss = LocalDismiss.current
    val scope = rememberCoroutineScope()
    var offer by remember { mutableStateOf(PlanOffer.known()) }
    var prices by remember { mutableStateOf(emptyMap<String, String>()) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var showsPlans by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<PlanDone?>(null) }

    LaunchedEffect(Unit) {
        if (!manages && limit.kind != PlanLimit.Kind.storage) return@LaunchedEffect
        PlanOffer.readOrNull()?.let {
            offer = it
            prices = PlanPurchase.prices(it)
        }
    }

    /** The plan changed: the business is read again, however the last page is left. */
    fun readAgain() {
        done = null
        store.launch {
            store.refresh()
            announceDataChanged()
        }
    }
    DisposableEffect(Unit) { onDispose { if (done != null) readAgain() } }

    val finished = done
    if (finished != null) {
        PlanDonePage(finished, modifier) { dismiss() }
        return
    }
    if (showsPlans) {
        OnboardPlansScreen(workspace = workspace, picks = PlanCatalog.featuredKey, modifier = modifier) { dismiss() }
        return
    }
    if (limit.kind == PlanLimit.Kind.storage) {
        PlanStoragePage(limit, offer?.storage, manages, askWho, modifier) { showsPlans = true }
        return
    }

    val forLocations = limit.kind == PlanLimit.Kind.locations
    val forOlfato = limit.kind == PlanLimit.Kind.olfatoPlan || limit.kind == PlanLimit.Kind.olfatoQuota
    // The plans with room for it (two at most: the next one and the one after).
    val picks = PlanCatalog.bigger(limit.plan ?: workspace?.plan, locations = forLocations).take(2)
    val plan = picks.firstOrNull { it.key == chosen } ?: picks.firstOrNull { it.key == PlanCatalog.featuredKey } ?: picks.firstOrNull()
    // Past the self-serve maximum: a quote from our team, whoever asks.
    val sales = (limit.talkToSales && forLocations) || (manages && picks.isEmpty())
    val trial = offer?.freeDays
    val closed = offer != null && trial == null && offer?.payments?.playStore == null
    fun price(entry: PlanCatalogEntry) = offer?.product(entry.plan, PlanCycle.monthly)?.let { prices[it.playId] } ?: PlanCatalog.usd(entry.monthly)

    val words = limit.words(appLocale) { iso -> DateText.parse(iso)?.let { PlanAccess.day(it) } ?: "—" }
    val said = words.bodyText ?: words.body?.let { key -> if (words.arguments.isEmpty()) L(key) else LF(key, *words.arguments.toTypedArray()) }
    val asks = manages && !sales
    val title = if (!asks) L(words.title) else when (limit.kind) {
        PlanLimit.Kind.seatsFree -> L("Bring your team in")
        PlanLimit.Kind.seatsPaid -> L("Your team is growing")
        PlanLimit.Kind.locations -> L("Open another location")
        PlanLimit.Kind.olfatoQuota -> L(words.title)
        else -> L("Meet Olfato AI")
    }
    val message = if (!asks) said else when (limit.kind) {
        PlanLimit.Kind.seatsFree -> L("Free is for one person.")
        PlanLimit.Kind.seatsPaid -> LF("Your plan is for %d people and it is full.", limit.limit?.toInt() ?: workspace?.seatLimit ?: 1)
        PlanLimit.Kind.locations -> LP(limit.limit?.toInt() ?: workspace?.locationLimit ?: 1, "Your plan has %d location.", "Your plan has %d locations.")
        PlanLimit.Kind.olfatoQuota -> said
        else -> L("Your helper, on every paid plan.")
    }

    fun go() {
        val known = offer
        when {
            sales -> { writeToUs(openURL); dismiss() }
            !manages -> dismiss()
            known == null || plan == null || (forOlfato && trial == null) -> showsPlans = true
            !working -> {
                working = true
                scope.launch {
                    try {
                        if (trial != null) {
                            val started = PlanOffer.startTrial(plan.plan)
                            done = PlanDone.Trial(plan.plan, DateText.parse(started.trialEndsAt), trial.days)
                        } else when (PlanPurchase.buy(activity, plan, PlanCycle.monthly, known)) {
                            PlanPurchase.Outcome.bought -> done = PlanDone.Bought(plan.plan)
                            PlanPurchase.Outcome.settling -> { Toast.show(L("Google Play has your payment. Your plan opens in a moment.")); dismiss() }
                            PlanPurchase.Outcome.waiting -> { Toast.show(L("Google Play is waiting for your payment. Your plan opens as soon as it arrives.")); dismiss() }
                            PlanPurchase.Outcome.cancelled -> Unit
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Toast.error(e)
                        PlanOffer.readOrNull()?.let { offer = it }
                    } finally {
                        working = false
                    }
                }
            }
        }
    }

    PlanHeroPage(
        art = if (forOlfato) PlanArt.vet else PlanArt.crew,
        hue = if (forOlfato) Hue.sky else if (forLocations) Hue.mint else Hue.lavender,
        title = title, message = message, modifier = modifier,
        primaryTitle = when {
            sales -> L("Write to us")
            !manages -> L("OK@plan")
            trial != null -> if (forOlfato) LF("Try it %d days free", trial.days) else LF("Start %d days free", trial.days)
            forOlfato -> L("See the plans")
            else -> LF("Choose %@", plan?.name.orEmpty())
        },
        isWorking = working,
        primaryHint = if (asks && closed) L("Plans can’t be bought in the app yet. We’re finishing it.") else null,
        note = when {
            !asks || offer == null || closed -> null
            trial != null -> LF("%d days free. No card.", trial.days)
            forOlfato || plan == null -> null
            else -> LF("%@. It renews on its own until you cancel it in Google Play.", LF("%@ a month", price(plan)))
        },
        linkTitle = if (manages || sales) L("Not now") else null,
        onLink = { dismiss() },
        onPrimary = { go() },
    ) {
        if (forOlfato) {
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                PlanStep("file-text", Hue.lavender, L("Sums up a patient"), L("The whole history in a few lines."))
                PlanStep("calendar-plus", Hue.mint, L("Knows your day"), L("Ask who comes next, or who is late."))
                PlanStep("badge-check", Hue.butter, L("Shows its sources"), L("You always see where it comes from."))
            }
        } else if (asks) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                picks.forEach { entry ->
                    PlanTile(
                        icon = entry.icon, hue = entry.hue, title = entry.name,
                        detail = if (forLocations) LP(entry.locations, "Room for %d location", "Room for %d locations") else LF("Room for %d people", entry.seats),
                        price = price(entry), unit = L("a month@price"), on = plan == entry,
                    ) { if (!working) chosen = entry.key }
                }
            }
        }
        if (!manages && !sales) Text(askWho, style = Theme.text(16, FontWeight.SemiBold), color = Theme.inkStrong)
    }
}

/** "Files": how much of the Free plan's room is used, by what, and the way to more. */
@Composable
private fun PlanStoragePage(limit: PlanLimit, storage: PlanOffer.Storage?, manages: Boolean, askWho: String, modifier: Modifier, onMore: () -> Unit) {
    val dismiss = LocalDismiss.current
    val room = storage?.limitBytes ?: limit.limit ?: (1L shl 30)
    val used = storage?.usedBytes ?: limit.current ?: room
    val locale = appLocale
    ProviderModal(
        L("Files"), cancelTitle = L("Close"), primaryTitle = if (manages) L("Get more space") else L("OK@plan"),
        onPrimary = { if (manages) onMore() else dismiss() }, modifier = modifier,
    ) {
        Column(
            Modifier.fillMaxWidth().background(Theme.wash(Theme.mango, 24.0), RoundedCornerShape(Theme.cardRadius)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                FormMark("folder", hue = Hue.butter, size = 48.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(LF("%1\$@ of %2\$@", PlanLimit.bytes(used, locale), PlanLimit.bytes(room, locale)), style = Theme.heading(22), color = Theme.inkStrong)
                    Text(if (used >= room * 0.99) L("There is no room for another file") else L("You have a little room left"), style = Theme.text(15), color = Theme.inkMuted)
                }
            }
            ProgressBar(value = used.toDouble() / maxOf(1, room), height = 12.dp, track = Theme.surface, fill = Theme.mango)
            Text(L("Nothing you have is deleted when it fills up."), style = Theme.text(14), color = Theme.inkMuted)
        }
        val photos = storage?.photoBytes
        val documents = storage?.documentBytes
        if (photos != null && documents != null) {
            FilledGrid(minimum = 280.dp, stretch = true) {
                PlanStoragePart("image", Hue.peach, L("Photos"), PlanLimit.bytes(photos, locale))
                PlanStoragePart("file-text", Hue.sky, L("Documents"), PlanLimit.bytes(documents, locale))
            }
        }
        if (manages) Text(L("Every paid plan has room for all your files."), style = Theme.text(15), color = Theme.inkSoft)
        else Text(askWho, style = Theme.text(15, FontWeight.SemiBold), color = Theme.inkStrong)
    }
}

@Composable
private fun PlanStoragePart(icon: String, hue: Hue, title: String, size: String) {
    Row(
        Modifier.fillMaxWidth().border(Theme.borderWidth, Theme.borderSoft, RoundedCornerShape(Theme.boxRadius)).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        FormMark(icon, hue = hue, size = 44.dp)
        Text(title, Modifier.weight(1f), style = Theme.heading(18), color = Theme.inkStrong)
        Text(size, style = Theme.heading(17), color = Theme.inkStrong)
    }
}

/**
 * The plan's limit said in a page rather than a sheet (Olfato AI's gate and its locked bar): the
 * body's words, then "See the plans" for whoever manages the plan, or whom to ask. `centered`: a
 * whole-page gate; `compact`: the small button of a bar.
 */
@Composable
fun PlanLimitInline(limit: PlanLimit, modifier: Modifier = Modifier, centered: Boolean = false, compact: Boolean = false) {
    val workspace = Workspace.shared.current
    val manages = workspace?.let { PlanAccess.managesPlan(it) } ?: false
    val owner = rememberPlanOwnerName(workspace, enabled = !manages)
    val words = limit.words(appLocale) { iso -> DateText.parse(iso)?.let { PlanAccess.day(it) } ?: "—" }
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
                L("See the plans"),
                systemImage = "sparkles",
                variant = if (compact) ButtonVariant.outline else ButtonVariant.primary,
                size = if (compact) ButtonSize.compact else ButtonSize.regular,
            ) { PlanLimitCenter.show(limit) }
        } else {
            val ask = owner?.let { LF("Ask %@ to choose a plan.", it) } ?: L("Ask the owner to choose a plan.")
            Text(ask, style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkStrong, textAlign = align)
        }
    }
}
