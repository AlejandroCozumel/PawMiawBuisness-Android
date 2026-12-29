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
//  PawMiawIos docs/plans.md). Every plan has the whole workspace: the paid plans differ in
//  locations and users, and the Free plan (`free`: 1 user, 1 location, 1 GB of files, no
//  Olfato AI, no card and no end date) is `freePlan`. The server enforces every limit.
//
//  The amounts below are the web catalog's list prices in USD, shown until Google Play
//  answers with its own (PlanPurchase.prices).
//

/** Monthly or annual (annual is ten months). */
enum class PlanCycle(val rawValue: String) { monthly("monthly"), annual("annual") }

/** One self-serve plan. */
data class PlanCatalogEntry(
    /** The server's plan (`basic`, `pro`, `enterprise`). */
    val plan: String,
    /** The web's plans-page key (`starter`, `business`, `clinic`), also its `?plan=` value. */
    val key: String,
    /** The web's USD list price a month. Google Play's price replaces it. */
    val monthly: Int,
    /** The web's USD list price a year (ten months). Google Play's price replaces it. */
    val annual: Int,
    val seats: Int,
    val locations: Int,
    /** English keys, translated where shown. */
    val summary: String,
    val badge: String,
    val description: String,
    val highlights: List<String>,
) {
    val id: String get() = key

    val name: String get() = PlanAccess.planName(plan) ?: key

    /** Its mark wherever the plans are listed. */
    val icon: String
        get() = when (key) {
            "starter" -> "sparkles"
            "business" -> "users-round"
            else -> "badge-check"
        }

    val hue: Hue
        get() = when (key) {
            "starter" -> Hue.mint
            "business" -> Hue.lavender
            else -> Hue.sky
        }

    val accent: Color
        @Composable get() = when (key) {
            "starter" -> Theme.lime
            "business" -> Theme.aqua
            else -> Theme.pink
        }

    /** The list price for a cycle, in whole USD. */
    fun price(cycle: PlanCycle): Int = if (cycle == PlanCycle.annual) annual else monthly

    /** What a year costs paid monthly, less the annual price: two months. */
    val annualSavings: Int get() = monthly * 12 - annual

    /** The annual price spread over twelve months. */
    val annualPerMonth: Int get() = (annual.toDouble() / 12).roundToInt()
}

object PlanCatalog {
    /** List prices (web provider-plan-catalog.ts): Google Play's are shown instead once it answers. */
    val plans: List<PlanCatalogEntry> = listOf(
        PlanCatalogEntry(
            plan = "basic", key = "starter", monthly = 19, annual = 190, seats = 3, locations = 1,
            summary = "3 people, 1 location",
            badge = "Small team",
            description = "For up to 3 people at one place: clients, pets, appointments, notes and invoices together.",
            highlights = listOf("Olfato AI", "Your own brand on what you send"),
        ),
        PlanCatalogEntry(
            plan = "pro", key = "business", monthly = 99, annual = 990, seats = 10, locations = 2,
            summary = "10 people, 2 locations",
            badge = "Care team",
            description = "For care teams — groomers, walkers, sitters, daycare and boarding — sharing one workspace.",
            highlights = listOf("Olfato AI", "Your own brand on what you send", "Roles and permissions for each person"),
        ),
        PlanCatalogEntry(
            plan = "enterprise", key = "clinic", monthly = 249, annual = 2490, seats = 30, locations = 4,
            summary = "30 people, 4 locations",
            badge = "Veterinary",
            description = "For veterinary clinics with several vets or branches, and room to grow.",
            highlights = listOf("Everything in Business", "Hospital and prescriptions across locations"),
        ),
    )

    /** The card that stands out. */
    const val featuredKey = "business"

    /**
     * The Free plan (`free`): no price, no card, no end date. Chosen with
     * `POST /provider-subscriptions/free`: a tile of the plans (PlansScreen), and "Continue on Free".
     */
    object freePlan {
        const val summary = "1 person, 1 location"
        val highlights = listOf("Your calendar, clients and payments", "1 GB for files")
    }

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

    /** The plans with more room than `plan` for people, or for locations. */
    fun bigger(than: String?, locations: Boolean = false): List<PlanCatalogEntry> {
        val now = entry(than) ?: return plans.filter { !locations || it.locations > 1 }
        return plans.filter { if (locations) it.locations > now.locations else it.seats > now.seats }
    }

    fun entry(plan: String?): PlanCatalogEntry? = plans.firstOrNull { it.plan == plan }

    /** "$1,990": the viewer's number format; the unit always says USD. */
    fun usd(amount: Int): String {
        val locale = if (LocalizationManager.currentLanguage.rawValue == "es") Locale("es", "MX") else Locale.US
        val format = NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = true }
        return "$" + format.format(amount)
    }
}
