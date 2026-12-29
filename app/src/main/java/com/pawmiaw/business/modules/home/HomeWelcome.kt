package com.pawmiaw.business.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.pawmiaw.business.*
import com.pawmiaw.business.team.*
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

//
//  HomeWelcome.kt (iOS HomeWelcome.swift)
//
//  The welcome for someone invited to the workspace (web
//  member-onboarding/, backend docs/member-onboarding.md): a hello from the
//  business and who invited them, their steps by role — you (name as it
//  prints, photo, phone), language and alerts, where and how you work, the
//  signature adopted once, the credentials — and a done page that says what
//  was left for later. Never a wall: "Más tarde" closes it and Home offers it
//  back as reminders. Server: `/provider-member-onboarding`.
//

// MARK: - The state (GET /provider-member-onboarding)

@Serializable
data class HomeWelcomeState(
    val applicable: Boolean? = null,
    val show: Boolean? = null,
    val status: String? = null,
    val joinedBefore: Boolean? = null,
    val steps: List<Step>? = null,
    val currentStep: String? = null,
    val welcome: Welcome? = null,
    val profile: Profile? = null,
    val preferences: Preferences? = null,
    val work: Work? = null,
    val signature: Signature? = null,
    val credentials: Credentials? = null,
    val reminders: List<HomeMemberReminder>? = null,
) {
    @Serializable
    data class Step(val id: String, val done: Boolean? = null, val skipped: Boolean? = null)

    @Serializable
    data class Welcome(
        val businessName: String? = null,
        val logoUrl: String? = null,
        val categories: List<String>? = null,
        val country: String? = null,
        val invitedByName: String? = null,
        val role: String? = null,
    )

    @Serializable
    data class Profile(
        val displayName: String? = null,
        val accountName: String? = null,
        val professionalTitle: String? = null,
        val email: String? = null,
        val phone: String? = null,
        val photoUrl: String? = null,
    )

    @Serializable
    data class Preferences(val language: String? = null, val languageChosen: Boolean? = null)

    @Serializable
    data class Place(val id: String, val name: String? = null, val isPrimary: Boolean? = null)

    @Serializable
    data class Work(
        val role: String? = null,
        val permissions: List<String>? = null,
        val locations: List<Place>? = null,
        val everyLocation: Boolean? = null,
        val locationCount: Int? = null,
    )

    @Serializable
    data class Adoption(val termsVersion: String? = null, val acceptedAt: String? = null, val current: Boolean? = null)

    @Serializable
    data class Signature(
        val needed: Boolean? = null,
        val saved: SignatureMark? = null,
        val adoption: Adoption? = null,
        val adopted: Boolean? = null,
    )

    @Serializable
    data class Credential(
        val id: String,
        val type: String,
        val label: Label? = null,
        val number: String? = null,
        val region: String? = null,
        val issuer: String? = null,
        val title: String? = null,
        val expiresOn: String? = null,
        val status: String? = null,
        val verified: Boolean? = null,
        val registryCheckedAt: String? = null,
    ) {
        @Serializable
        data class Label(val es: String? = null, val en: String? = null)
    }

    @Serializable
    data class Credentials(
        val kind: String? = null,
        val country: String? = null,
        val required: String? = null,
        val offered: List<String>? = null,
        val businessAddress: String? = null,
        val canPrescribe: Boolean? = null,
        val items: List<Credential>? = null,
    )

    val stepIds: List<String> get() = (steps ?: emptyList()).map { it.id }
    val businessName: String get() = welcome?.businessName ?: Workspace.shared.current?.name ?: "PawMiaw"

    /** Hi to the person, not to their title: the account's first name. */
    val firstName: String
        get() {
            val name = profile?.accountName.nonEmpty ?: profile?.displayName ?: ""
            return name.split(" ").firstOrNull { it.isNotEmpty() } ?: ""
        }

    companion object {
        /** The name a document prints: what they typed, else the account's. */
        fun printedName(typed: String, account: String?): String {
            val clean = typed.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
            return if (clean.isEmpty()) (account ?: "").trim() else clean
        }
    }
}

/** The welcome's words and rules (web lib/member-onboarding.ts). */
object HomeWelcomeText {
    fun stepLabel(step: String): String = when (step) {
        "profile" -> L("You")
        "preferences" -> L("Alerts")
        "work" -> L("Your role")
        "signature" -> L("Signature")
        else -> L("Credentials")
    }

    fun stepPromise(step: String): String = when (step) {
        "profile" -> L("Your name as it prints, a photo and your phone")
        "preferences" -> L("Your language and which alerts reach you")
        "work" -> L("Your role, what it lets you do and where")
        "signature" -> L("Your signature, adopted once: then signing is one tap")
        else -> L("Your license and certifications")
    }

    /** The web's `STEP_ICON` (Lucide). */
    fun stepIcon(step: String): String = when (step) {
        "profile" -> "user-round"
        "preferences" -> "bell-ring"
        "work" -> "map-pin"
        "signature" -> "file-pen-line"
        else -> "id-card"
    }

    /** The role said for the business: a groomer business's support staff are its groomers. */
    fun roleLabel(role: String?, categories: List<String>): String {
        when (role) {
            "owner" -> return L("Owner")
            "admin" -> return L("Admin")
            "receptionist" -> return L("Receptionist")
            "care_staff" -> return L("Grooming, walking and care")
        }
        val clinic = categories.contains("vet") || categories.contains("emergency")
        if (clinic) return if (role == "vet") L("Vet") else L("Vet tech / assistant")
        if (categories.contains("groomer")) return L("Groomer")
        if (categories.contains("walker")) return L("Walker")
        if (categories.contains("trainer")) return L("Trainer")
        if (categories.contains("sitter")) return L("Sitter")
        if (categories.contains("boarding") || categories.contains("daycare")) return L("Caregiver")
        return if (role == "vet") L("Vet") else L("Support staff")
    }

    fun titlePrompt(role: String?, categories: List<String>, country: String?): String {
        val clinic = categories.contains("vet") || categories.contains("emergency")
        if (clinic && role == "vet") return if (country == "MX") L("e.g. Médico Veterinario Zootecnista") else L("e.g. DVM")
        if (clinic && role == "support_staff") return if (country == "US") L("e.g. Registered Veterinary Technician") else L("e.g. Vet assistant")
        if (role == "care_staff") return L("e.g. Groomer or walker")
        if (categories.contains("groomer")) return L("e.g. Certified groomer")
        return L("e.g. Front desk")
    }

    /** What someone with these permissions can do, one plain line each: (icon, text). */
    fun abilities(permissions: List<String>): List<Pair<String, String>> {
        fun has(p: String): Boolean = permissions.contains(p)
        val lines = mutableListOf<Pair<String, String>>()
        if (has("appointments.create") || has("appointments.view")) {
            lines.add("calendar" to (if (has("appointments.assign_anyone")) L("See and book visits for the whole team") else if (has("appointments.create")) L("See and book your visits") else L("See the day’s visits")))
        }
        if (has("appointments.check_in") || has("appointments.complete")) {
            lines.add("stethoscope" to (if (has("appointments.complete")) L("Check pets in, start and finish visits") else L("Check pets in when they arrive")))
        }
        if (has("records.create")) lines.add("note.text" to (if (has("records.approve")) L("Write clinical notes and records") else L("Write notes for the vet to sign")))
        if (has("records.approve")) lines.add("signature" to L("Sign records, prescriptions and discharges"))
        // Without records or anyone else's visits, stays or hospital: only the pets given to them.
        val ownCare = listOf("records.view", "appointments.assign_anyone", "stays.view", "hospital.view", "clients.assign_anyone").none { has(it) }
        if (has("clients.view")) lines.add("pawprint.fill" to when {
            ownCare -> L("See the allergies, behaviour and care of the pets given to you")
            has("clients.assign_anyone") -> L("See every client and their pets")
            else -> L("See your clients and their pets")
        })
        if (has("billing.record_payment")) lines.add("creditcard.fill" to (if (has("billing.apply_discount")) L("Charge visits, take payments and give discounts") else L("Charge visits and take payments")))
        if (has("sales.sell")) lines.add("bag.fill" to (if (has("sales.refund")) L("Sell at the counter and take returns") else L("Sell at the counter")))
        if (has("stays.care") || has("stays.manage")) lines.add("bed.double.fill" to (if (has("stays.manage")) L("Book stays and care for the pets staying in") else L("Care for the pets staying in")))
        if (has("hospital.care") || has("hospital.manage")) lines.add("cross.case.fill" to (if (has("hospital.manage")) L("Admit, treat and discharge hospital patients") else L("Give treatments and record vitals in the hospital")))
        if (has("inventory.adjust") || has("inventory.receive")) lines.add("shippingbox.fill" to L("Receive and count stock"))
        if (has("staff.invite") || has("staff.edit_roles")) lines.add("person.3.fill" to L("Invite people and set what they can do"))
        if (has("workspace.edit")) lines.add("gearshape.fill" to L("Change the workspace settings"))
        return lines
    }

    /** What stays with someone else — so nobody looks for a button that isn't theirs. */
    fun handledByOthers(permissions: List<String>): List<String> {
        fun has(p: String): Boolean = permissions.contains(p)
        val lines = mutableListOf<String>()
        if (!has("records.approve") && has("records.create")) lines.add(L("Signing records and prescriptions (a vet does)"))
        if (!has("billing.record_payment") && !has("sales.sell")) lines.add(L("Taking payments"))
        if (!has("sales.refund") && has("sales.sell")) lines.add(L("Refunds"))
        if (!has("staff.invite")) lines.add(L("Inviting people"))
        if (!has("billing.manage")) lines.add(L("The plan and billing"))
        return lines
    }

    fun credentialNoun(type: String?): String = when (type) {
        "cedula_profesional" -> L("your cédula profesional")
        "state_license" -> L("your state license")
        else -> L("your professional license")
    }

    fun optionalWhy(type: String): String? = when (type) {
        "dea" -> L("Only to prescribe controlled substances.")
        "state_controlled" -> L("Some states ask for it, besides the DEA, for controlled substances.")
        "usda_accreditation" -> L("For official health certificates.")
        "vet_tech_license" -> L("Your RVT, LVT or CVT and the state.")
        "certification" -> L("Courses and certifications families trust. Shown on your profile.")
        "other_license" -> L("The license your country issues to practise.")
        else -> null
    }

    /** The categories of alerts this person's role can see (security alerts always reach them). */
    fun alertCategories(permissions: List<String>): List<String> {
        val needs = listOf(
            "appointments" to "notifications.appointments",
            "provider_follow_ups" to "notifications.provider_followups",
            "records_documentation" to "notifications.records_documentation",
            "billing" to "notifications.billing",
            "client_messages" to "notifications.client_messages",
        )
        return needs.filter { permissions.contains(it.second) }.map { it.first }
    }

    /** (title, body). */
    fun alertCopy(category: String): Pair<String, String> = when (category) {
        "appointments" -> L("Visits@alerts") to L("New bookings, arrivals, changes and no-shows.")
        "provider_follow_ups" -> L("Follow-ups") to L("Callbacks, rechecks and lab results to review.")
        "records_documentation" -> L("Records@alerts") to L("Notes waiting for a signature and missing paperwork.")
        "billing" -> L("Money@alerts") to L("Bills to send and payments due.")
        else -> L("Messages@alerts") to L("Families writing to the business.")
    }
}

// MARK: - The welcome

private enum class HomeWelcomeStage { hello, steps, done }

/**
 * The welcome, over the whole app (`HomeFullScreenCover`): its own bar with the business and
 * "Más tarde", then the hello, a step, or the done page, on the canvas.
 */
@Composable
fun HomeWelcomeScreen(state: HomeWelcomeState, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val current = remember { mutableStateOf(state) }
    var stage by remember {
        mutableStateOf(if (state.status == "new") HomeWelcomeStage.hello else (if (state.status == "completed") HomeWelcomeStage.done else HomeWelcomeStage.steps))
    }
    var step by remember { mutableStateOf(state.currentStep ?: state.stepIds.firstOrNull() ?: "profile") }
    var leaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var advancing by remember { mutableStateOf(false) }
    val welcome = current.value

    fun nextStep(after: String): String? {
        val ids = current.value.stepIds
        val index = ids.indexOf(after)
        if (index < 0 || index + 1 >= ids.size) return null
        return ids[index + 1]
    }

    fun back(from: String) {
        val ids = current.value.stepIds
        val index = ids.indexOf(from)
        if (index > 0) step = ids[index - 1] else stage = HomeWelcomeStage.hello
    }

    /** Marks the step (the profile's save marks it itself), then the next one, or the done page. */
    suspend fun advanceAsync(from: String, action: String) {
        if (advancing) return
        advancing = true
        try {
            if (action == "skip" || from != "profile") {
                current.value = API.post("/provider-member-onboarding/steps/$from", mapOf("action" to action))
            }
            val next = nextStep(from)
            if (next != null) {
                step = next
                return
            }
            current.value = API.post("/provider-member-onboarding/finish", emptyMap())
            stage = HomeWelcomeStage.done
            announceDataChanged()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Toast.error(errorText(e, L("Could not save this step.")))
        } finally {
            advancing = false
        }
    }

    fun advance(from: String, action: String) {
        scope.launch { advanceAsync(from, action) }
    }

    suspend fun reload() {
        val fresh = runCatching { API.get<HomeWelcomeState>("/provider-member-onboarding") }.getOrNull()
        if (fresh != null && fresh.applicable == true) current.value = fresh
    }

    fun later() {
        if (leaving || advancing) return
        leaving = true
        scope.launch {
            try {
                API.post<EmptyResponse>("/provider-member-onboarding/dismiss", emptyMap())
                announceDataChanged()
                onClose()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Toast.error(errorText(e, L("Could not save. Try again.")))
            } finally {
                leaving = false
            }
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalOnboarding provides true,
        LocalModalAsPage provides true,
        LocalDismiss provides { if (stage == HomeWelcomeStage.done) onClose() else later() },
        LocalWelcomeBusy provides (leaving || advancing),
    ) {
        Box(modifier.fillMaxSize()) {
            when (stage) {
                HomeWelcomeStage.hello -> ProviderModal(welcome.businessName, cancelTitle = L("Later"),
                    primaryTitle = if (welcome.status == "new") L("Let’s start") else L("Pick up where I left off"), isWorking = leaving, onPrimary = {
                        step = welcome.currentStep ?: welcome.stepIds.firstOrNull() ?: "profile"
                        stage = HomeWelcomeStage.steps
                    }) { HomeWelcomeHello(welcome) }
                HomeWelcomeStage.done -> ProviderModal(if (welcome.firstName.isEmpty()) L("All set!") else LF("All set, %@!", welcome.firstName), showsCancel = false,
                    primaryTitle = L("Go to Home"), onPrimary = onClose) { HomeWelcomeDone(welcome) }
                HomeWelcomeStage.steps -> {
                    when (step) {
                        "profile" -> HomeWelcomeProfileStep(
                            state = welcome,
                            onSaved = { current.value = it },
                            onBack = { back("profile") },
                            onDone = { advance("profile", "done") },
                            onSkip = { advance("profile", "skip") },
                        )
                        "preferences" -> HomeWelcomePreferencesStep(
                            state = welcome,
                            onDone = { advanceAsync("preferences", "done") },
                            onBack = { back("preferences") },
                            onSkip = { advance("preferences", "skip") },
                        )
                        "work" -> HomeWelcomeWorkStep(
                            state = welcome,
                            onDone = { advanceAsync("work", "done") },
                            onBack = { back("work") },
                        )
                        "signature" -> HomeWelcomeSignatureStep(
                            state = welcome,
                            onDone = { advanceAsync("signature", "done") },
                            onBack = { back("signature") },
                            onSkip = { advance("signature", "skip") },
                        )
                        else -> HomeWelcomeCredentialsStep(
                            state = welcome,
                            last = nextStep("credentials") == null,
                            onReload = { reload() },
                            onDone = { advanceAsync("credentials", "done") },
                            onBack = { back("credentials") },
                            onSkip = { advance("credentials", "skip") },
                        )
                    }
                }
            }
        }
    }
}

private val LocalWelcomeBusy = androidx.compose.runtime.compositionLocalOf { false }

@Composable
private fun HomeWelcomeHello(state: HomeWelcomeState) {
    val categories = state.welcome?.categories ?: emptyList()
    val label = HomeWelcomeText.roleLabel(state.welcome?.role, categories)
    // Mid-sentence in Spanish the role reads in lower case ("como veterinario").
    val role = if (LocalizationManager.currentLanguage == AppLanguage.spanish) label.take(1).lowercase() + label.drop(1) else label
    val minutes = if (state.stepIds.contains("signature") || state.stepIds.contains("credentials")) 3 else 2
    val invitedBy = state.welcome?.invitedByName
    HomeBusinessMark(name = state.businessName, logoURL = state.welcome?.logoUrl, size = 96.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (state.firstName.isEmpty()) L("Hi!") else LF("Hi, %@!", state.firstName), style = Theme.heading(32), color = Theme.inkStrong)
        Text(
            if (state.joinedBefore != true && invitedBy != null) LF("%1\$@ invited you as %2\$@. It takes about %3\$d minutes.", invitedBy, role, minutes)
            else LF("You work here as %1\$@. It takes about %2\$d minutes.", role, minutes),
            style = Theme.text(17), color = Theme.inkSoft,
        )
    }
    FilledGrid(minimum = 320.dp, stretch = true) {
        (state.steps ?: emptyList()).forEach { entry ->
            key(entry.id) { HomeWelcomeLine(icon = HomeWelcomeText.stepIcon(entry.id), text = HomeWelcomeText.stepPromise(entry.id), done = entry.done == true) }
        }
    }
}

/** One step in a list: its icon (a check once done), what it is, and "Later" when it waits. */
@Composable
private fun HomeWelcomeLine(icon: String, text: String, done: Boolean, later: Boolean = false) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .background(Theme.surfaceMuted, RoundedCornerShape(Theme.boxRadius))
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (done) HomeDisc(icon = "check", size = 36.dp, iconSize = 18.dp, fill = Theme.blueFixed, ink = Color.White)
        else FormMark(icon, hue = if (later) Hue.butter else Hue.sky, size = 36.dp)
        Text(text, Modifier.weight(1f), style = Theme.text(15, FontWeight.SemiBold), color = Theme.inkStrong)
        if (later) Text(L("Later"), style = Theme.text(13, FontWeight.Bold), color = Theme.inkSoft)
    }
}

// MARK: Done

@Composable
private fun HomeWelcomeDone(state: HomeWelcomeState) {
    val waiting = (state.reminders ?: emptyList()).any { it.id != "finish" }
    IconBadge(icon = "party-popper", accent = Theme.lime, size = 72.dp, iconSize = 32.dp, ink = IconBadge.Ink.strong, washPercent = 45.0)
    Text(if (waiting) L("The rest waits on your Home.") else LF("Your profile at %@ is ready.", state.businessName), style = Theme.text(17), color = Theme.inkSoft)
    FilledGrid(minimum = 320.dp, stretch = true) {
        (state.steps ?: emptyList()).forEach { entry ->
            key(entry.id) {
                HomeWelcomeLine(
                    icon = HomeWelcomeText.stepIcon(entry.id),
                    text = if (entry.id == "profile" && entry.done == true) homeSavedProfile(state) else HomeWelcomeText.stepPromise(entry.id),
                    done = entry.done == true, later = entry.done != true,
                )
            }
        }
    }
}

/** The business the person joined: its logo, or its initials (web `BusinessMark`: a tile, 32 / 48 / 96, chip / box / card corners). */
@Composable
fun HomeBusinessMark(name: String, logoURL: String?, size: Dp = 48.dp, modifier: Modifier = Modifier) {
    val radius = if (size >= 96.dp) Theme.cardRadius else (if (size >= 48.dp) Theme.boxRadius else Theme.chipRadius)
    val initials = name.split(" ").filter { it.isNotEmpty() }.take(2).mapNotNull { it.firstOrNull()?.toString()?.uppercase() }.joinToString("")
    val shape = RoundedCornerShape(radius)
    val url = APIConfig.assetURL(logoURL)
    Box(
        modifier
            .size(size)
            .cardShadow(shape)
            .clip(shape)
            .background(Theme.surface, shape)
            .border(Theme.borderWidth, Theme.borderSoft, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.matchParentSize().padding(4.dp))
        } else {
            Text(
                initials.ifEmpty { "P" },
                style = brandHeading(if (size >= 96.dp) 30 else (if (size >= 48.dp) 16 else 12)), color = Theme.blue,
            )
        }
    }
}

/** A step's page: the drawers' header with the steps as bars, its questions, and one button. */
@Composable
fun HomeWelcomeStepFrame(
    state: HomeWelcomeState,
    step: String,
    title: String,
    /** One short line, when the title doesn't say it all. */
    line: String? = null,
    nextLabel: String,
    form: FormState? = null,
    busy: Boolean = false,
    nextDisabled: Boolean = false,
    /** Said instead of the button while something is missing. */
    hint: String? = null,
    onHint: (() -> Unit)? = null,
    note: String? = null,
    onNext: () -> Unit,
    onBack: (() -> Unit)? = null,
    onSkip: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val ids = state.stepIds
    val working = busy || LocalWelcomeBusy.current
    ProviderModal(
        title, modifier = modifier, form = form, cancelTitle = L("Later"),
        steps = ModalSteps(ids.map(HomeWelcomeText::stepLabel), ids.indexOf(step).coerceAtLeast(0)),
        onBack = onBack, primaryTitle = nextLabel, isWorking = working, primaryDisabled = nextDisabled,
        primaryHint = hint, onHint = onHint, primaryNote = note, onPrimary = { if (!working) onNext() },
        secondaryActions = if (onSkip == null) emptyList() else listOf(ModalAction(L("Skip this step"), variant = ButtonVariant.ghost, tint = Theme.blue, action = { if (!working) onSkip() })),
    ) {
        if (line != null) OnboardLine(line)
        content()
    }
}

/** A titled part of a step. */
@Composable
fun HomeWelcomeBlock(
    systemImage: String,
    hue: Hue = Hue.sky,
    title: String,
    hint: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    FormBlock(hue = hue, title = title, hint = hint, systemImage = systemImage, modifier = modifier, content = content)
}

// MARK: - 1. You

@Serializable
private data class HomeWelcomeUploaded(val photoUrl: String? = null)

@Composable
private fun HomeWelcomeProfileStep(
    onBack: () -> Unit,
    state: HomeWelcomeState,
    onSaved: (HomeWelcomeState) -> Unit,
    onDone: () -> Unit,
    onSkip: () -> Unit,
) {
    val form = remember { FormState(inlineErrors = true) }
    // The Swift fills these once on appear (`started`); here they start with it.
    val name = remember { mutableStateOf(state.profile?.displayName ?: state.profile?.accountName ?: "") }
    val title = remember { mutableStateOf(state.profile?.professionalTitle ?: "") }
    val phone = remember { mutableStateOf(state.profile?.phone ?: "") }
    val photo = remember { mutableStateOf(PhotoDraft()) }
    var uploading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var photoURL by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val categories = state.welcome?.categories ?: emptyList()
    val role = HomeWelcomeText.roleLabel(state.welcome?.role, categories)
    val shown = HomeWelcomeState.printedName(name.value, state.profile?.accountName)

    suspend fun upload(data: ByteArray) {
        uploading = true
        try {
            val result: HomeWelcomeUploaded = ImageUpload.upload(data, to = "/provider-member-onboarding/photo")
            photoURL = result.photoUrl
            announceDataChanged()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Toast.error(errorText(e, L("Could not upload the photo.")))
        } finally {
            uploading = false
            photo.value = PhotoDraft()
        }
    }

    fun save() {
        if (saving) return
        val clean = name.value.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        val digits = phone.value.filter { it.isDigit() }
        if (!form.check(listOf(
                "name" to (if (clean.length < 2) L("Type your name as it should print.") else null),
                "phone" to (if (phone.value.trim().isNotEmpty() && digits.length < 10) L("Finish the phone number, or leave it empty.") else null),
            ))) return
        saving = true
        scope.launch {
            try {
                val next: HomeWelcomeState = API.put(
                    "/provider-member-onboarding/profile",
                    mapOf("displayName" to clean, "professionalTitle" to title.value.nonEmpty, "phone" to phone.value.nonEmpty),
                )
                onSaved(next)
                announceDataChanged()
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                form.apply(e, known = mapOf("displayName" to "name", "phone" to "phone"))
            } finally {
                saving = false
            }
        }
    }

    // The photo goes up as soon as it is chosen (iOS `.onChange(of: photo.data)`).
    val picked = photo.value.data
    LaunchedEffect(picked) {
        val data = picked ?: return@LaunchedEffect
        scope.launch { upload(data) }
    }

    HomeWelcomeStepFrame(
        state = state, step = "profile", title = L("You, on the team"), line = L("This name is on what you sign."),
        nextLabel = L("Save and continue"), form = form, busy = saving,
        hint = if (name.value.isBlank()) L("Add your name") else null, onHint = { form.scrollTo("name") },
        onNext = { save() }, onBack = onBack, onSkip = onSkip,
    ) {
        OnboardColumns(trailing = {
            FormBlock(question = FormQuestion.contact, title = L("Phone"), hint = L("So the team can reach you.")) {
                PhoneField(L("Mobile phone"), phone = phone, key = "phone", form = form, optional = true)
            }
        }) {
            FormBlock(question = FormQuestion.who, title = L("Photo and name")) {
                // The photo goes up as soon as it is chosen (the welcome saves it on its own).
                Disabled(uploading) {
                    PhotoField(label = L("Photo"), currentURL = photoURL ?: state.profile?.photoUrl, draft = photo, shape = PhotoField.Shape.circle, allowsRemove = false)
                }
                PMTextField(L("Name as it prints on documents"), text = name, key = "name", form = form, capitalization = KeyboardCapitalization.Words)
                PMTextField(L("Title"), text = title, prompt = HomeWelcomeText.titlePrompt(state.welcome?.role, categories, state.welcome?.country), optional = true)
                // How it prints: the line under a signature.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {}
                        .background(Theme.surfaceMuted, RoundedCornerShape(Theme.boxRadius))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(L("How it prints"), style = Theme.text(12, FontWeight.SemiBold), color = Theme.inkSoft)
                    Box(Modifier.padding(top = 18.dp).fillMaxWidth().height(1.dp).background(Theme.borderStrong))
                    Text(shown.ifEmpty { "—" }, style = brandHeading(18), color = Theme.inkStrong)
                    Text(title.value.nonEmpty ?: role, style = Theme.smallFont, color = Theme.inkSoft)
                    Text(state.businessName, style = Theme.captionFont, color = Theme.inkSoft)
                }
            }
        }
    }
}

// MARK: - 2. Language and alerts

/** One category's channels. */
private data class HomeWelcomeChannels(val inApp: Boolean, val email: Boolean)

@Composable
private fun HomeWelcomePreferencesStep(
    state: HomeWelcomeState,
    onDone: suspend () -> Unit,
    onBack: () -> Unit,
    onSkip: () -> Unit,
) {
    val workspace = Workspace.shared
    // The Swift sets it once in `.task` (`started`); here it starts with it.
    val language = remember { mutableStateOf(state.preferences?.language ?: LocalizationManager.currentLanguage.rawValue) }
    val channels = remember { mutableStateMapOf<String, HomeWelcomeChannels>() }
    var saved by remember { mutableStateOf<Map<String, TeamNotificationPreference>>(emptyMap()) }
    var timezone by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val categories = HomeWelcomeText.alertCategories(state.work?.permissions ?: emptyList())

    fun binding(category: String, email: Boolean) = stateOf(
        get = { if (email) (channels[category]?.email ?: false) else (channels[category]?.inApp ?: true) },
        set = { value: Boolean ->
            val current = channels[category] ?: HomeWelcomeChannels(inApp = true, email = false)
            channels[category] = if (email) current.copy(email = value) else current.copy(inApp = value)
        },
    )

    suspend fun load() {
        try {
            val clinicId = workspace.current?.clinicId ?: return
            val answer = runCatching {
                API.get<TeamNotificationPreferences>("/notification-preferences", mapOf("contextType" to "provider_workspace", "contextId" to clinicId))
            }.getOrNull()
            val items = answer?.items ?: emptyList()
            val byCategory = LinkedHashMap<String, TeamNotificationPreference>()
            for (item in items) if (!byCategory.containsKey(item.category)) byCategory[item.category] = item
            saved = byCategory
            timezone = items.firstOrNull()?.timezone
            for (category in categories) {
                val item = byCategory[category]
                channels[category] = HomeWelcomeChannels(
                    inApp = item?.inAppEnabled ?: true,
                    email = item?.emailEnabled ?: (category == "appointments" || category == "provider_follow_ups"),
                )
            }
        } finally {
            loaded = true
        }
    }

    fun save() {
        if (busy) return
        val clinicId = workspace.current?.clinicId ?: return
        busy = true
        scope.launch {
            try {
                if (categories.isNotEmpty()) {
                    val rows: List<Map<String, Any?>> = categories.map { category ->
                        val item = saved[category]
                        val chosen = channels[category] ?: HomeWelcomeChannels(inApp = true, email = false)
                        val leads = item?.reminderLeadTimes ?: emptyList()
                        mapOf(
                            "category" to category, "inAppEnabled" to chosen.inApp, "emailEnabled" to chosen.email,
                            "pushEnabled" to (item?.pushEnabled ?: true), "smsEnabled" to false,
                            "reminderLeadTimes" to (if (leads.isEmpty()) listOf(24 * 60, 0) else leads),
                        )
                    }
                    API.put<EmptyResponse>(
                        "/notification-preferences",
                        mapOf(
                            "contextType" to "provider_workspace", "contextId" to clinicId,
                            "timezone" to (timezone ?: ZoneId.systemDefault().id), "categories" to rows,
                        ),
                    )
                }
                if (state.preferences?.languageChosen != true || state.preferences?.language != language.value) {
                    API.patch<EmptyResponse>("/users/me/preferences", mapOf("preferredLanguage" to language.value))
                }
                // Saved before the language changes: the welcome picks up at the next step.
                onDone()
                val chosen = AppLanguage.from(language.value)
                if (chosen != null && chosen != LocalizationManager.currentLanguage) {
                    LocalizationManager.setLanguage(chosen)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Toast.error(errorText(e, L("Could not save this step.")))
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    HomeWelcomeStepFrame(
        state = state, step = "preferences", title = L("Language and alerts"), line = L("You can change both any time in Settings."),
        nextLabel = L("Save and continue"), busy = busy, onNext = { save() }, onBack = onBack, onSkip = onSkip,
    ) {
        OnboardColumns(trailing = {
            HomeWelcomeBlock(systemImage = "bell-ring", hue = Hue.butter, title = L("Alerts from this workspace"), hint = L("Security alerts always reach you.")) {
                if (!loaded) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Theme.inkSoft)
                    }
                } else if (categories.isEmpty()) {
                    Text(L("Your role gets no workspace alerts yet. Security alerts always reach you."), style = Theme.smallFont, color = Theme.inkSoft)
                } else {
                    HomeWelcomeAlerts(categories, ::binding)
                }
            }
        }) {
            HomeWelcomeBlock(systemImage = "languages", hue = Hue.lavender, title = L("Your language")) {
                ChoiceCards(options = listOf(Triple("es", "Español", null), Triple("en", "English", null)), selection = language)
            }
        }
    }
}

/** One row a kind of alert, with its two switches at the end: "App" and "Email". */
@Composable
private fun HomeWelcomeAlerts(categories: List<String>, binding: (String, Boolean) -> MutableState<Boolean>) {
    Column {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            for (word in listOf(L("In app"), L("Email"))) {
                Text(word, Modifier.widthIn(min = 64.dp), style = Theme.text(12, FontWeight.Bold), color = Theme.inkSoft, textAlign = TextAlign.Center)
            }
        }
        categories.forEachIndexed { index, category ->
            key(category) {
                val (title, body) = HomeWelcomeText.alertCopy(category)
                if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Theme.borderSoft))
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, style = Theme.text(15, FontWeight.Bold), color = Theme.inkStrong)
                        Text(body, style = Theme.text(13), color = Theme.inkSoft)
                    }
                    for (email in listOf(false, true)) {
                        val label = title + ", " + if (email) L("Email") else L("In app")
                        val on = binding(category, email)
                        Box(
                            Modifier
                                .size(width = 64.dp, height = 48.dp)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { on.value = !on.value }
                                .semantics(mergeDescendants = true) { contentDescription = label },
                            contentAlignment = Alignment.Center,
                        ) { PMSwitchStyle(isOn = on) }
                    }
                }
            }
        }
    }
}

// MARK: - 3. Where and how you work

@Composable
private fun HomeWelcomeWorkStep(
    state: HomeWelcomeState,
    onDone: suspend () -> Unit,
    onBack: () -> Unit,
) {
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val permissions = state.work?.permissions ?: emptyList()
    val can = HomeWelcomeText.abilities(permissions)
    val others = HomeWelcomeText.handledByOthers(permissions)
    val role = HomeWelcomeText.roleLabel(state.work?.role ?: state.welcome?.role, state.welcome?.categories ?: emptyList())
    val places = state.work?.locations ?: emptyList()
    val count = state.work?.locationCount ?: places.size
    val invitedBy = state.welcome?.invitedByName
    HomeWelcomeStepFrame(
        state = state, step = "work", title = L("Where and how you work"), line = L("Nothing to fill in: just check it looks right."),
        nextLabel = L("Looks right"), busy = busy,
        note = if (invitedBy != null) LF("Something off? Ask %@ to change it.", invitedBy) else L("Something off? Ask the owner to change it."),
        onNext = {
            if (busy) return@HomeWelcomeStepFrame
            busy = true
            scope.launch {
                onDone()
                busy = false
            }
        },
        onBack = onBack,
    ) {
        OnboardColumns(trailing = {
            HomeWelcomeBlock(
                systemImage = "map-pin", hue = Hue.mint, title = L("Where you work"),
                hint = if (state.work?.everyLocation == true) null else L("You see the visits, bills and stays of these locations."),
            ) {
                if (state.work?.everyLocation == true) {
                    HomeWelcomeGlyphLabel(
                        if (count > 1) LF("Every location (%d)", count) else LF("At %@", places.firstOrNull()?.name ?: state.businessName), icon = "check",
                        style = Theme.text(15, FontWeight.SemiBold), color = Theme.inkStrong,
                    )
                }
                if (state.work?.everyLocation != true || count > 1) {
                    FlowLayout(spacing = 8.dp) {
                        for (place in places) {
                            key(place.id) {
                                HueChip(text = (place.name ?: "—") + (if (place.isPrimary == true) " · " + L("main") else ""), hue = Hue.grey, systemImage = "mappin")
                            }
                        }
                    }
                }
            }
        }) {
            HomeWelcomeBlock(systemImage = "user-cog", title = role) {
                if (can.isEmpty()) {
                    Text(L("Your role can’t do anything yet. Ask the owner to give it permissions."), style = Theme.smallFont, color = Theme.inkSoft)
                }
                can.forEach { (icon, words) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        FormMark(icon, hue = Hue.sky, size = 32.dp)
                        Text(words, Modifier.weight(1f), style = Theme.text(15, FontWeight.SemiBold), color = Theme.inkStrong)
                    }
                }
                if (others.isNotEmpty()) {
                    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(L("Someone else handles"), style = Theme.text(13, FontWeight.Bold), color = Theme.inkSoft)
                        Text(others.joinToString(" · "), style = Theme.smallFont, color = Theme.inkSoft)
                    }
                }
            }
        }
    }
}

// MARK: - Pieces of this file

/** `GlyphLabel(…).font(f).foregroundStyle(c)`: the icon and the words in that font and ink. */
@Composable
private fun HomeWelcomeGlyphLabel(title: String, icon: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalContentColor provides color, LocalTextStyle provides style) {
        GlyphLabel(title, icon, modifier = modifier)
    }
}

/** Only what they really added: the photo and the phone are optional. */
private fun homeSavedProfile(state: HomeWelcomeState): String {
    val photo = state.profile?.photoUrl.nonEmpty != null
    val phone = state.profile?.phone.nonEmpty != null
    return when {
        photo && phone -> HomeWelcomeText.stepPromise("profile")
        photo -> L("Your name and photo")
        phone -> L("Your name and phone")
        else -> L("Your name@welcome")
    }
}
