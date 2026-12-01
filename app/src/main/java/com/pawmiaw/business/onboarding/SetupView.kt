package com.pawmiaw.business

import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pawmiaw.business.places.PlacesTimeZonePicker
import com.pawmiaw.business.team.TeamHours
import com.pawmiaw.business.team.TeamRegion
import com.pawmiaw.business.team.TeamServiceCatalog
import com.pawmiaw.business.team.TeamServicesSection
import kotlinx.coroutines.launch

//
//  The setup's page (iOS SetupView.swift): "Paso 2 de 5", the step's title and words, its
//  parts, and Back / Next pinned at the bottom (web setup/setup-step-frame.tsx). Shown by the
//  gate in place of the workspace until the server says setup is done. Someone who can't edit
//  the workspace reads "Tu espacio está casi listo".
//

@Composable
fun OnboardSetupView(workspace: ProviderWorkspace, modifier: Modifier = Modifier) {
    val store = Workspace.shared
    val model = remember(workspace.clinicId) { OnboardSetupModel() }
    val form = remember(workspace.clinicId) { FormState() }
    var pickingZone by remember { mutableStateOf(false) }
    val canEdit = store.can(Permission.workspaceEdit)

    Box(modifier.fillMaxSize().background(Theme.canvas).statusBarsPadding()) {
        val state = model.state
        val error = model.loadError
        when {
            !canEdit -> OnboardAlmostReady(workspace)
            state != null -> OnboardSetupPage(workspace, model, form, state) { pickingZone = true }
            error != null -> PageScroll {
                ErrorState(message = error) { model.load() }
                OnboardAccountButtons()
            }
            else -> LoadingState(modifier = Modifier.fillMaxSize())
        }
    }
    LaunchedEffect(canEdit) { if (model.state == null && canEdit) model.load() }
    // Presented from the setup's root, so the drafts never reset when it opens.
    if (pickingZone) {
        val device = java.util.TimeZone.getDefault().id
        AppSheet(onDismissRequest = { pickingZone = false }) {
            PlacesTimeZonePicker(
                selection = model.timezone,
                suggestions = listOfNotNull(model.suggestedZone, model.countryZone, device),
                notes = zoneNotes(model, device),
            ) { zone ->
                model.timezone = zone
                form.clear("timezone")
            }
        }
    }
}

private fun zoneNotes(model: OnboardSetupModel, device: String): Map<String, String> {
    val notes = linkedMapOf(device to L("This device’s time zone"))
    val country = model.state?.region?.country?.let { CountryPicker.name(it) }
    model.suggestedZone?.let { suggested ->
        notes[suggested] = country?.let { LF("Suggested for %@", it) } ?: L("Suggested by this device")
    }
    val zone = model.countryZone
    if (zone != null && notes[zone] == null && country != null) notes[zone] = country
    return notes
}

// MARK: The page

@Composable
private fun OnboardSetupPage(
    workspace: ProviderWorkspace,
    model: OnboardSetupModel,
    form: FormState,
    state: OnboardSetupState,
    pickZone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val amounts = remember { UnreadableAmounts() }
    val scroll = rememberScrollState()
    fun advance() {
        if (model.saving || amounts.stop()) return
        scope.launch { model.next(form) }
    }
    // A new step or pane starts with no marks, at its top.
    var seen by remember { mutableStateOf(model.step to model.pane) }
    LaunchedEffect(model.step, model.pane) {
        if (seen != (model.step to model.pane)) {
            seen = model.step to model.pane
            form.errors = emptyMap()
            scroll.scrollTo(0)
        }
    }

    CompositionLocalProvider(LocalUnreadableAmounts provides amounts) {
    Column(Modifier.fillMaxSize().imePadding()) {
        // The pinned footer sits over the navigation bar, so the page doesn't leave room for it too.
        Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars)) {
            PageScroll(refresh = null, scroll = scroll) {
                FormScroll(form) {
                    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        OnboardSetupHeader(workspace, model) { advance() }
                        AnimatedContent(
                            targetState = model.step to model.pane,
                            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
                            label = "step",
                        ) { (step, pane) ->
                            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                                when (step) {
                                    OnboardStep.region -> OnboardRegionStep(model, form)
                                    OnboardStep.business ->
                                        if (pane == OnboardSetupModel.Pane.details) OnboardDetailsStep(model, form) else OnboardServicesStep(model, form)
                                    OnboardStep.location -> OnboardLocationStep(model, form, pickZone)
                                    OnboardStep.work -> OnboardWorkStep(model, form)
                                }
                            }
                        }
                        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) { OnboardAccountButtons() }
                    }
                }
            }
        }
        OnboardSetupFooter(model, state) { advance() }
    }
    }
}

private fun titles(model: OnboardSetupModel): Pair<String, String> = when (model.step) {
    OnboardStep.region ->
        L("Country and money") to L("The currency you charge in, your sales tax, and the language your clients get emails in. We suggest them from your country; you confirm.")
    OnboardStep.business ->
        if (model.pane == OnboardSetupModel.Pane.details)
            L("Your business") to L("Give your business a name, add its contact details, and choose the kinds of care you offer.")
        else L("Your services") to L("Choose your services and their duration. You can add prices now or later.")
    OnboardStep.location ->
        L("Your main location") to L("Add your address, choose your time zone and set the hours families can visit.")
    OnboardStep.work -> {
        val areas = model.placeAreas
        when {
            areas.isNotEmpty() -> OnboardSetupModel.spaceWords(areas).title to L("Where you see pets, and how many fit at once.")
            model.hasVisits -> L("How you work") to L("So you are never booked with more pets than you can take at once.")
            else -> L("Your stays") to L("Check-in times and the rooms pets stay in.")
        }
    }
}

@Composable
private fun OnboardSetupHeader(workspace: ProviderWorkspace, model: OnboardSetupModel, advance: () -> Unit) {
    val number = model.step.number
    val (title, text) = titles(model)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.padding(bottom = 4.dp)) { OnboardWordmark(24.dp, centered = false) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // The step's two sections are named by the switch under the title.
            Eyebrow(LF("Step %@ of %d", "$number", OnboardStep.total), color = Theme.blue)
            Spacer(Modifier.weight(1f))
            Text(workspace.name, style = Theme.text(13, FontWeight.SemiBold), color = Theme.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ProgressBar(value = (number - 1).toDouble() / OnboardStep.total, label = L("Workspace setup progress"))
        Text(title, style = Theme.heading(30), color = Theme.inkStrong)
        Text(text, style = Theme.text(16), color = Theme.inkSoft)
        if (model.step == OnboardStep.business) {
            val pane = stateOf({ model.pane }) { next ->
                // Services open through Next, so the details are saved first.
                if (model.saving) return@stateOf
                if (next == OnboardSetupModel.Pane.details) model.pane = OnboardSetupModel.Pane.details
                else if (model.pane == OnboardSetupModel.Pane.details) advance()
            }
            Segmented(
                options = listOf(
                    Segmented.Option(OnboardSetupModel.Pane.details, L("Details"), icon = if (model.pane == OnboardSetupModel.Pane.services) "check" else null),
                    Segmented.Option(OnboardSetupModel.Pane.services, L("Services")),
                ),
                selection = pane,
                look = Segmented.Look.raised,
                label = L("Business setup sections"),
                fill = true,
            )
        }
    }
}

@Composable
private fun OnboardSetupFooter(model: OnboardSetupModel, state: OnboardSetupState, advance: () -> Unit) {
    val scope = rememberCoroutineScope()
    val first = model.step == OnboardStep.region
    val nextTitle = when (model.step) {
        OnboardStep.region -> L("Confirm and continue")
        OnboardStep.business -> if (model.pane == OnboardSetupModel.Pane.details) L("Continue to services") else L("Save and continue")
        OnboardStep.location -> L("Save and continue")
        OnboardStep.work -> L("Finish and open my workspace")
    }
    val blocked = model.step == OnboardStep.region && state.canEditRegion == false
    Column(Modifier.fillMaxWidth().background(Theme.surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Theme.borderSoft))
        Column(
            Modifier
                .widthIn(max = 820.dp)
                .fillMaxWidth()
                .align(Alignment.CenterHorizontally)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (blocked) {
                Text(
                    L("Only the owner or someone who manages billing can set the money. Ask them to finish this step."),
                    style = Theme.text(13, FontWeight.SemiBold),
                    color = Theme.inkSoft,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!first) {
                    PMButton(
                        L("Back"),
                        systemImage = "arrow-left",
                        variant = ButtonVariant.outline,
                        fullWidth = true,
                        enabled = !model.saving,
                        modifier = Modifier.weight(1f),
                    ) { scope.launch { model.back() } }
                }
                PMButton(
                    if (model.saving) L("Saving…") else nextTitle,
                    trailingIcon = if (model.step == OnboardStep.work) null else "arrow-right",
                    variant = ButtonVariant.primary,
                    fullWidth = true,
                    isWorking = model.saving,
                    enabled = !(blocked || (model.step == OnboardStep.business && model.catalog == null && model.pane == OnboardSetupModel.Pane.services)),
                    modifier = Modifier.weight(1f),
                    action = advance,
                )
            }
        }
    }
}

@Composable
private fun OnboardAccountButtons() {
    val store = Workspace.shared
    val session = SessionStore.shared
    val scope = rememberCoroutineScope()
    if (store.workspaces.size > 1) {
        PMButton(L("Choose another business"), systemImage = "arrow-left-right", variant = ButtonVariant.outline, fullWidth = true) { store.leaveToChooser() }
    }
    PMButton(L("Sign out"), systemImage = "log-out", variant = ButtonVariant.ghost, fullWidth = true) { scope.launch { session.signOut() } }
}

/** Everyone but whoever edits the workspace (web provider-setup.tsx). */
@Composable
private fun OnboardAlmostReady(workspace: ProviderWorkspace) {
    val store = Workspace.shared
    val scope = rememberCoroutineScope()
    PageScroll(refresh = { store.load() }) {
        OnboardWordmark(28.dp)
        Card(padding = 20.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(icon = "wrench", accent = Theme.blue, size = 44.dp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(L("Your workspace is almost ready"), style = Theme.heading(22), color = Theme.inkStrong)
                    Text(workspace.name, style = Theme.text(14, FontWeight.Medium), color = Theme.inkSoft)
                }
            }
            Text(
                L("Your workspace owner needs to finish setting it up: the business, money, main location and how you work. You can return here once setup is complete."),
                style = Theme.text(15),
                color = Theme.inkSoft,
            )
            PMButton(L("Check again"), variant = ButtonVariant.outline, fullWidth = true) { scope.launch { store.load() } }
        }
        OnboardAccountButtons()
    }
}

// MARK: - A part of a step (web setup-parts.tsx `SetupBlock`)

@Composable
fun OnboardBlock(
    icon: String,
    accent: Color = Theme.lime,
    title: String,
    required: Boolean = false,
    hint: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(padding = 20.dp, spacing = 16.dp, modifier = modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            IconBadge(icon = icon, accent = accent, size = 40.dp, iconSize = 18.dp, ink = IconBadge.Ink.strong, washPercent = 45.0)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = Theme.heading(20), color = Theme.inkStrong)
                    if (required) Text("*", style = brandText(16, FontWeight.Bold), color = Theme.coral)
                }
                hint?.let { Text(it, style = Theme.text(14), color = Theme.inkSoft) }
            }
        }
        content()
    }
}

/** How many: − n + (web setup-parts.tsx `CountStepper`). */
@Composable
fun OnboardCountStepper(value: androidx.compose.runtime.MutableState<Int>, range: IntRange = 1..10, label: String, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconCircleButton(systemImage = "minus", label = LF("%@: one less", label), tint = Theme.inkStrong, enabled = value.value > range.first) {
            value.value = maxOf(range.first, value.value - 1)
        }
        Text(
            "${value.value}",
            style = Theme.heading(22),
            color = Theme.inkStrong,
            modifier = Modifier.widthIn(min = 28.dp).semantics { contentDescription = LF("%1\$@: %2\$d", label, value.value) },
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        IconCircleButton(systemImage = "plus", label = LF("%@: one more", label), tint = Theme.inkStrong, enabled = value.value < range.last) {
            value.value = minOf(range.last, value.value + 1)
        }
    }
}

// MARK: - Step 2: country and money (web setup/region-step.tsx)

@Composable
fun OnboardRegionStep(model: OnboardSetupModel, form: FormState) {
    val preset = model.countries.firstOrNull { it.country == model.country.value }
    Disabled(model.saving || model.state?.canEditRegion == false) {
        OnboardBlock(icon = "wallet-cards", accent = Theme.lime, title = L("Where you work and how you charge")) {
            CountryField(
                code = model.country.value,
                key = "country",
                hint = if (model.country.value.isEmpty() || preset != null) L("We fill in its usual currency, tax and language. Check each one.")
                else L("No preset for this country yet. Choose your currency, tax and client language below."),
                form = form,
            ) {
                model.pick(it)
                form.clear("country")
            }
            if (model.currencyLocked) {
                FormField(label = L("Currency")) {
                    FieldChrome {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Glyph("lock", 16.dp, tint = Theme.inkStrong)
                            Text(model.currency.value, style = Theme.text(16, FontWeight.Bold), color = Theme.inkStrong)
                        }
                    }
                }
                Text(
                    LF("Everything the business charges is in %@. Now that money has been recorded in it, it no longer changes.", model.currency.value),
                    style = Theme.captionFont,
                    color = Theme.inkSoft,
                )
            } else {
                val options = (TeamRegion.currencies + model.countries.mapNotNull { it.currency } + model.currency.value).toSet().sorted().map { it to it }
                MenuField(label = L("Currency"), options = options, selection = model.currency, key = "currency", form = form, required = true)
                Text(L("Everything is charged in it. It is fixed once you record your first bill."), style = Theme.captionFont, color = Theme.inkSoft)
            }
            PMTextField(
                L("Sales tax"),
                text = model.tax,
                key = "tax",
                form = form,
                hint = L("The standard rate (IVA, VAT). 0 if you don't charge it."),
                keyboard = KeyboardType.Decimal,
                required = true,
                suffix = "%",
            )
            ToggleRow(
                title = L("My prices already include tax"),
                subtitle = if (model.included.value) L("A price of 100 is what the client pays; the tax is inside it.") else L("The tax is added on top of each price."),
                isOn = model.included,
            )
            FormField(label = L("Language of emails to your clients"), hint = L("Used when a client hasn't chosen one."), required = true) {
                ChoiceCards(options = listOf(Triple("es", "Español", null), Triple("en", "English", null)), selection = model.language)
            }
            MoneyField(
                label = L("Warn me when the cash count is off by more than"),
                cents = model.cashAlert,
                key = "cash",
                form = form,
                hint = L("When a register closes off by more, it asks for a note and tells the owners. Leave empty for no warning."),
                optional = true,
                currency = model.currency.value,
            )
            // A new currency brings its own alert; the one it starts with is already right.
            val seenCurrency = remember { arrayOf(model.currency.value) }
            LaunchedEffect(model.currency.value) {
                if (seenCurrency[0] != model.currency.value) {
                    seenCurrency[0] = model.currency.value
                    model.suggestAlert()
                }
            }
        }
    }
}

// MARK: - Step 3: the business, its details (web setup/business-step.tsx)

@Composable
fun OnboardDetailsStep(model: OnboardSetupModel, form: FormState) {
    Disabled(model.saving) {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            model.person?.let { person ->
                OnboardBlock(
                    icon = "user-round",
                    accent = Hue.sky.color,
                    title = L("Your details"),
                    hint = L("You, the person using PawMiaw: how your team and families see you on each visit. What comes after is your business."),
                ) {
                    PMTextField(L("Your name"), text = model.personName, key = "personName", form = form, capitalization = KeyboardCapitalization.Words, required = true)
                    PMTextField(L("Your phone"), text = model.personPhone, key = "personPhone", form = form, keyboard = KeyboardType.Phone, optional = true)
                    FormField(label = L("Your email"), hint = L("The one you sign in with. It identifies your account and is not changed here.")) {
                        FieldChrome { Text(person.email ?: "", color = Theme.inkSoft) }
                    }
                }
            }
            OnboardBlock(icon = "image-plus", accent = Theme.lime, title = L("Name and logo")) {
                PhotoField(
                    label = L("Your logo"),
                    hint = L("JPG, PNG or WebP · up to 3 MB"),
                    currentURL = model.state?.business?.logoUrl,
                    draft = model.logo,
                    shape = PhotoField.Shape.rounded,
                    addTitle = L("Add a logo"),
                    changeTitle = L("Change logo"),
                    removeTitle = L("Remove the logo"),
                    removedNote = L("The logo is removed when you continue."),
                )
                PMTextField(L("Business name"), text = model.name, key = "name", form = form, prompt = L("e.g. Veterinaria Sol"), capitalization = KeyboardCapitalization.Words, required = true)
            }
            OnboardBlock(icon = "mail", accent = Theme.aqua, title = L("How families reach your business")) {
                PMTextField(L("Email"), text = model.email, key = "email", form = form, keyboard = KeyboardType.Email, capitalization = KeyboardCapitalization.None, required = true)
                PMTextField(L("Phone"), text = model.phone, key = "phone", form = form, hint = L("With the country code, like +52 55 1234 5678."), keyboard = KeyboardType.Phone, optional = true)
            }
            OnboardBlock(icon = "paw-print", accent = Theme.mango, title = L("What do you offer?"), required = true) {
                val cards = model.catalog?.categories ?: emptyList()
                if (cards.isEmpty()) {
                    LoadingState()
                } else {
                    OnboardGrid(minimum = 230.dp, spacing = 12.dp, count = cards.size, modifier = Modifier.formScrollTarget("categories", form)) { index, cell ->
                        OnboardCategoryCard(model, form, cards[index], cell)
                    }
                    form.error("categories")?.let { Text(it, style = Theme.text(12, FontWeight.Medium), color = Theme.coral) }
                }
            }
        }
    }
}

@Composable
private fun OnboardCategoryCard(model: OnboardSetupModel, form: FormState, card: TeamServiceCatalog.Category, modifier: Modifier) {
    val on = model.categories.contains(card.id)
    val hue = Hue.category(card.id).color
    val invalid = form.error("categories") != null
    val box = RoundedCornerShape(Theme.boxRadius)
    Row(
        modifier
            .heightIn(min = 80.dp)
            .background(if (on) Theme.wash(hue, 18.0) else Theme.surface, box)
            .border(Theme.borderWidth, if (on) Theme.blue else if (invalid) Theme.coral else Theme.borderSoft, box)
            .plainButton {
                model.toggle(card.id)
                form.clear("categories")
            }
            .semantics { selected = on }
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(40.dp).background(Theme.wash(hue, 45.0), CircleShape), contentAlignment = Alignment.Center) {
            Glyph(TeamServicesSection.icon(card.id), 20.dp, tint = Theme.inkStrong)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(card.label ?: card.id, style = Theme.text(16, FontWeight.Bold), color = Theme.inkStrong)
            card.description?.let { Text(it, style = Theme.text(12), color = Theme.inkSoft) }
        }
        Tick(on = on, style = Tick.Style.choice)
    }
}

// MARK: - Step 3.1: the business, its services

@Composable
fun OnboardServicesStep(model: OnboardSetupModel, form: FormState) {
    val catalog = model.catalog
    if (catalog == null) {
        LoadingState()
        return
    }
    val cards = (catalog.categories ?: emptyList()).filter { model.categories.contains(it.id) }
    val selected = cards.sumOf { card -> model.catalogServices(card.id).count { model.services[it.id]?.offered == true } }
    val missing = model.categoriesWithoutServices.toSet()
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(Modifier.fillMaxWidth().formScrollTarget("services", form), verticalAlignment = Alignment.CenterVertically) {
            Text(LP(selected, "%d service selected", "%d services selected"), style = Theme.text(14, FontWeight.Bold), color = Theme.inkStrong)
            Spacer(Modifier.weight(1f))
            Text(LF("Prices in %@", model.state?.region?.currency ?: model.currency.value), style = Theme.text(13, FontWeight.SemiBold), color = Theme.inkSoft)
        }
        form.error("services")?.let { NoticeCard(tone = NoticeCard.Tone.problem, title = it) }
        cards.forEach { card -> OnboardCategoryServices(model, form, card, none = missing.contains(card.id)) }
    }
}

@Composable
private fun OnboardCategoryServices(model: OnboardSetupModel, form: FormState, card: TeamServiceCatalog.Category, none: Boolean) {
    val own = model.catalogServices(card.id)
    val count = own.count { model.services[it.id]?.offered == true }
    val hue = Hue.category(card.id).color
    val label = card.label ?: card.id
    Card(padding = 16.dp, tint = if (none && form.error("services") != null) Theme.coral else null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).background(Theme.wash(hue, 45.0), CircleShape), contentAlignment = Alignment.Center) {
                Glyph(TeamServicesSection.icon(card.id), 16.dp, tint = Theme.inkStrong)
            }
            Text(label, style = Theme.heading(18), color = Theme.inkStrong, modifier = Modifier.weight(1f))
            Text(
                LF("%1\$d of %2\$d selected", count, own.size),
                style = Theme.text(12, FontWeight.SemiBold),
                color = Theme.inkSoft,
                modifier = Modifier.background(Theme.surfaceMuted, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        if (card.id in OnboardSetupModel.stayOnly) {
            Text(
                L("Nights and days are charged at each space's rate, in Stays. Tick a service only if you also book it as an appointment, like an assessment."),
                style = Theme.text(14),
                color = Theme.inkSoft,
            )
        }
        if (none) {
            Text(LF("Tick at least one %1\$@ service, or switch %2\$@ off. It can’t be saved with none.", label, label), style = Theme.text(14, FontWeight.SemiBold), color = Theme.coral)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            own.forEach { service -> OnboardServiceRow(model, form, service) }
        }
    }
}

@Composable
private fun OnboardServiceRow(model: OnboardSetupModel, form: FormState, service: TeamServiceCatalog.Service) {
    val draft = model.services[service.id]
    val ticked = draft?.offered ?: false
    val minutes = draft?.minutes ?: service.defaultMinutes
    val box = RoundedCornerShape(Theme.boxRadius)
    Disabled(model.saving) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(if (ticked) Theme.wash(Hue.sky.color, 18.0) else Theme.surface, box)
                .border(Theme.borderWidth, if (ticked) Theme.blue.copy(alpha = 0.3f) else Theme.borderSoft, box)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .plainButton {
                        model.setService(service, offered = !ticked)
                        form.clear("services")
                    }
                    .semantics { selected = ticked },
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tick(on = ticked, style = Tick.Style.checkbox)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(service.label, style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkStrong)
                    service.description.nonEmpty?.let { Text(it, style = Theme.text(12), color = Theme.inkSoft) }
                }
            }
            if (ticked) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    MenuField(
                        label = L("Duration"),
                        options = TeamHours.withSaved(TeamHours.durationOptions, minutes).map { it to TeamServicesSection.minutesLabel(it) },
                        selection = stateOf({ minutes }) { model.setService(service, minutes = it) },
                        modifier = Modifier.weight(1f),
                    )
                    MoneyField(
                        label = L("Price"),
                        cents = stateOf({ model.services[service.id]?.price }) { model.setService(service, price = OnboardSetupModel.PriceChange(it)) },
                        optional = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
