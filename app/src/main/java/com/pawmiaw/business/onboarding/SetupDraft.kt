package com.pawmiaw.business

import com.pawmiaw.business.team.TeamDay
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal val setupPrefs get() = AppContext.context.getSharedPreferences("setup-drafts", 0)

@Serializable
internal data class SetupDraft(
    val country: String,
    val currency: String,
    val tax: String,
    val language: String,
    val personName: String,
    val personPhone: String,
    val name: String,
    val email: String,
    val phone: String,
    val address: String,
    val timezone: String,
    val usesRooms: String,
    val checkIn: String,
    val checkOut: String,
    val daycareStart: String,
    val daycareEnd: String,
    val confirmMode: String,
    val included: Boolean,
    val zoneTouched: Boolean,
    val allowOnline: Boolean,
    val stayLoaded: Boolean,
    val cashAlert: Int?,
    val capacity: Int,
    val stayCapacity: Int,
    val week: List<TeamDay>,
    val categories: List<String>,
    val services: Map<String,OnboardSetupModel.ServiceDraft>,
    val stayPlace: OnboardSetupModel.StayPlace,
    val initialized: Set<OnboardStep>,
    val names: Map<String,String>,
    val counts: Map<String,Int>,
    val removed: Boolean,
)

internal fun OnboardSetupModel.snapshot() = SetupDraft(
    country = country.value,
    currency = currency.value,
    tax = tax.value,
    language = language.value,
    personName = personName.value,
    personPhone = personPhone.value,
    name = name.value,
    email = email.value,
    phone = phone.value,
    address = address.value,
    timezone = timezone,
    usesRooms = usesRooms,
    checkIn = checkIn.value,
    checkOut = checkOut.value,
    daycareStart = daycareStart.value,
    daycareEnd = daycareEnd.value,
    confirmMode = confirmMode.value,
    included = included.value,
    zoneTouched = zoneTouched,
    allowOnline = allowOnline.value,
    stayLoaded = stayLoaded,
    cashAlert = cashAlert.value,
    capacity = capacity.value,
    stayCapacity = stayCapacity.value,
    week = week.value,
    categories = categories,
    services = services,
    stayPlace = stayPlace,
    initialized = initialized,
    names = names,
    counts = counts,
    removed = logo.value.removed,
)

internal fun OnboardSetupModel.restore(d: SetupDraft) {
    country.value = d.country
    currency.value = d.currency
    tax.value = d.tax
    language.value = d.language
    personName.value = d.personName
    personPhone.value = d.personPhone
    name.value = d.name
    email.value = d.email
    phone.value = d.phone
    address.value = d.address
    timezone = d.timezone
    usesRooms = d.usesRooms
    checkIn.value = d.checkIn
    checkOut.value = d.checkOut
    daycareStart.value = d.daycareStart
    daycareEnd.value = d.daycareEnd
    confirmMode.value = d.confirmMode
    included.value = d.included
    zoneTouched = d.zoneTouched
    allowOnline.value = d.allowOnline
    stayLoaded = d.stayLoaded
    cashAlert.value = d.cashAlert
    capacity.value = d.capacity
    stayCapacity.value = d.stayCapacity
    week.value = d.week
    categories = d.categories
    services = d.services
    stayPlace = d.stayPlace
    initialized = d.initialized
    names = d.names
    counts = d.counts
    logo.value = PhotoDraft(removed = d.removed)
}

internal fun OnboardSetupModel.restoreDraft() {
    val raw = setupPrefs.getString(draftKey, null) ?: return
    runCatching { Json.decodeFromString<SetupDraft>(raw) }.getOrNull()?.let { restore(it) }
    setupPrefs.getString("$draftKey.logo", null)?.let {
        val bytes = android.util.Base64.decode(it, android.util.Base64.DEFAULT)
        logo.value = PhotoDraft(data = bytes, preview = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap())
    }
}

internal fun OnboardSetupModel.clearDraft() {
    setupPrefs.edit().remove(draftKey).remove("$draftKey.logo").apply()
}
