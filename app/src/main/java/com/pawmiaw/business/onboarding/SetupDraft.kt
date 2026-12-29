package com.pawmiaw.business

import com.pawmiaw.business.team.TeamDay
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

//
//  What someone typed in setup and hasn't saved yet (iOS SetupDraft.swift): going back, or the app
//  being closed, never loses it. One draft per account and business, on this device; only the pages
//  that differ from what the server has are kept, so an old one never covers what was saved since.
//  It goes away when setup finishes or the person signs out.
//

internal val setupPrefs get() = AppContext.context.getSharedPreferences("setup-drafts", 0)

@Serializable
internal data class OnboardDrafts(
    val money: Money? = null,
    val business: Business? = null,
    val services: Services? = null,
    val location: Location? = null,
    val spaces: Spaces? = null,
) {
    @Serializable
    data class Money(val country: String, val currency: String, val tax: String, val included: Boolean, val language: String, val cashAlert: Int?)

    @Serializable
    data class Business(
        val personName: String, val personPhone: String, val name: String, val email: String, val phone: String,
        val categories: List<String>, val logoRemoved: Boolean,
    )

    @Serializable
    data class Services(
        val services: Map<String, OnboardSetupModel.ServiceDraft>,
        /** The kinds of care whose usual services were offered already. */
        val ticked: Set<String>,
    )

    @Serializable
    data class Location(val address: String, val timezone: String, val week: List<TeamDay>)

    @Serializable
    data class Spaces(
        val usesRooms: String, val capacity: Int, val stayPlace: OnboardSetupModel.StayPlace, val stayCapacity: Int,
        val checkIn: String, val checkOut: String, val daycareStart: String, val daycareEnd: String,
        val allowOnline: Boolean, val confirmMode: String,
        /** Spaces being written and not added yet, by kind of care ("stay" for the stays'). */
        val names: Map<String, String>, val counts: Map<String, Int>,
    )

    val isEmpty: Boolean get() = this == OnboardDrafts()

    /** This page's part of `other`, the rest as it is. */
    fun with(page: OnboardPage, other: OnboardDrafts): OnboardDrafts = when (page) {
        OnboardPage.money -> copy(money = other.money)
        OnboardPage.business -> copy(business = other.business)
        OnboardPage.services -> copy(services = other.services)
        OnboardPage.location -> copy(location = other.location)
        OnboardPage.spaces -> copy(spaces = other.spaces)
    }

    fun part(page: OnboardPage): Any? = when (page) {
        OnboardPage.money -> money
        OnboardPage.business -> business
        OnboardPage.services -> services
        OnboardPage.location -> location
        OnboardPage.spaces -> spaces
    }
}

/** The five pages as they are now. */
internal val OnboardSetupModel.written: OnboardDrafts
    get() = OnboardDrafts(
        money = OnboardDrafts.Money(country.value, currency.value, tax.value, included.value, language.value, cashAlert.value),
        business = OnboardDrafts.Business(personName.value, personPhone.value, name.value, email.value, phone.value, categories, logo.value.removed),
        services = OnboardDrafts.Services(services, ticked),
        location = OnboardDrafts.Location(address.value, timezone, week.value),
        spaces = OnboardDrafts.Spaces(
            usesRooms, capacity.value, stayPlace, stayCapacity.value, checkIn.value, checkOut.value, daycareStart.value, daycareEnd.value,
            allowOnline.value, confirmMode.value, names.filterValues { it.isNotBlank() }, counts.filterValues { it != 1 },
        ),
    )

/** Puts back what was typed on a page the last time. */
internal fun OnboardSetupModel.restore(page: OnboardPage) {
    when (page) {
        OnboardPage.money -> drafts.money?.let { d ->
            country.value = d.country
            if (!currencyLocked) currency.value = d.currency
            tax.value = d.tax
            included.value = d.included
            language.value = d.language
            cashAlert.value = d.cashAlert
        }
        OnboardPage.business -> {
            drafts.business?.let { d ->
                personName.value = d.personName
                personPhone.value = d.personPhone
                name.value = d.name
                email.value = d.email
                phone.value = d.phone
                categories = d.categories
                logo.value = PhotoDraft(removed = d.logoRemoved)
            }
            restoreLogo()
        }
        OnboardPage.services -> drafts.services?.let { d ->
            services = services + d.services
            ticked = d.ticked
        }
        OnboardPage.location -> drafts.location?.let { d ->
            address.value = d.address
            timezone = d.timezone
            week.value = d.week
        }
        OnboardPage.spaces -> drafts.spaces?.let { d ->
            usesRooms = d.usesRooms
            capacity.value = d.capacity
            stayPlace = d.stayPlace
            stayCapacity.value = d.stayCapacity
            checkIn.value = d.checkIn
            checkOut.value = d.checkOut
            daycareStart.value = d.daycareStart
            daycareEnd.value = d.daycareEnd
            allowOnline.value = d.allowOnline
            confirmMode.value = d.confirmMode
            names = d.names
            counts = d.counts
        }
    }
}

/** Keeps what is typed and not saved: the pages opened since their last save that differ from what the server had. */
internal fun OnboardSetupModel.keepDrafts() {
    if (state == null || state?.setupCompletedAt != null) return
    val now = written
    var kept = drafts
    for (page in opened) kept = kept.with(page, if (now.part(page) == base.part(page)) OnboardDrafts() else now)
    if (kept == drafts) return
    drafts = kept
    storeDrafts()
}

/** A saved page has no draft: it opens again from what the server has. */
internal fun OnboardSetupModel.forgetDraft(page: OnboardPage) {
    opened -= page
    drafts = drafts.with(page, OnboardDrafts())
    storeDrafts()
}

private fun OnboardSetupModel.storeDrafts() {
    if (draftKey.isEmpty()) return
    val edit = setupPrefs.edit()
    if (drafts.isEmpty) edit.remove(draftKey) else edit.putString(draftKey, Json.encodeToString(OnboardDrafts.serializer(), drafts))
    edit.apply()
}

internal fun OnboardSetupModel.readDrafts() {
    if (draftKey.isEmpty()) return
    val raw = setupPrefs.getString(draftKey, null) ?: return
    drafts = runCatching { Json.decodeFromString(OnboardDrafts.serializer(), raw) }.getOrDefault(OnboardDrafts())
}

/** The logo chosen and not uploaded yet: its bytes are kept beside the draft. */
private fun OnboardSetupModel.restoreLogo() {
    if (draftKey.isEmpty()) return
    val raw = setupPrefs.getString("$draftKey.logo", null) ?: return
    val bytes = runCatching { android.util.Base64.decode(raw, android.util.Base64.DEFAULT) }.getOrNull() ?: return
    logo.value = PhotoDraft(data = bytes, preview = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap())
}

internal fun OnboardSetupModel.keepLogo(image: ByteArray?) {
    if (draftKey.isEmpty()) return
    setupPrefs.edit().putString("$draftKey.logo", image?.let { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) }).apply()
}

internal fun OnboardSetupModel.clearDraft() {
    drafts = OnboardDrafts()
    if (draftKey.isNotEmpty()) setupPrefs.edit().remove(draftKey).remove("$draftKey.logo").apply()
}
