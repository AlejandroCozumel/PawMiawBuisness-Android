package com.pawmiaw.business

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

//
//  What a business may be offered, and how it can pay (iOS PlanOffer.swift): the server's one
//  answer (`GET /provider-subscriptions/offer`; paw-miaw-backend src/lib/provider-trial.ts,
//  PawMiawIos docs/plans.md). The free days (how many, and whether this person still has them),
//  whether Free is open to them, the card Home shows, the files used, and the stores that can
//  sell a plan with the products they sell.
//

@Serializable
data class PlanOffer(
    val trial: Trial,
    val free: Free = Free(),
    /** `team` or `storage`: the card Home shows, or null. */
    val card: String? = null,
    val storage: Storage? = null,
    val payments: Payments = Payments(),
    val plans: List<Product> = emptyList(),
) {
    /** [eligible]: the free days are still this person's to start (one per person, never a second time). */
    @Serializable
    data class Trial(val days: Int, val eligible: Boolean = false)

    /** [available]: false for someone who already has a business on Free. */
    @Serializable
    data class Free(val available: Boolean = true)

    @Serializable
    data class Storage(
        val usedBytes: Long = 0,
        val limitBytes: Long? = null,
        val nearlyFull: Boolean = false,
        val photoBytes: Long? = null,
        val documentBytes: Long? = null,
    )

    @Serializable
    data class Channel(val publicKey: String)

    /** [playStore]: null until Google Play's products are connected: nothing can be bought here yet. */
    @Serializable
    data class Payments(val web: Boolean = false, val playStore: Channel? = null)

    @Serializable
    data class Product(val plan: String, val cycle: String, val googleProductId: String, val googleBasePlanId: String, val listPriceInCents: Int = 0) {
        /** As Google Play names what it sells: "pawmiaw_business_starter:monthly". */
        val playId: String get() = "$googleProductId:$googleBasePlanId"
    }

    /** `POST /provider-subscriptions/trial`. */
    @Serializable
    data class TrialAnswer(val trialEndsAt: String? = null)

    /** The free days, while they are still this person's to start. */
    val freeDays: Trial? get() = trial.takeIf { it.eligible }

    fun product(plan: String, cycle: PlanCycle): Product? = plans.firstOrNull { it.plan == plan && it.cycle == cycle.rawValue }

    companion object {
        /** The last answer for each business, so a page opened again starts with it. */
        private val last = mutableMapOf<String, PlanOffer>()
        private fun key(newWorkspace: Boolean): String =
            SessionStore.shared.user?.id + ":" + if (newWorkspace) "new" else Workspace.shared.current?.clinicId ?: "new"

        fun known(newWorkspace: Boolean = false): PlanOffer? = last[key(newWorkspace)]

        suspend fun read(newWorkspace: Boolean = false): PlanOffer {
            val key = key(newWorkspace)
            val offer: PlanOffer = API.get("/provider-subscriptions/offer", mapOf("newWorkspace" to if (newWorkspace) "true" else null))
            last[key] = offer
            return offer
        }

        /** Read, or null: a page that can do without it. */
        suspend fun readOrNull(newWorkspace: Boolean = false): PlanOffer? = try {
            read(newWorkspace)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        /** Home's card closed: the server keeps it away for a month, on every device. */
        suspend fun dismiss(card: String) {
            API.post<JsonElement>("/provider-subscriptions/offer/dismiss", mapOf("card" to card))
        }

        /** Starts the free days on a plan. Nothing is asked for: no card, no store. */
        suspend fun startTrial(plan: String, newWorkspace: Boolean = false): TrialAnswer =
            API.post("/provider-subscriptions/trial", mapOf("plan" to plan, "newWorkspace" to newWorkspace))
    }
}
