package com.pawmiaw.business

import android.app.Activity
import android.content.Context
import com.revenuecat.purchases.PurchaseParams
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.PurchasesErrorCode
import com.revenuecat.purchases.PurchasesException
import com.revenuecat.purchases.PurchasesTransactionException
import com.revenuecat.purchases.awaitGetProducts
import com.revenuecat.purchases.Offering
import com.revenuecat.purchases.awaitLogIn
import com.revenuecat.purchases.awaitOfferings
import com.revenuecat.purchases.awaitPurchase
import com.revenuecat.purchases.awaitRestore
import com.revenuecat.purchases.models.GoogleReplacementMode
import com.revenuecat.purchases.models.StoreProduct
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

//
//  Buying a plan on Google Play (iOS PlanPurchase.swift). The server says first whether it can be
//  bought and who the purchase belongs to (`POST /provider-subscriptions/store/prepare`: the
//  business, never the person: RevenueCat's App User ID is the organization's id), Google Play
//  charges it through RevenueCat, and the server then reads it from RevenueCat (`POST
//  …/store/sync`; its webhook repeats it). The app never decides that a business is paid. Prices
//  are Google Play's; the catalog's list prices show only until it answers.
//
//  The public key comes from the server's offer, so the stores open without a new build. A debug
//  build pointed at the lab (scripts/flow-lab in the backend) meets its pretend store instead:
//  same steps, no Google Play.
//

object PlanPurchase {
    enum class Outcome {
        bought,
        /** Paid, and the server hasn't been able to read it yet. */
        settling,
        /** Google Play waits for the payment (cash at a shop, a transfer). */
        waiting,
        cancelled,
    }

    class Failure(text: String) : Exception(text)

    @Serializable
    private data class Prepared(
        val appUserId: String,
        val googleProductId: String,
        val googleBasePlanId: String,
        val replaces: Replaced? = null,
    )

    @Serializable
    private data class Replaced(val productId: String)

    @Serializable
    private data class Synced(
        val result: String,
        /** The plan the store has now, and whether it runs. */
        val plan: String? = null,
        val open: Boolean = true,
    )

    /** Google Play's page was opened from here: back in the app, the plan is read again. */
    var managing = false

    // MARK: Prices

    /** Each product's price as Google Play writes it ("$99.00", "MX$1,999.00"), by `PlanOffer.Product.playId`. */
    suspend fun prices(offer: PlanOffer): Map<String, String> {
        val key = offer.payments.playStore?.publicKey ?: return emptyMap()
        val organization = Workspace.shared.current?.organizationId ?: return emptyMap()
        if (isPretend(key)) return emptyMap()
        return try {
            identify(key, organization)
            Purchases.sharedInstance.awaitGetProducts(offer.plans.map { it.googleProductId }.distinct()).associate { it.id to it.price.formatted }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }
    }

    // MARK: Paywalls

    /** Each plan's paywall (PlanPaywall.kt), by the plan's key: the RevenueCat offering of the same name, once its paywall is published. */
    suspend fun paywalls(offer: PlanOffer, organizationId: String): Map<String, Offering> {
        val key = offer.payments.playStore?.publicKey ?: return emptyMap()
        if (isPretend(key)) return emptyMap()
        return try {
            identify(key, organizationId)
            Purchases.sharedInstance.overridePreferredUILocale(if (LocalizationManager.currentLanguage == AppLanguage.spanish) "es_MX" else "en_US")
            Purchases.sharedInstance.awaitOfferings().all.filter { (id, offering) ->
                PlanCatalog.plans.any { it.key == id } && offering.hasPaywall && offering.availablePackages.isNotEmpty()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }
    }

    // MARK: Buying

    /** `atRenewal`: a smaller plan, or another cycle, starts when the paid time ends, so today's plan is the right answer. */
    suspend fun buy(activity: Activity?, plan: PlanCatalogEntry, cycle: PlanCycle, offer: PlanOffer, newWorkspace: Boolean = false, atRenewal: Boolean = false): Outcome {
        val bought = if (atRenewal) null else plan.plan
        val key = offer.payments.playStore?.publicKey ?: throw Failure(L("Plans can’t be bought in the app yet. We’re finishing it."))
        val running = PlanCatalog.entry(Workspace.shared.current?.plan)
        val prepared: Prepared = API.post(
            "/provider-subscriptions/store/prepare",
            mapOf("store" to "play_store", "plan" to plan.plan, "cycle" to cycle.rawValue, "newWorkspace" to newWorkspace),
        )
        if (isPretend(key)) {
            pretend(prepared)
            return if (settle(bought)) Outcome.bought else Outcome.settling
        }
        identify(key, prepared.appUserId)
        val wanted = "${prepared.googleProductId}:${prepared.googleBasePlanId}"
        val product = try {
            Purchases.sharedInstance.awaitGetProducts(listOf(prepared.googleProductId)).firstOrNull { it.id == wanted }
        } catch (e: PurchasesException) {
            throw Failure(words(e.code))
        }
        if (product == null || activity == null) throw Failure(L("Google Play didn’t answer. Try again in a moment."))
        try {
            Purchases.sharedInstance.awaitPurchase(params(activity, product, prepared.replaces?.productId, grows = running == null || plan.seats > running.seats))
        } catch (e: PurchasesTransactionException) {
            if (e.userCancelled || e.code == PurchasesErrorCode.PurchaseCancelledError) return Outcome.cancelled
            if (e.code == PurchasesErrorCode.PaymentPendingError) return Outcome.waiting
            throw Failure(words(e.code))
        }
        return if (settle(bought)) Outcome.bought else Outcome.settling
    }

    /**
     * A plan already running on Google Play is changed, never bought beside it: a bigger one opens
     * now and only the difference is charged; a smaller one, or another cycle, waits for the renewal.
     */
    private fun params(activity: Activity, product: StoreProduct, replaces: String?, grows: Boolean): PurchaseParams {
        val builder = PurchaseParams.Builder(activity, product)
        if (replaces != null) {
            builder.oldProductId(replaces.substringBefore(':'))
                .googleReplacementMode(if (grows) GoogleReplacementMode.CHARGE_PRORATED_PRICE else GoogleReplacementMode.DEFERRED)
        }
        return builder.build()
    }

    /** "Restore purchases": what this Google account already pays for this business. */
    suspend fun restore(offer: PlanOffer, organizationId: String): Boolean {
        val key = offer.payments.playStore?.publicKey ?: return false
        if (!isPretend(key)) {
            identify(key, organizationId)
            try {
                Purchases.sharedInstance.awaitRestore()
            } catch (e: PurchasesException) {
                throw Failure(words(e.code))
            }
        }
        return sync()
    }

    /** Google Play's own page, where a plan is changed or cancelled and how it is paid kept. */
    fun manage(context: Context) {
        managing = true
        openURL(context, "https://play.google.com/store/account/subscriptions?package=${context.packageName}")
    }

    /** RevenueCat listens from the start for a payment that arrives later; only for whoever pays. */
    suspend fun listen(offer: PlanOffer, organizationId: String) {
        val key = offer.payments.playStore?.publicKey ?: return
        if (isPretend(key)) return
        try {
            identify(key, organizationId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Asked again when something is bought.
        }
    }

    private suspend fun identify(key: String, organizationId: String) {
        if (!Purchases.isConfigured) {
            Purchases.configure(PurchasesConfiguration.Builder(AppContext.context, key).appUserID(organizationId).build())
        } else if (Purchases.sharedInstance.appUserID != organizationId) {
            try {
                Purchases.sharedInstance.awaitLogIn(organizationId)
            } catch (e: PurchasesException) {
                throw Failure(words(e.code))
            }
        }
        // Never charge one business for another.
        if (Purchases.sharedInstance.appUserID != organizationId) throw Failure(L("Google Play didn’t answer. Try again in a moment."))
    }

    /** The server reads the purchase; a store that answers late is asked a few times. */
    private suspend fun settle(plan: String?): Boolean {
        for (wait in listOf(0, 1, 2, 4)) {
            if (wait > 0) delay(wait * 1000L)
            try {
                if (sync(plan)) return true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Asked again.
            }
        }
        return false
    }

    /** True once the business is on a plan that runs; on `plan`, when it was just bought (the store may still answer with the one before). */
    suspend fun sync(plan: String? = null): Boolean {
        val answer = API.post<Synced>("/provider-subscriptions/store/sync")
        return answer.result == "applied" && answer.open && (plan == null || answer.plan == plan)
    }

    /** What went wrong, in the app's words (RevenueCat's are English only). */
    private fun words(code: PurchasesErrorCode): String = when (code) {
        PurchasesErrorCode.ReceiptAlreadyInUseError, PurchasesErrorCode.ProductAlreadyPurchasedError ->
            L("This Google account already pays for another business. Use the Google account of this one, or write to us.")
        PurchasesErrorCode.PurchaseNotAllowedError -> L("Purchases aren’t allowed with this Google account. Check Google Play, then try again.")
        PurchasesErrorCode.NetworkError -> L("No connection with Google Play. Try again.")
        PurchasesErrorCode.PurchaseInvalidError -> L("Google Play couldn’t charge it. Check how you pay, then try again.")
        else -> L("Google Play didn’t answer. Try again in a moment.")
    }

    // MARK: The lab's pretend store

    fun isPretend(key: String): Boolean = BuildConfig.DEBUG && key == "goog_pretend"

    private suspend fun pretend(prepared: Prepared) {
        val body = JSONObject(mapOf("appUserId" to prepared.appUserId, "store" to "play_store", "productId" to prepared.googleProductId, "basePlanId" to prepared.googleBasePlanId))
        val request = Request.Builder().url(APIConfig.origin + "/pretend/buy").post(body.toString().toRequestBody("application/json".toMediaType())).build()
        API.execute(request).close()
    }
}
