package com.pawmiaw.business

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

//
//  The business plans as the app shows them (iOS PlanCatalog.swift): Starter, Business and
//  Clínica, what each includes, and their prices — the web's table
//  (pawmiaw-web src/lib/provider-plan-catalog.ts, its words in provider-plans-copy.ts;
//  PawMiawIos docs/plans.md). Every plan has the whole workspace: the server only limits
//  locations and users, and it is the one that enforces them. The Free plan (`free`: one
//  person, one location, 1 GB, no card) is not a card here yet (onboarding/PlansScreen.kt).
//  Limits (paw-miaw-backend lib/provider-plans.ts PROVIDER_PLAN_LIMITS): Starter 1 location ·
//  3 users; Business 2 locations · 10 users (up to 4 with add-ons); Clínica 4 · 30 (up to 10).
//
//  PLACEHOLDER PRICES. The amounts below are the web catalog's list prices in USD, copied by
//  hand. The real Google Play prices (localized, from Play Billing) replace them once the
//  in-app purchase exists; until then the purchase itself happens in the web's checkout
//  (`PlanPurchase.start`).
//

/** Monthly or annual (annual is ten months). */
enum class PlanCycle(val rawValue: String) { monthly("monthly"), annual("annual") }

/** One self-serve plan. */
data class PlanCatalogEntry(
    /** The server's plan (`basic`, `pro`, `enterprise`). */
    val plan: String,
    /** The web's plans-page key (`starter`, `business`, `clinic`), also its `?plan=` value. */
    val key: String,
    /** PLACEHOLDER: the web's USD list price a month. Google Play's price replaces it. */
    val monthly: Int,
    /** PLACEHOLDER: the web's USD list price a year (ten months). Google Play's price replaces it. */
    val annual: Int,
    val seats: Int,
    val locations: Int,
    /** Most active locations with add-ons; past it is Enterprise. */
    val selfServeMaxLocations: Int,
    /** English keys, translated where shown. */
    val summary: String,
    val badge: String,
    val description: String,
    val highlights: List<String>,
) {
    val id: String get() = key

    val name: String get() = PlanAccess.planName(plan) ?: key

    val accent: Color
        @Composable get() = when (key) {
            "starter" -> Theme.lime
            "business" -> Theme.aqua
            else -> Theme.pink
        }

    /** PLACEHOLDER: the price for a cycle, in whole USD. */
    fun price(cycle: PlanCycle): Int = if (cycle == PlanCycle.annual) annual else monthly

    /** What a year costs paid monthly, less the annual price: two months. */
    val annualSavings: Int get() = monthly * 12 - annual

    /** The annual price spread over twelve months. */
    val annualPerMonth: Int get() = (annual.toDouble() / 12).roundToInt()
}

object PlanCatalog {
    /** PLACEHOLDER PRICES (web provider-plan-catalog.ts): replaced by Google Play's. */
    val plans: List<PlanCatalogEntry> = listOf(
        PlanCatalogEntry(
            plan = "basic", key = "starter", monthly = 19, annual = 190, seats = 3, locations = 1, selfServeMaxLocations = 1,
            summary = "1 location · 3 users",
            badge = "Small team",
            description = "Starter is for up to 3 people at one place.",
            highlights = listOf("Up to 3 people, one location", "The whole workspace for you and two more", "Move up to Business when your team grows"),
        ),
        PlanCatalogEntry(
            plan = "pro", key = "business", monthly = 99, annual = 990, seats = 10, locations = 2, selfServeMaxLocations = 4,
            summary = "2 locations · 10 users · extra locations",
            badge = "Care team",
            description = "For care teams — groomers, walkers, sitters, daycare and boarding — sharing one workspace.",
            highlights = listOf("Roles and permissions for each person", "Extra locations, up to 4 in total", "Extra users in packs of 5"),
        ),
        PlanCatalogEntry(
            plan = "enterprise", key = "clinic", monthly = 249, annual = 2490, seats = 30, locations = 4, selfServeMaxLocations = 10,
            summary = "4 locations · 30 users",
            badge = "Veterinary",
            description = "For veterinary clinics with several vets or branches, and room to grow.",
            highlights = listOf("Chart, hospital and prescriptions across branches", "Extra locations, up to 10 in total", "Extra users in packs of 10"),
        ),
    )

    /** The card that stands out. */
    const val featuredKey = "business"

    /** Enterprise is a quote, never a purchase. */
    object enterprise {
        const val summary = "More than 10 locations or 100 users"
        const val badge = "Groups and chains"
        const val description = "For groups, franchises, hospitals, and multi-location operations."
        val highlights = listOf("Plan sized for your locations and team", "Migration and onboarding review", "Support terms agreed in your quote")
    }

    /** What every plan has, whatever its size. */
    val everyPlanIncludes = listOf(
        "Schedule and booking requests",
        "Clients, pets and records",
        "Clinical chart and prescriptions",
        "Invoices, payments and store",
        "Boarding, daycare and hospital",
        "Reminders and follow-ups",
        "Links to family profiles",
    )

    fun entry(plan: String?): PlanCatalogEntry? = plans.firstOrNull { it.plan == plan }

    /** "$1,990": the viewer's number format; the unit always says USD. */
    fun usd(amount: Int): String {
        val locale = if (LocalizationManager.currentLanguage.rawValue == "es") Locale("es", "MX") else Locale.US
        val format = NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = true }
        return "$" + format.format(amount)
    }
}

/** Buying a plan: the one way in, so the store purchase can replace it in one place. */
object PlanPurchase {
    // TODO: Google Play Billing / RevenueCat — buy the plan in the app (Play prices, the
    // purchase, restore) once the server's Google path for business plans opens. Today the
    // server refuses it, so this opens the web's checkout in the browser with the plan and the
    // cycle chosen; the app checks the workspace again when the person comes back.

    /** Opens the purchase for a plan and a cycle. */
    fun start(plan: PlanCatalogEntry, cycle: PlanCycle, openURL: (String) -> Unit) {
        openURL(checkoutURL(plan, cycle))
    }

    /**
     * `<web>/provider?plan=<key>&billing=<cycle>`: the web's plans page with the plan marked and
     * the cycle chosen (pawmiaw-web lib/provider-plan-selection.ts reads the card keys —
     * starter, business, clinic — and ignores any other value).
     */
    fun checkoutURL(plan: PlanCatalogEntry, cycle: PlanCycle): String =
        APIConfig.webURL("provider").buildUpon()
            .appendQueryParameter("plan", plan.key)
            .appendQueryParameter("billing", cycle.rawValue)
            .build()
            .toString()

    /** Enterprise: the public business page, where the team is contacted. */
    val salesURL: String get() = APIConfig.webURL("providers").toString()
}
